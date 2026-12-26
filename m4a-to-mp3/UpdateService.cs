using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text.Json;

namespace M4aToMp3;

public sealed class UpdateInfo
{
    public Version Version { get; init; } = new(0, 0);
    public string AssetUrl { get; init; } = "";
    public string Sha256 { get; init; } = "";
}

public static class UpdateService
{
    private const string ReleasesEndpoint = "https://api.github.com/repos/nokium10-dot/-/releases?per_page=30";
    private const string InstallerName = "M4A-to-MP3-Setup.exe";
    private static readonly HttpClient Client = CreateClient();

    private static HttpClient CreateClient()
    {
        var client = new HttpClient { Timeout = TimeSpan.FromMinutes(10) };
        client.DefaultRequestHeaders.UserAgent.Add(new ProductInfoHeaderValue("M4A-to-MP3-Windows", AppVersion.Current));
        client.DefaultRequestHeaders.Accept.Add(new MediaTypeWithQualityHeaderValue("application/vnd.github+json"));
        client.DefaultRequestHeaders.Add("X-GitHub-Api-Version", "2022-11-28");
        return client;
    }

    public static async Task<UpdateInfo?> GetLatestWindowsReleaseAsync(CancellationToken token = default)
    {
        using HttpResponseMessage response = await Client.GetAsync(ReleasesEndpoint,
            HttpCompletionOption.ResponseHeadersRead, token);
        if (response.StatusCode == HttpStatusCode.NotFound)
            return null;
        response.EnsureSuccessStatusCode();

        await using Stream stream = await response.Content.ReadAsStreamAsync(token);
        using JsonDocument document = await JsonDocument.ParseAsync(stream, cancellationToken: token);
        if (document.RootElement.ValueKind != JsonValueKind.Array)
            return null;

        var candidates = new List<UpdateInfo>();
        foreach (JsonElement release in document.RootElement.EnumerateArray())
        {
            string tag = GetString(release, "tag_name");
            if (!tag.StartsWith("v2.", StringComparison.OrdinalIgnoreCase))
                continue;
            if (GetBool(release, "draft") || GetBool(release, "prerelease"))
                continue;
            if (!Version.TryParse(tag.TrimStart('v', 'V'), out Version? version))
                continue;

            if (!release.TryGetProperty("assets", out JsonElement assets) || assets.ValueKind != JsonValueKind.Array)
                continue;

            foreach (JsonElement asset in assets.EnumerateArray())
            {
                if (!string.Equals(GetString(asset, "name"), InstallerName, StringComparison.Ordinal))
                    continue;
                string url = GetString(asset, "browser_download_url");
                if (!Uri.TryCreate(url, UriKind.Absolute, out Uri? uri) ||
                    (uri.Scheme != Uri.UriSchemeHttps))
                    continue;

                candidates.Add(new UpdateInfo
                {
                    Version = version,
                    AssetUrl = url,
                    Sha256 = GetString(asset, "digest")
                });
                break;
            }
        }

        return candidates.OrderByDescending(x => x.Version).FirstOrDefault();
    }


    public static async Task<UpdateInfo?> GetLatestWinampPluginReleaseAsync(CancellationToken token = default)
    {
        using HttpResponseMessage response = await Client.GetAsync(ReleasesEndpoint,
            HttpCompletionOption.ResponseHeadersRead, token);
        response.EnsureSuccessStatusCode();

        await using Stream stream = await response.Content.ReadAsStreamAsync(token);
        using JsonDocument document = await JsonDocument.ParseAsync(stream, cancellationToken: token);
        if (document.RootElement.ValueKind != JsonValueKind.Array)
            return null;

        var candidates = new List<UpdateInfo>();
        foreach (JsonElement release in document.RootElement.EnumerateArray())
        {
            string tag = GetString(release, "tag_name");
            if (!tag.StartsWith("v2.", StringComparison.OrdinalIgnoreCase))
                continue;
            if (GetBool(release, "draft") || GetBool(release, "prerelease"))
                continue;
            if (!Version.TryParse(tag.TrimStart('v', 'V'), out Version? version))
                continue;
            if (!release.TryGetProperty("assets", out JsonElement assets) || assets.ValueKind != JsonValueKind.Array)
                continue;

            foreach (JsonElement asset in assets.EnumerateArray())
            {
                if (!string.Equals(GetString(asset, "name"), "M4A-to-MP3-Winamp-Plugin.zip", StringComparison.Ordinal))
                    continue;

                string url = GetString(asset, "browser_download_url");
                if (!Uri.TryCreate(url, UriKind.Absolute, out Uri? uri) || uri.Scheme != Uri.UriSchemeHttps)
                    continue;

                candidates.Add(new UpdateInfo
                {
                    Version = version,
                    AssetUrl = url,
                    Sha256 = GetString(asset, "digest")
                });
                break;
            }
        }

        return candidates.OrderByDescending(x => x.Version).FirstOrDefault();
    }

    public static async Task DownloadInstallerAsync(
        string url,
        string destination,
        IProgress<double>? progress,
        CancellationToken token,
        string? expectedSha256 = null)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out Uri? uri) || uri.Scheme != Uri.UriSchemeHttps)
            throw new InvalidOperationException("Ссылка на установщик не прошла проверку.");

        using HttpResponseMessage response = await Client.GetAsync(uri,
            HttpCompletionOption.ResponseHeadersRead, token);
        response.EnsureSuccessStatusCode();

        long? totalBytes = response.Content.Headers.ContentLength;
        await using Stream input = await response.Content.ReadAsStreamAsync(token);
        await using var output = new FileStream(destination, FileMode.Create, FileAccess.Write, FileShare.None,
            1024 * 1024, FileOptions.Asynchronous | FileOptions.SequentialScan);

        byte[] buffer = new byte[1024 * 1024];
        long received = 0;
        int read;
        while ((read = await input.ReadAsync(buffer.AsMemory(0, buffer.Length), token)) > 0)
        {
            await output.WriteAsync(buffer.AsMemory(0, read), token);
            received += read;
            if (totalBytes is > 0)
                progress?.Report(Math.Clamp(received * 100d / totalBytes.Value, 0, 100));
        }
        await output.FlushAsync(token);

        if (received < 1_000_000)
        {
            try { File.Delete(destination); } catch { }
            throw new InvalidOperationException("GitHub вернул слишком маленький файл установщика.");
        }

        if (!string.IsNullOrWhiteSpace(expectedSha256))
        {
            string expected = expectedSha256.StartsWith("sha256:", StringComparison.OrdinalIgnoreCase)
                ? expectedSha256.Substring(7).Trim()
                : expectedSha256.Trim();
            await using var verifyStream = File.OpenRead(destination);
            byte[] digest = await SHA256.HashDataAsync(verifyStream, token);
            string actual = Convert.ToHexString(digest);
            if (!string.Equals(actual, expected, StringComparison.OrdinalIgnoreCase))
            {
                try { File.Delete(destination); } catch { }
                throw new InvalidDataException("SHA-256 загруженного файла не совпадает с GitHub Releases.");
            }
        }

        progress?.Report(100);
    }

    private static string GetString(JsonElement element, string property)
    {
        if (element.ValueKind != JsonValueKind.Object ||
            !element.TryGetProperty(property, out JsonElement value))
            return "";
        return value.ValueKind == JsonValueKind.String ? value.GetString() ?? "" : value.ToString();
    }

    private static bool GetBool(JsonElement element, string property) =>
        element.ValueKind == JsonValueKind.Object &&
        element.TryGetProperty(property, out JsonElement value) &&
        value.ValueKind == JsonValueKind.True;
}