using System;
using System.Collections.Generic;
using System.IO;
using System.Threading;
using System.Threading.Tasks;
using M4aToMp3;

internal static class Program
{
    private static int Main(string[] args)
    {
        try
        {
            RunAsync(args).GetAwaiter().GetResult();
            Console.WriteLine("ConversionEngine probe/encode/quoted-path/progress smoke test: PASS");
            return 0;
        }
        catch (Exception ex)
        {
            Console.Error.WriteLine(ex.ToString());
            return 1;
        }
    }

    private static async Task RunAsync(string[] args)
    {
        if (args.Length != 4)
            throw new ArgumentException("Expected ffmpeg, ffprobe, input M4A and output MP3 paths.");

        string ffmpeg = args[0];
        string ffprobe = args[1];
        string input = args[2];
        string output = args[3];

        AudioProbe probe = await ConversionEngine.ProbeAsync(ffprobe, input, CancellationToken.None);
        if (!string.Equals(probe.CodecName, "aac", StringComparison.OrdinalIgnoreCase))
            throw new InvalidDataException("FFprobe did not identify the AAC source.");
        if (!probe.BitrateBps.HasValue || probe.DurationSeconds <= 0)
            throw new InvalidDataException("FFprobe did not return bitrate and duration metadata.");

        if (ConversionEngine.ResolveAutoBitrate("aac", 128000) != 128 ||
            ConversionEngine.ResolveAutoBitrate("aac", 192000) != 192 ||
            ConversionEngine.ResolveAutoBitrate("aac", 240000) != 256 ||
            ConversionEngine.ResolveAutoBitrate("aac", 320000) != 320 ||
            ConversionEngine.ResolveAutoBitrate("alac", null) != 320)
            throw new InvalidOperationException("Automatic bitrate selection regression.");

        var progress = new List<double>();
        await ConversionEngine.EncodeAsync(
            ffmpeg, input, output, 320, probe.DurationSeconds,
            value => progress.Add(value), CancellationToken.None);

        if (!File.Exists(output) || new FileInfo(output).Length < 128)
            throw new InvalidDataException("ConversionEngine did not create an MP3 file.");
        if (progress.Count == 0 || progress[progress.Count - 1] < 100)
            throw new InvalidOperationException("ConversionEngine did not report completed progress.");
    }
}
