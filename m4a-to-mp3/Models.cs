using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.IO;
using System.Runtime.CompilerServices;
using System.Xml.Serialization;
using System.Windows.Media;

namespace M4aToMp3;

[Serializable]
public sealed class QueueEntry : INotifyPropertyChanged
{
    private string _inputPath = "";
    private string _status = "В очереди";
    private string _outputPath = "";
    private string _errorText = "";
    private double _progress;
    private double _durationSeconds;

    public string InputPath { get => _inputPath; set { _inputPath = value ?? ""; OnPropertyChanged(); OnPropertyChanged(nameof(DisplayName)); OnPropertyChanged(nameof(SizeText)); } }
    public string Status { get => _status; set { _status = value ?? ""; OnPropertyChanged(); OnPropertyChanged(nameof(StatusBrush)); } }
    public string OutputPath { get => _outputPath; set { _outputPath = value ?? ""; OnPropertyChanged(); } }
    public string ErrorText { get => _errorText; set { _errorText = value ?? ""; OnPropertyChanged(); } }

    [XmlIgnore]
    public double Progress { get => _progress; set { _progress = Math.Max(0, Math.Min(100, value)); OnPropertyChanged(); OnPropertyChanged(nameof(ProgressText)); } }

    [XmlIgnore]
    public double DurationSeconds { get => _durationSeconds; set { _durationSeconds = Math.Max(0, value); OnPropertyChanged(); } }

    [XmlIgnore]
    public string DisplayName => Path.GetFileName(InputPath);

    [XmlIgnore]
    public string SizeText
    {
        get
        {
            try
            {
                if (File.Exists(InputPath))
                {
                    long size = new FileInfo(InputPath).Length;
                    if (size >= 1024L * 1024L * 1024L) return (size / 1073741824d).ToString("0.0") + " ГБ";
                    if (size >= 1024L * 1024L) return (size / 1048576d).ToString("0.0") + " МБ";
                    return (size / 1024d).ToString("0") + " КБ";
                }
            }
            catch { }
            return "Размер неизвестен";
        }
    }

    [XmlIgnore]
    public string ProgressText => Progress > 0 && Progress < 100 ? Progress.ToString("0") + "%" : Status;

    [XmlIgnore]
    public System.Windows.Media.Brush StatusBrush => Status switch
    {
        "Готово" => new SolidColorBrush(Color.FromRgb(143, 229, 213)),
        "Ошибка" or "Файл не найден" => new SolidColorBrush(Color.FromRgb(255, 181, 210)),
        "Конвертируется" or "Анализ аудио…" => new SolidColorBrush(Color.FromRgb(184, 167, 255)),
        _ => new SolidColorBrush(Color.FromRgb(170, 169, 190))
    };

    public event PropertyChangedEventHandler? PropertyChanged;
    private void OnPropertyChanged([CallerMemberName] string? name = null) =>
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));
}

[Serializable]
public sealed class AppState
{
    public List<QueueEntry> Items { get; set; } = new();
    public bool SaveNextToSource { get; set; } = true;
    public string OutputDirectory { get; set; } = "";
    public int Bitrate { get; set; } = 0;
}

public static class AppVersion
{
    public const string Current = "2.0.2";
    public static Version Parsed => Version.Parse(Current);
}