using Newtonsoft.Json.Linq;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace M4aToMp3;

public sealed class UpdateInfo
{
    public Version Version { get; set; } = new Version(0, 0);
    public string AssetUrl { get; set; } = "";
    public string Sha256 { get; set; } = "";
}

public static class UpdateService
{
    private const string ReleasesEndpoint = "https://api.github.com/repos/nokium10-dot/-/releases?per_page=30";
    private const string InstallerName = "M4A-to-MP3-Setup.exe";
    private static readonly HttpClient Client = CreateClient();

    private static HttpClient CreateClient()
    {
        // Explicit TLS 1.2 keeps GitHub HTTPS working on older Windows/.NET installations.
        ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12;
        var client = new HttpClient { Timeout = TimeSpan.FromMinutes(10) };
        client.DefaultRequestHeaders.UserAgent.Add(
            new ProductInfoHeaderValue("M4A-to-MP3-Windows", AppVersion.Current));
        client.DefaultRequestHeaders.Accept.Add(
            new MediaTypeWithQualityHeaderValue("application/vnd.github+json"));
        client.DefaultRequestHeaders.Add("X-GitHub-Api-Version", "2022-11-28");
        return client;
    }

    public static async Task<UpdateInfo?> GetLatestWindowsReleaseAsync(
        CancellationToken token = default(CancellationToken))
    {
        using (HttpResponseMessage response = await Client.GetAsync(
            ReleasesEndpoint, HttpCompletionOption.ResponseHeadersRead, token))
        {
            if (response.StatusCode == HttpStatusCode.NotFound)
                return null;
            response.EnsureSuccessStatusCode();

            JArray releases;
            using (Stream stream = await response.Content.ReadAsStreamAsync())
            using (var reader = new StreamReader(stream, Encoding.UTF8))
                releases = JArray.Parse(await reader.ReadToEndAsync());

            return FindLatestAsset(releases, InstallerName);
        }
    }

    public static async Task<UpdateInfo?> GetLatestWinampPluginReleaseAsync(
        CancellationToken token = default(CancellationToken))
    {
        using (HttpResponseMessage response = await Client.GetAsync(
            ReleasesEndpoint, HttpCompletionOption.ResponseHeadersRead, token))
        {
            response.EnsureSuccessStatusCode();

            JArray releases;
            using (Stream stream = await response.Content.ReadAsStreamAsync())
            using (var reader = new StreamReader(stream, Encoding.UTF8))
                releases = JArray.Parse(await reader.ReadToEndAsync());

            return FindLatestAsset(releases, "M4A-to-MP3-Winamp-Plugin.zip");
        }
    }

    private static UpdateInfo? FindLatestAsset(JArray releases, string assetName)
    {
        var candidates = new List<UpdateInfo>();

        foreach (JToken release in releases)
        {
            string tag = GetString(release, "tag_name");
            if (!tag.StartsWith("v2.", StringComparison.OrdinalIgnoreCase))
                continue;
            if (GetBool(release, "draft") || GetBool(release, "prerelease"))
                continue;

            Version parsedVersion;
            if (!Version.TryParse(tag.TrimStart('v', 'V'), out parsedVersion))
                continue;

            JArray assets = release["assets"] as JArray;
            if (assets == null)
                continue;

            foreach (JToken asset in assets)
            {
                if (!string.Equals(GetString(asset, "name"), assetName, StringComparison.Ordinal))
                    continue;

                string url = GetString(asset, "browser_download_url");
                Uri uri;
                if (!Uri.TryCreate(url, UriKind.Absolute, out uri) ||
                    uri.Scheme != Uri.UriSchemeHttps)
                    continue;

                candidates.Add(new UpdateInfo
                {
                    Version = parsedVersion,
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
        Uri uri;
        if (!Uri.TryCreate(url, UriKind.Absolute, out uri) || uri.Scheme != Uri.UriSchemeHttps)
            throw new InvalidOperationException("Ссылка на установщик не прошла проверку.");

        try
        {
            using (HttpResponseMessage response = await Client.GetAsync(
                uri, HttpCompletionOption.ResponseHeadersRead, token))
            {
                response.EnsureSuccessStatusCode();

                long? totalBytes = response.Content.Headers.ContentLength;
                using (Stream input = await response.Content.ReadAsStreamAsync())
                using (var output = new FileStream(
                    destination, FileMode.Create, FileAccess.Write, FileShare.None,
                    1024 * 1024, FileOptions.Asynchronous | FileOptions.SequentialScan))
                {
                    byte[] buffer = new byte[1024 * 1024];
                    long received = 0;
                    int read;
                    while ((read = await input.ReadAsync(buffer, 0, buffer.Length, token)) > 0)
                    {
                        await output.WriteAsync(buffer, 0, read, token);
                        received += read;
                        if (totalBytes.HasValue && totalBytes.Value > 0)
                        {
                            double value = received * 100d / totalBytes.Value;
                            progress?.Report(Math.Max(0, Math.Min(100, value)));
                        }
                    }
                    await output.FlushAsync(token);

                    if (received < 1000000)
                        throw new InvalidOperationException(
                            "GitHub вернул слишком маленький файл установщика.");
                }
            }

            if (!string.IsNullOrWhiteSpace(expectedSha256))
            {
                string expected = expectedSha256.StartsWith(
                    "sha256:", StringComparison.OrdinalIgnoreCase)
                    ? expectedSha256.Substring(7).Trim()
                    : expectedSha256.Trim();

                string actual;
                using (var sha = SHA256.Create())
                using (Stream verifyStream = File.OpenRead(destination))
                {
                    byte[] digest = sha.ComputeHash(verifyStream);
                    actual = BitConverter.ToString(digest).Replace("-", "");
                }

                if (!string.Equals(actual, expected, StringComparison.OrdinalIgnoreCase))
                    throw new InvalidDataException(
                        "SHA-256 загруженного файла не совпадает с GitHub Releases.");
            }

            progress?.Report(100);
        }
        catch
        {
            try { if (File.Exists(destination)) File.Delete(destination); } catch { }
            throw;
        }
    }

    private static string GetString(JToken element, string property)
    {
        JToken value = element == null ? null : element[property];
        if (value == null)
            return "";
        return value.Type == JTokenType.String ? (value.Value<string>() ?? "") : value.ToString();
    }

    private static bool GetBool(JToken element, string property)
    {
        JToken value = element == null ? null : element[property];
        return value != null && value.Type == JTokenType.Boolean && value.Value<bool>();
    }
}
