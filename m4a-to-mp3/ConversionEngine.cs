using System.IO;
using System.Diagnostics;
using System.Globalization;
using System.Text.Json;

namespace M4aToMp3;

public sealed class AudioProbe
{
    public string CodecName { get; init; } = "";
    public long? BitrateBps { get; init; }
    public double DurationSeconds { get; init; }
}

public static class ConversionEngine
{
    public static async Task<AudioProbe> ProbeAsync(string ffprobePath, string inputPath, CancellationToken token)
    {
        if (!File.Exists(ffprobePath))
            return new AudioProbe();

        string output = await RunCaptureAsync(ffprobePath, new[]
        {
            "-v", "error",
            "-select_streams", "a:0",
            "-show_entries", "stream=codec_name,bit_rate:format=duration,bit_rate",
            "-of", "json",
            inputPath
        }, token);

        try
        {
            using JsonDocument document = JsonDocument.Parse(output);
            JsonElement root = document.RootElement;
            JsonElement stream = default;
            if (root.TryGetProperty("streams", out JsonElement streams) &&
                streams.ValueKind == JsonValueKind.Array && streams.GetArrayLength() > 0)
                stream = streams[0];

            string codec = GetString(stream, "codec_name");
            long? bitrate = ParseLong(GetString(stream, "bit_rate"));
            if (bitrate is null && root.TryGetProperty("format", out JsonElement format))
                bitrate = ParseLong(GetString(format, "bit_rate"));

            double duration = 0;
            if (root.TryGetProperty("format", out JsonElement formatInfo))
                double.TryParse(GetString(formatInfo, "duration"), NumberStyles.Float,
                    CultureInfo.InvariantCulture, out duration);

            return new AudioProbe
            {
                CodecName = codec,
                BitrateBps = bitrate,
                DurationSeconds = duration > 0 && double.IsFinite(duration) ? duration : 0
            };
        }
        catch
        {
            return new AudioProbe();
        }
    }

    private static string GetString(JsonElement element, string property)
    {
        if (element.ValueKind != JsonValueKind.Object ||
            !element.TryGetProperty(property, out JsonElement value))
            return "";
        return value.ValueKind == JsonValueKind.String ? value.GetString() ?? "" : value.ToString();
    }

    private static long? ParseLong(string value) =>
        long.TryParse(value, NumberStyles.Integer, CultureInfo.InvariantCulture, out long parsed) && parsed > 0
            ? parsed
            : null;

    public static int ResolveAutoBitrate(string codecName, long? sourceBitrateBps)
    {
        string codec = (codecName ?? "").Trim().ToLowerInvariant();
        bool lossless = codec is "alac" or "flac" or "ape" or "wavpack" or "tta" or "truehd"
            || codec.StartsWith("pcm_", StringComparison.Ordinal);
        if (lossless) return 320;

        int kbps = sourceBitrateBps is > 0 ? (int)Math.Min(int.MaxValue, sourceBitrateBps.Value / 1000) : 0;
        if (kbps <= 0) return 192;
        if (kbps <= 128) return 128;
        if (kbps <= 192) return 192;
        if (kbps <= 256) return 256;
        return 320;
    }

    public static async Task EncodeAsync(
        string ffmpegPath,
        string inputPath,
        string outputPath,
        int bitrateKbps,
        double durationSeconds,
        Action<double> reportProgress,
        CancellationToken token)
    {
        var start = CreateStartInfo(ffmpegPath, new[]
        {
            "-hide_banner",
            "-loglevel", "error",
            "-nostdin",
            "-y",
            "-i", inputPath,
            "-map", "0:a:0",
            "-vn",
            "-c:a", "libmp3lame",
            "-threads", "0",
            "-b:a", bitrateKbps.ToString(CultureInfo.InvariantCulture) + "k",
            "-map_metadata", "0",
            "-id3v2_version", "3",
            "-write_xing", "1",
            "-progress", "pipe:1",
            "-nostats",
            outputPath
        });

        using var process = new Process { StartInfo = start, EnableRaisingEvents = true };
        try
        {
            if (!process.Start())
                throw new InvalidOperationException("Не удалось запустить FFmpeg.");

            using CancellationTokenRegistration registration = token.Register(() => TryKill(process));
            Task<string> errorTask = process.StandardError.ReadToEndAsync();

            while (true)
            {
                string? line = await process.StandardOutput.ReadLineAsync(token);
                if (line is null) break;

                int separator = line.IndexOf('=');
                if (separator <= 0) continue;
                string key = line[..separator];
                string value = line[(separator + 1)..];

                if (key == "progress" && value == "end")
                {
                    reportProgress(100);
                }
                else if (durationSeconds > 0 && key == "out_time_ms" &&
                         long.TryParse(value, NumberStyles.Integer, CultureInfo.InvariantCulture, out long timeUs))
                {
                    double currentMs = timeUs / 1000d;
                    double percent = Math.Clamp(currentMs / (durationSeconds * 1000d) * 100d, 0, 99.7);
                    reportProgress(percent);
                }
                else if (durationSeconds > 0 && key == "out_time" &&
                         TimeSpan.TryParse(value, CultureInfo.InvariantCulture, out TimeSpan current))
                {
                    double percent = Math.Clamp(current.TotalSeconds / durationSeconds * 100d, 0, 99.7);
                    reportProgress(percent);
                }
            }

            await process.WaitForExitAsync(token);
            string error = await errorTask;
            if (process.ExitCode != 0)
                throw new InvalidOperationException(string.IsNullOrWhiteSpace(error)
                    ? "FFmpeg не смог обработать этот файл."
                    : error.Trim().Length > 1200 ? error.Trim()[^1200..] : error.Trim());

            if (!File.Exists(outputPath) || new FileInfo(outputPath).Length < 128)
                throw new InvalidOperationException("FFmpeg не создал корректный MP3-файл.");

            reportProgress(100);
        }
        catch
        {
            TryKill(process);
            try { if (File.Exists(outputPath)) File.Delete(outputPath); } catch { }
            throw;
        }
    }

    private static async Task<string> RunCaptureAsync(string executable, IEnumerable<string> arguments, CancellationToken token)
    {
        using var process = new Process { StartInfo = CreateStartInfo(executable, arguments), EnableRaisingEvents = true };
        try
        {
            if (!process.Start())
                throw new InvalidOperationException("Не удалось запустить FFprobe.");

            using CancellationTokenRegistration registration = token.Register(() => TryKill(process));
            Task<string> stdoutTask = process.StandardOutput.ReadToEndAsync();
            Task<string> stderrTask = process.StandardError.ReadToEndAsync();
            await process.WaitForExitAsync(token);
            string stdout = await stdoutTask;
            string stderr = await stderrTask;
            if (process.ExitCode != 0)
                throw new InvalidOperationException(string.IsNullOrWhiteSpace(stderr) ? "FFprobe завершился с ошибкой." : stderr.Trim());
            return stdout;
        }
        catch
        {
            TryKill(process);
            throw;
        }
    }

    private static ProcessStartInfo CreateStartInfo(string executable, IEnumerable<string> arguments)
    {
        var start = new ProcessStartInfo
        {
            FileName = executable,
            WorkingDirectory = AppContext.BaseDirectory,
            UseShellExecute = false,
            CreateNoWindow = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true
        };
        foreach (string argument in arguments)
            start.ArgumentList.Add(argument);
        return start;
    }

    private static void TryKill(Process process)
    {
        try
        {
            if (!process.HasExited)
                process.Kill(entireProcessTree: true);
        }
        catch { }
    }
}