using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using Newtonsoft.Json.Linq;

namespace M4aToMp3;

public sealed class AudioProbe
{
    public string CodecName { get; set; } = "";
    public long? BitrateBps { get; set; }
    public double DurationSeconds { get; set; }
}

public static class ConversionEngine
{
    public static async Task<AudioProbe> ProbeAsync(
        string ffprobePath, string inputPath, CancellationToken token)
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
            JObject root = JObject.Parse(output);
            JArray streams = root["streams"] as JArray;
            JToken stream = streams != null && streams.Count > 0 ? streams[0] : null;

            string codec = GetString(stream, "codec_name");
            long? bitrate = ParseLong(GetString(stream, "bit_rate"));
            JToken format = root["format"];
            if (!bitrate.HasValue)
                bitrate = ParseLong(GetString(format, "bit_rate"));

            double duration = 0;
            double.TryParse(GetString(format, "duration"), NumberStyles.Float,
                CultureInfo.InvariantCulture, out duration);

            return new AudioProbe
            {
                CodecName = codec,
                BitrateBps = bitrate,
                DurationSeconds = duration > 0 && !double.IsNaN(duration) &&
                    !double.IsInfinity(duration) ? duration : 0
            };
        }
        catch
        {
            return new AudioProbe();
        }
    }

    private static string GetString(JToken element, string property)
    {
        JToken value = element == null ? null : element[property];
        if (value == null || value.Type == JTokenType.Null)
            return "";
        return value.Type == JTokenType.String
            ? (value.Value<string>() ?? "")
            : value.ToString();
    }

    private static long? ParseLong(string value)
    {
        long parsed;
        return long.TryParse(value, NumberStyles.Integer,
            CultureInfo.InvariantCulture, out parsed) && parsed > 0
            ? (long?)parsed
            : null;
    }

    public static int ResolveAutoBitrate(string codecName, long? sourceBitrateBps)
    {
        string codec = (codecName ?? "").Trim().ToLowerInvariant();
        bool lossless = codec == "alac" || codec == "flac" || codec == "ape" ||
            codec == "wavpack" || codec == "tta" || codec == "truehd" ||
            codec.StartsWith("pcm_", StringComparison.Ordinal);
        if (lossless) return 320;

        int kbps = sourceBitrateBps.HasValue && sourceBitrateBps.Value > 0
            ? (int)Math.Min(int.MaxValue, sourceBitrateBps.Value / 1000)
            : 0;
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

        using (var process = new Process { StartInfo = start, EnableRaisingEvents = true })
        {
            try
            {
                if (!process.Start())
                    throw new InvalidOperationException("Не удалось запустить FFmpeg.");

                using (CancellationTokenRegistration registration = token.Register(() => TryKill(process)))
                {
                    Task<string> errorTask = process.StandardError.ReadToEndAsync();

                    while (true)
                    {
                        string line = await process.StandardOutput.ReadLineAsync();
                        if (line == null) break;

                        int separator = line.IndexOf('=');
                        if (separator <= 0) continue;
                        string key = line.Substring(0, separator);
                        string value = line.Substring(separator + 1);

                        if (key == "progress" && value == "end")
                        {
                            reportProgress(100);
                        }
                        else if (durationSeconds > 0 && key == "out_time_ms")
                        {
                            long timeUs;
                            if (long.TryParse(value, NumberStyles.Integer,
                                CultureInfo.InvariantCulture, out timeUs))
                            {
                                double currentMs = timeUs / 1000d;
                                double percent = Math.Max(0, Math.Min(99.7,
                                    currentMs / (durationSeconds * 1000d) * 100d));
                                reportProgress(percent);
                            }
                        }
                        else if (durationSeconds > 0 && key == "out_time")
                        {
                            TimeSpan current;
                            if (TimeSpan.TryParse(value, CultureInfo.InvariantCulture, out current))
                            {
                                double percent = Math.Max(0, Math.Min(99.7,
                                    current.TotalSeconds / durationSeconds * 100d));
                                reportProgress(percent);
                            }
                        }
                    }

                    await Task.Run(() => process.WaitForExit());
                    token.ThrowIfCancellationRequested();
                    string error = await errorTask;
                    if (process.ExitCode != 0)
                    {
                        string trimmed = (error ?? "").Trim();
                        if (trimmed.Length > 1200)
                            trimmed = trimmed.Substring(trimmed.Length - 1200);
                        throw new InvalidOperationException(string.IsNullOrWhiteSpace(trimmed)
                            ? "FFmpeg не смог обработать этот файл."
                            : trimmed);
                    }
                }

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
    }

    private static async Task<string> RunCaptureAsync(
        string executable, IEnumerable<string> arguments, CancellationToken token)
    {
        using (var process = new Process
        {
            StartInfo = CreateStartInfo(executable, arguments),
            EnableRaisingEvents = true
        })
        {
            try
            {
                if (!process.Start())
                    throw new InvalidOperationException("Не удалось запустить FFprobe.");

                using (CancellationTokenRegistration registration = token.Register(() => TryKill(process)))
                {
                    Task<string> stdoutTask = process.StandardOutput.ReadToEndAsync();
                    Task<string> stderrTask = process.StandardError.ReadToEndAsync();
                    await Task.Run(() => process.WaitForExit());
                    token.ThrowIfCancellationRequested();
                    string stdout = await stdoutTask;
                    string stderr = await stderrTask;
                    if (process.ExitCode != 0)
                        throw new InvalidOperationException(string.IsNullOrWhiteSpace(stderr)
                            ? "FFprobe завершился с ошибкой."
                            : stderr.Trim());
                    return stdout;
                }
            }
            catch
            {
                TryKill(process);
                throw;
            }
        }
    }

    private static ProcessStartInfo CreateStartInfo(
        string executable, IEnumerable<string> arguments)
    {
        var start = new ProcessStartInfo
        {
            FileName = executable,
            WorkingDirectory = Path.GetDirectoryName(Path.GetFullPath(executable)) ??
                AppDomain.CurrentDomain.BaseDirectory,
            UseShellExecute = false,
            CreateNoWindow = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true
        };

        // .NET Framework has no ProcessStartInfo.ArgumentList. Quote every token
        // using the Windows CRT command-line escaping rules, including paths
        // that contain spaces, quotes or trailing backslashes.
        start.Arguments = string.Join(" ", arguments.Select(QuoteArgument));
        return start;
    }

    private static string QuoteArgument(string argument)
    {
        if (argument == null) return "\"\"";
        if (argument.Length > 0 && argument.IndexOfAny(new[] { ' ', '\t', '\n', '\v', '"' }) < 0)
            return argument;

        var result = new StringBuilder();
        result.Append('"');
        int backslashes = 0;
        foreach (char ch in argument)
        {
            if (ch == '\\')
            {
                backslashes++;
            }
            else if (ch == '"')
            {
                result.Append('\\', backslashes * 2 + 1);
                result.Append('"');
                backslashes = 0;
            }
            else
            {
                if (backslashes > 0)
                {
                    result.Append('\\', backslashes);
                    backslashes = 0;
                }
                result.Append(ch);
            }
        }
        if (backslashes > 0)
            result.Append('\\', backslashes * 2);
        result.Append('"');
        return result.ToString();
    }

    private static void TryKill(Process process)
    {
        try
        {
            if (!process.HasExited)
                process.Kill();
        }
        catch { }
    }
}
