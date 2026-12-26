using System.Threading.Tasks;
using System.Threading;
using System.Collections.Generic;
using System;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Effects;
using System.Xml.Serialization;
using System.Windows.Interop;
using Forms = System.Windows.Forms;

namespace M4aToMp3;

public partial class MainWindow : Window, INotifyPropertyChanged
{
    private readonly string _statePath;
    private readonly object _outputPathLock = new();
    private AppState _state = new();
    private int _selectedBitrate;
    private bool _loadingState;
    private bool _isBusy;
    private CancellationTokenSource? _conversionCts;
    private UpdateInfo? _availableUpdate;
    private int _runItemCount;
    private string _runStatusText = "Добавь M4A-файлы или перетащи их в окно.";
    private string _versionAndUpdateStatus = "Версия " + AppVersion.Current + " · OTA через GitHub";
    private double _overallProgress;
    private bool _qualityClosing;

    public ObservableCollection<QueueEntry> Items { get; } = new();

    public int QueueCount => Items.Count;
    public int DoneCount => Items.Count(x => x.Status == "Готово");
    public int WaitingCount => Items.Count(x => x.Status != "Готово" && x.Status != "Ошибка");
    public Visibility ProgressVisibility => IsBusy ? Visibility.Visible : Visibility.Collapsed;
    public string SelectedQualityLabel => _selectedBitrate == 0 ? "Авто" : _selectedBitrate + " кбит/с";
    public string SelectedQualityDescription => _selectedBitrate == 0
        ? "Подбор для каждого исходного файла"
        : "Ручной битрейт · нажми, чтобы изменить";
    public string OutputDisplay => _state.SaveNextToSource
        ? "Рядом с исходными файлами"
        : (string.IsNullOrWhiteSpace(_state.OutputDirectory) ? "Папка не выбрана" : _state.OutputDirectory);
    public string OverallProgressText => _overallProgress.ToString("0") + "%";
    public string RunStatusText { get => _runStatusText; private set { _runStatusText = value; OnPropertyChanged(); } }
    public string VersionAndUpdateStatus { get => _versionAndUpdateStatus; private set { _versionAndUpdateStatus = value; OnPropertyChanged(); } }
    private string _winampPluginStatus = "Встроен в установщик · доступна офлайн-установка";
    public string WinampPluginStatus { get => _winampPluginStatus; private set { _winampPluginStatus = value; OnPropertyChanged(); } }
    public double OverallProgress { get => _overallProgress; private set { _overallProgress = Math.Max(0, Math.Min(100, value)); OnPropertyChanged(); OnPropertyChanged(nameof(OverallProgressText)); } }
    public bool IsBusy
    {
        get => _isBusy;
        private set
        {
            _isBusy = value;
            OnPropertyChanged();
            OnPropertyChanged(nameof(ProgressVisibility));
            OnPropertyChanged(nameof(ConvertButtonText));
            OnPropertyChanged(nameof(ConvertButtonGlyph));
        }
    }
    public string ConvertButtonText => IsBusy ? "Остановить" : "Конвертировать";
    public string ConvertButtonGlyph => IsBusy ? "Ⅱ" : "▶";

    public event PropertyChangedEventHandler? PropertyChanged;

    public MainWindow()
    {
        InitializeComponent();
        DataContext = this;

        string appData = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            "Конвертер м4а в мп3");
        Directory.CreateDirectory(appData);
        _statePath = Path.Combine(appData, "state.xml");

        _loadingState = true;
        LoadState();
        _selectedBitrate = _state.Bitrate;
        SameFolderRadio.IsChecked = _state.SaveNextToSource;
        CustomFolderRadio.IsChecked = !_state.SaveNextToSource;
        OutputFolderText.Text = _state.OutputDirectory ?? "";
        _loadingState = false;

        foreach (QueueEntry item in Items)
            item.PropertyChanged += QueueItem_PropertyChanged;

        Items.CollectionChanged += (_, _) => RefreshSummaryBindings();
        UpdateQualityChecks();
        RefreshSummaryBindings();
        UpdateNavigation(0);
    }

    private void OnPropertyChanged([CallerMemberName] string? propertyName = null) =>
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propertyName));

    private void RefreshSummaryBindings()
    {
        OnPropertyChanged(nameof(QueueCount));
        OnPropertyChanged(nameof(DoneCount));
        OnPropertyChanged(nameof(WaitingCount));
        OnPropertyChanged(nameof(OutputDisplay));
        UpdateOverallProgress();
    }

    private void QueueItem_PropertyChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(QueueEntry.Status) or nameof(QueueEntry.Progress))
        {
            OnPropertyChanged(nameof(DoneCount));
            OnPropertyChanged(nameof(WaitingCount));
            UpdateOverallProgress();
        }
    }

    private void UpdateOverallProgress()
    {
        if (_runItemCount <= 0)
        {
            if (!IsBusy) OverallProgress = 0;
            return;
        }

        QueueEntry[] runItems = Items.Where(x =>
            x.Status == "Готово" || x.Status == "Ошибка" ||
            x.Status == "Конвертируется" || x.Status == "Анализ аудио…" ||
            x.Status == "В очереди").ToArray();

        int completed = runItems.Count(x => x.Status == "Готово" || x.Status == "Ошибка");
        double partial = runItems
            .Where(x => x.Status == "Конвертируется" || x.Status == "Анализ аудио…")
            .Sum(x => x.Progress / 100d);
        OverallProgress = 100d * Math.Min(_runItemCount, completed + partial) / _runItemCount;
    }

    private string? BrowseForFolder(string title, string? initialFolder)
    {
        using (var dialog = new Forms.FolderBrowserDialog())
        {
            dialog.Description = title;
            dialog.ShowNewFolderButton = true;
            if (!string.IsNullOrWhiteSpace(initialFolder) && Directory.Exists(initialFolder))
                dialog.SelectedPath = initialFolder;

            IntPtr ownerHandle = new WindowInteropHelper(this).Handle;
            Forms.DialogResult result = dialog.ShowDialog(new FormsWindow(ownerHandle));
            return result == Forms.DialogResult.OK ? dialog.SelectedPath : null;
        }
    }

    private sealed class FormsWindow : Forms.IWin32Window
    {
        public IntPtr Handle { get; private set; }

        public FormsWindow(IntPtr handle)
        {
            Handle = handle;
        }
    }

    private void Window_Loaded(object sender, RoutedEventArgs e)
    {
        // Keep the build-time WPF startup test offline and deterministic.
        if (App.IsSmokeTest) return;
        _ = CheckForUpdatesAsync(false);
    }

    private void Window_Closing(object? sender, CancelEventArgs e)
    {
        try
        {
            _conversionCts?.Cancel();
            foreach (QueueEntry item in Items)
            {
                if (item.Status == "Конвертируется" || item.Status == "Анализ аудио…")
                {
                    item.Status = "В очереди";
                    item.Progress = 0;
                }
            }
            SaveState();
        }
        catch { }
    }

    private void TitleBar_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (e.ClickCount == 2)
        {
            WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
            return;
        }
        if (e.LeftButton == MouseButtonState.Pressed)
            DragMove();
    }

    private void Minimize_Click(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;
    private void Maximize_Click(object sender, RoutedEventArgs e) =>
        WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
    private void Close_Click(object sender, RoutedEventArgs e) => Close();

    private void Navigation_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not Button button || button.Tag is null) return;
        int page = Convert.ToInt32(button.Tag);
        HomePage.Visibility = page == 0 ? Visibility.Visible : Visibility.Collapsed;
        QueuePage.Visibility = page == 1 ? Visibility.Visible : Visibility.Collapsed;
        SettingsPage.Visibility = page == 2 ? Visibility.Visible : Visibility.Collapsed;
        UpdateNavigation(page);
    }

    private void UpdateNavigation(int page)
    {
        HomeNavButton.Background = page == 0 ? new SolidColorBrush(Color.FromArgb(44, 184, 167, 255)) : Brushes.Transparent;
        QueueNavButton.Background = page == 1 ? new SolidColorBrush(Color.FromArgb(44, 143, 229, 213)) : Brushes.Transparent;
        SettingsNavButton.Background = page == 2 ? new SolidColorBrush(Color.FromArgb(44, 255, 181, 210)) : Brushes.Transparent;
    }

    private void ShowQueue_Click(object sender, RoutedEventArgs e)
    {
        HomePage.Visibility = Visibility.Collapsed;
        SettingsPage.Visibility = Visibility.Collapsed;
        QueuePage.Visibility = Visibility.Visible;
        UpdateNavigation(1);
    }

    private void AddFiles_Click(object sender, RoutedEventArgs e)
    {
        var dialog = new Microsoft.Win32.OpenFileDialog
        {
            Title = "Выберите M4A-файлы",
            Filter = "Аудиофайлы M4A (*.m4a)|*.m4a",
            Multiselect = true,
            CheckFileExists = true
        };
        if (dialog.ShowDialog(this) == true)
            AddPaths(dialog.FileNames);
    }

    private async void AddFolder_Click(object sender, RoutedEventArgs e)
    {
        string? selectedFolder = BrowseForFolder(
            "Выберите папку с M4A-файлами",
            Environment.GetFolderPath(Environment.SpecialFolder.UserProfile));
        if (string.IsNullOrWhiteSpace(selectedFolder)) return;

        try
        {
            RunStatusText = "Ищу M4A во вложенных папках…";
            string[] paths = await Task.Run(() =>
                Directory.EnumerateFiles(selectedFolder, "*", SearchOption.AllDirectories)
                    .Where(x => string.Equals(Path.GetExtension(x), ".m4a", StringComparison.OrdinalIgnoreCase))
                    .ToArray());
            AddPaths(paths);
        }
        catch (Exception ex)
        {
            RunStatusText = "Не удалось прочитать папку: " + ex.Message;
        }
    }

    private void AddPaths(IEnumerable<string> paths)
    {
        var known = new HashSet<string>(Items.Select(x => x.InputPath), StringComparer.OrdinalIgnoreCase);
        int added = 0;
        foreach (string? path in paths)
        {
            if (string.IsNullOrWhiteSpace(path) || !File.Exists(path)) continue;
            if (!string.Equals(Path.GetExtension(path), ".m4a", StringComparison.OrdinalIgnoreCase)) continue;
            string full;
            try { full = Path.GetFullPath(path); }
            catch { continue; }
            if (!known.Add(full)) continue;

            var entry = new QueueEntry { InputPath = full, Status = "В очереди" };
            entry.PropertyChanged += QueueItem_PropertyChanged;
            Items.Add(entry);
            added++;
        }

        SaveState();
        RefreshSummaryBindings();
        RunStatusText = added > 0
            ? "Добавлено файлов: " + added
            : "Новых M4A-файлов не найдено.";
    }

    private void Window_DragEnter(object sender, System.Windows.DragEventArgs e)
    {
        e.Effects = e.Data.GetDataPresent(DataFormats.FileDrop)
            ? DragDropEffects.Copy
            : DragDropEffects.None;
        e.Handled = true;
    }

    private async void Window_Drop(object sender, System.Windows.DragEventArgs e)
    {
        if (!e.Data.GetDataPresent(DataFormats.FileDrop)) return;
        if (e.Data.GetData(DataFormats.FileDrop) is not string[] dropped || dropped.Length == 0) return;

        try
        {
            var files = await Task.Run(() =>
            {
                var found = new List<string>();
                foreach (string path in dropped)
                {
                    if (File.Exists(path))
                    {
                        if (string.Equals(Path.GetExtension(path), ".m4a", StringComparison.OrdinalIgnoreCase))
                            found.Add(path);
                    }
                    else if (Directory.Exists(path))
                    {
                        try
                        {
                            found.AddRange(Directory.EnumerateFiles(path, "*", SearchOption.AllDirectories)
                                .Where(x => string.Equals(Path.GetExtension(x), ".m4a", StringComparison.OrdinalIgnoreCase)));
                        }
                        catch { }
                    }
                }
                return found;
            });
            AddPaths(files);
            if (files.Count > 0) ShowQueue_Click(this, new RoutedEventArgs());
        }
        catch (Exception ex)
        {
            RunStatusText = "Ошибка при добавлении файлов: " + ex.Message;
        }
    }

    private void RemoveItem_Click(object sender, RoutedEventArgs e)
    {
        if (IsBusy)
        {
            RunStatusText = "Останови конвертацию, чтобы менять очередь.";
            return;
        }
        if (sender is Button button && button.Tag is QueueEntry entry)
        {
            Items.Remove(entry);
            SaveState();
            RefreshSummaryBindings();
        }
    }

    private void ClearQueue_Click(object sender, RoutedEventArgs e)
    {
        if (IsBusy)
        {
            RunStatusText = "Останови конвертацию, чтобы очистить очередь.";
            return;
        }
        if (Items.Count == 0) return;
        var answer = MessageBox.Show(this, "Удалить все записи из очереди? Готовые MP3 останутся на диске.",
            "Очистка очереди", MessageBoxButton.YesNo, MessageBoxImage.Question);
        if (answer != MessageBoxResult.Yes) return;
        Items.Clear();
        SaveState();
        RefreshSummaryBindings();
        RunStatusText = "Очередь очищена.";
    }

    private void OpenQualityPicker_Click(object sender, RoutedEventArgs e)
    {
        if (IsBusy) return;
        UpdateQualityChecks();
        QualityOverlay.Visibility = Visibility.Visible;
        _qualityClosing = false;

        var blur = new BlurEffect { Radius = 0 };
        MainSurface.Effect = blur;
        blur.BeginAnimation(BlurEffect.RadiusProperty, new DoubleAnimation(0, 18,
            TimeSpan.FromMilliseconds(280)) { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut } });

        QualityBackdrop.BeginAnimation(OpacityProperty, new DoubleAnimation(0, .66,
            TimeSpan.FromMilliseconds(220)) { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut } });
        QualityCard.BeginAnimation(OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(260)));
        QualityScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(.84, 1,
            TimeSpan.FromMilliseconds(380)) { EasingFunction = new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = .18 } });
        QualityScale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(.84, 1,
            TimeSpan.FromMilliseconds(380)) { EasingFunction = new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = .18 } });
        QualityTranslate.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(24, 0,
            TimeSpan.FromMilliseconds(330)) { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut } });
    }

    private void CloseQualityPicker_Click(object sender, RoutedEventArgs e) => CloseQualityPicker();

    private void QualityBackdrop_MouseLeftButtonDown(object sender, MouseButtonEventArgs e) => CloseQualityPicker();

    private void CloseQualityPicker()
    {
        if (_qualityClosing || QualityOverlay.Visibility != Visibility.Visible) return;
        _qualityClosing = true;
        QualityBackdrop.BeginAnimation(OpacityProperty, new DoubleAnimation(.66, 0, TimeSpan.FromMilliseconds(150)));
        QualityCard.BeginAnimation(OpacityProperty, new DoubleAnimation(1, 0, TimeSpan.FromMilliseconds(160)));
        QualityScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(1, .94, TimeSpan.FromMilliseconds(170)));
        QualityScale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(1, .94, TimeSpan.FromMilliseconds(170)));
        QualityTranslate.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(0, 12, TimeSpan.FromMilliseconds(170)));
        if (MainSurface.Effect is BlurEffect blur)
            blur.BeginAnimation(BlurEffect.RadiusProperty, new DoubleAnimation(18, 0, TimeSpan.FromMilliseconds(180)));

        var timer = new System.Windows.Threading.DispatcherTimer
        {
            Interval = TimeSpan.FromMilliseconds(185)
        };
        timer.Tick += (_, _) =>
        {
            timer.Stop();
            QualityOverlay.Visibility = Visibility.Collapsed;
            MainSurface.Effect = null;
            QualityScale.ScaleX = .84;
            QualityScale.ScaleY = .84;
            QualityTranslate.Y = 24;
            QualityCard.Opacity = 1;
            _qualityClosing = false;
        };
        timer.Start();
    }

    private void QualityOption_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not Button button || button.Tag is null) return;
        _selectedBitrate = Convert.ToInt32(button.Tag);
        _state.Bitrate = _selectedBitrate;
        UpdateQualityChecks();
        OnPropertyChanged(nameof(SelectedQualityLabel));
        OnPropertyChanged(nameof(SelectedQualityDescription));
        SaveState();
        CloseQualityPicker();
    }

    private void UpdateQualityChecks()
    {
        QualityCheckAuto.Visibility = _selectedBitrate == 0 ? Visibility.Visible : Visibility.Collapsed;
        QualityCheck128.Visibility = _selectedBitrate == 128 ? Visibility.Visible : Visibility.Collapsed;
        QualityCheck192.Visibility = _selectedBitrate == 192 ? Visibility.Visible : Visibility.Collapsed;
        QualityCheck256.Visibility = _selectedBitrate == 256 ? Visibility.Visible : Visibility.Collapsed;
        QualityCheck320.Visibility = _selectedBitrate == 320 ? Visibility.Visible : Visibility.Collapsed;
    }

    private void OpenOutputPicker_Click(object sender, RoutedEventArgs e)
    {
        string initialFolder = Directory.Exists(_state.OutputDirectory)
            ? _state.OutputDirectory
            : Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
        string? selectedFolder = BrowseForFolder("Выберите папку для готовых MP3", initialFolder);
        if (string.IsNullOrWhiteSpace(selectedFolder)) return;
        _state.SaveNextToSource = false;
        _state.OutputDirectory = selectedFolder;
        _loadingState = true;
        SameFolderRadio.IsChecked = false;
        CustomFolderRadio.IsChecked = true;
        OutputFolderText.Text = _state.OutputDirectory;
        _loadingState = false;
        SaveState();
        OnPropertyChanged(nameof(OutputDisplay));
    }

    private void OutputMode_Checked(object sender, RoutedEventArgs e)
    {
        if (_loadingState || SameFolderRadio is null || CustomFolderRadio is null) return;
        _state.SaveNextToSource = SameFolderRadio.IsChecked == true;
        if (!_state.SaveNextToSource && string.IsNullOrWhiteSpace(_state.OutputDirectory))
        {
            _state.SaveNextToSource = true;
            _loadingState = true;
            SameFolderRadio.IsChecked = true;
            CustomFolderRadio.IsChecked = false;
            _loadingState = false;
            OpenOutputPicker_Click(this, new RoutedEventArgs());
            return;
        }
        SaveState();
        OnPropertyChanged(nameof(OutputDisplay));
    }

    private void Convert_Click(object sender, RoutedEventArgs e)
    {
        if (IsBusy)
        {
            _conversionCts?.Cancel();
            RunStatusText = "Останавливаю текущие задачи…";
            return;
        }
        _ = ConvertQueueAsync();
    }

    private async Task ConvertQueueAsync()
    {
        QueueEntry[] pending = Items.Where(x => x.Status != "Готово").ToArray();
        if (pending.Length == 0)
        {
            RunStatusText = "Сначала добавь M4A-файлы.";
            return;
        }
        if (!_state.SaveNextToSource && string.IsNullOrWhiteSpace(_state.OutputDirectory))
        {
            RunStatusText = "Сначала выбери папку сохранения.";
            return;
        }

        string ffmpeg = Path.Combine(AppContext.BaseDirectory, "ffmpeg.exe");
        string ffprobe = Path.Combine(AppContext.BaseDirectory, "ffprobe.exe");
        if (!File.Exists(ffmpeg))
        {
            RunStatusText = "Не найден встроенный FFmpeg. Переустанови приложение.";
            return;
        }

        _runItemCount = pending.Length;
        OverallProgress = 0;
        _conversionCts = new CancellationTokenSource();
        CancellationToken token = _conversionCts.Token;
        IsBusy = true;
        foreach (QueueEntry item in pending)
        {
            item.Status = "В очереди";
            item.ErrorText = "";
            item.Progress = 0;
        }
        RunStatusText = "Полная мощность · " + Environment.ProcessorCount + " логических потоков";
        SaveState();

        int parallelism = Math.Max(1, Math.Min(Environment.ProcessorCount, pending.Length));
        using var semaphore = new SemaphoreSlim(parallelism, parallelism);
        var tasks = pending.Select(async item =>
        {
            try
            {
                await semaphore.WaitAsync(token);
                try
                {
                    await ConvertSingleAsync(item, ffmpeg, ffprobe, token);
                }
                finally
                {
                    semaphore.Release();
                }
            }
            catch (OperationCanceledException)
            {
                if (item.Status != "Готово" && item.Status != "Ошибка")
                {
                    item.Status = "В очереди";
                    item.Progress = 0;
                }
            }
            catch (Exception ex)
            {
                item.Status = "Ошибка";
                item.ErrorText = ex.Message;
            }
            finally
            {
                UpdateOverallProgress();
                SaveState();
            }
        }).ToArray();

        try
        {
            await Task.WhenAll(tasks);
            if (token.IsCancellationRequested)
                RunStatusText = "Конвертация остановлена. Незавершённые файлы остались в очереди.";
            else
            {
                int successful = pending.Count(x => x.Status == "Готово");
                int failures = pending.Count(x => x.Status == "Ошибка");
                RunStatusText = "Готово · успешно: " + successful + " · ошибок: " + failures;
            }
        }
        catch (Exception ex)
        {
            RunStatusText = "Ошибка очереди: " + ex.Message;
        }
        finally
        {
            IsBusy = false;
            _conversionCts?.Dispose();
            _conversionCts = null;
            SaveState();
            RefreshSummaryBindings();
        }
    }

    private async Task ConvertSingleAsync(QueueEntry item, string ffmpeg, string ffprobe, CancellationToken token)
    {
        if (!File.Exists(item.InputPath))
            throw new FileNotFoundException("Исходный файл не найден.", item.InputPath);

        item.Status = "Анализ аудио…";
        item.Progress = 0;
        AudioProbe probe = await ConversionEngine.ProbeAsync(ffprobe, item.InputPath, token);
        item.DurationSeconds = probe.DurationSeconds;
        int bitrate = _selectedBitrate == 0
            ? ConversionEngine.ResolveAutoBitrate(probe.CodecName, probe.BitrateBps)
            : _selectedBitrate;

        string directory = _state.SaveNextToSource
            ? Path.GetDirectoryName(item.InputPath) ?? ""
            : _state.OutputDirectory;
        if (string.IsNullOrWhiteSpace(directory))
            throw new DirectoryNotFoundException("Папка сохранения не выбрана.");
        Directory.CreateDirectory(directory);

        string output = GetUniqueOutputPath(directory, Path.GetFileNameWithoutExtension(item.InputPath));
        item.Status = "Конвертируется";

        await ConversionEngine.EncodeAsync(
            ffmpeg,
            item.InputPath,
            output,
            bitrate,
            probe.DurationSeconds,
            percent =>
            {
                item.Progress = percent;
                UpdateOverallProgress();
            },
            token);

        if (!File.Exists(output) || new FileInfo(output).Length < 128)
            throw new InvalidOperationException("MP3 не был корректно создан.");

        item.OutputPath = output;
        item.Status = "Готово";
        item.Progress = 100;
    }

    private string GetUniqueOutputPath(string directory, string name)
    {
        lock (_outputPathLock)
        {
            string target = Path.Combine(directory, name + ".mp3");
            int suffix = 2;
            while (File.Exists(target))
            {
                target = Path.Combine(directory, name + " (" + suffix + ").mp3");
                suffix++;
            }
            return target;
        }
    }

    private void OpenOutputFolderInExplorer()
    {
        if (!_state.SaveNextToSource && Directory.Exists(_state.OutputDirectory))
            Process.Start(new ProcessStartInfo("explorer.exe", "\"" + _state.OutputDirectory + "\"") { UseShellExecute = true });
    }

    private void LoadState()
    {
        if (!File.Exists(_statePath))
        {
            _state = new AppState();
            _selectedBitrate = 0;
            return;
        }

        try
        {
            var serializer = new XmlSerializer(typeof(AppState));
            using var stream = File.OpenRead(_statePath);
            _state = (AppState?)serializer.Deserialize(stream) ?? new AppState();
        }
        catch
        {
            _state = new AppState();
        }

        foreach (QueueEntry item in _state.Items ?? new List<QueueEntry>())
        {
            if (item.Status == "Конвертация" || item.Status == "Конвертируется" || item.Status == "Анализ аудио…")
                item.Status = "В очереди";
            if (!File.Exists(item.InputPath) && item.Status != "Готово")
                item.Status = "Файл не найден";
            item.Progress = item.Status == "Готово" ? 100 : 0;
            Items.Add(item);
        }

        _state.Items = Items.ToList();
        _selectedBitrate = _state.Bitrate;
        if (_selectedBitrate is not (0 or 128 or 192 or 256 or 320))
            _selectedBitrate = 320;
        _state.Bitrate = _selectedBitrate;
    }

    private void SaveState()
    {
        try
        {
            _state.Items = Items.ToList();
            _state.Bitrate = _selectedBitrate;
            _state.SaveNextToSource = SameFolderRadio.IsChecked != false;
            if (CustomFolderRadio.IsChecked == true && !string.IsNullOrWhiteSpace(OutputFolderText.Text))
                _state.OutputDirectory = OutputFolderText.Text;
            string temp = _statePath + ".tmp";
            var serializer = new XmlSerializer(typeof(AppState));
            using (var stream = File.Create(temp))
                serializer.Serialize(stream, _state);
            if (File.Exists(_statePath)) File.Delete(_statePath);
            File.Move(temp, _statePath);
        }
        catch { }
    }


    private async void InstallWinampPlugin_Click(object sender, RoutedEventArgs e)
    {
        if (IsBusy)
        {
            WinampPluginStatus = "Сначала дождись завершения конвертации.";
            return;
        }

        string? winampRoot = FindWinampRoot();
        if (string.IsNullOrWhiteSpace(winampRoot))
        {
            string? selectedFolder = BrowseForFolder(
                "Выбери папку установки Winamp или WACUP",
                Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86));
            if (string.IsNullOrWhiteSpace(selectedFolder)) return;
            winampRoot = selectedFolder;
        }

        string? playerExe = FindWinampExecutable(winampRoot);
        if (playerExe is null)
        {
            WinampPluginStatus = "Не найдены winamp.exe или wacup.exe в выбранной папке.";
            MessageBox.Show(this,
                "Выбери именно папку, где находится winamp.exe или wacup.exe, а не папку Plugins.",
                "Папка Winamp не найдена", MessageBoxButton.OK, MessageBoxImage.Warning);
            return;
        }

        if (Process.GetProcessesByName("winamp").Length > 0 ||
            Process.GetProcessesByName("wacup").Length > 0)
        {
            MessageBox.Show(this,
                "Перед установкой закрой Winamp/WACUP. Плагин загружается в память плеера, и Windows не даст безопасно заменить занятую DLL.",
                "Закрой Winamp", MessageBoxButton.OK, MessageBoxImage.Information);
            WinampPluginStatus = "Ожидает закрытия Winamp.";
            return;
        }

        string bundledArchive = Path.Combine(AppContext.BaseDirectory,
            "WinampPlugin", "M4A-to-MP3-Winamp-Plugin.zip");
        string? downloadedArchive = null;
        bool useBundledPlugin = File.Exists(bundledArchive);
        Version pluginVersion = AppVersion.Parsed;

        UpdateTitle.Text = useBundledPlugin ? "Установка Winamp Input" : "Загрузка Winamp Input";
        UpdateDescription.Text = useBundledPlugin
            ? "Плагин уже входит в конвертер. Установка доступна без интернета."
            : "Встроенный пакет не найден. Попробую получить последнюю версию с GitHub.";
        UpdateProgressBar.Visibility = useBundledPlugin ? Visibility.Collapsed : Visibility.Visible;
        UpdateProgressBar.Value = 0;
        UpdateProgressText.Visibility = Visibility.Visible;
        UpdateProgressText.Text = useBundledPlugin
            ? "Используется встроенный пакет · офлайн"
            : "Проверка релиза…";
        UpdateActionButton.Visibility = Visibility.Collapsed;
        UpdateOverlay.Visibility = Visibility.Visible;

        try
        {
            string archivePath;
            if (useBundledPlugin)
            {
                archivePath = bundledArchive;
            }
            else
            {
                UpdateInfo? pluginRelease = await UpdateService.GetLatestWinampPluginReleaseAsync();
                if (pluginRelease is null)
                    throw new InvalidOperationException("Встроенный пакет отсутствует, а ZIP-пакет Winamp-плагина не найден в GitHub Releases.");

                pluginVersion = pluginRelease.Version;
                downloadedArchive = Path.Combine(Path.GetTempPath(),
                    "M4A-to-MP3-Winamp-Plugin-" + pluginRelease.Version + "-" + Guid.NewGuid().ToString("N") + ".zip");
                var progress = new Progress<double>(value =>
                {
                    UpdateProgressBar.Value = value;
                    UpdateProgressText.Text = "Загружаю плагин · " + value.ToString("0") + "%";
                });

                await UpdateService.DownloadInstallerAsync(
                    pluginRelease.AssetUrl, downloadedArchive, progress, CancellationToken.None, pluginRelease.Sha256);
                archivePath = downloadedArchive;
            }

            string architecture = ReadExecutableArchitecture(playerExe);
            bool legacyAnsi = architecture == "x86" && IsClassicWinamp(playerExe);
            string pluginVariant = legacyAnsi ? "x86-ansi" : architecture;
            string pluginFolder = Path.Combine(winampRoot, "Plugins");
            Directory.CreateDirectory(pluginFolder);

            using (ZipArchive archive = ZipFile.OpenRead(archivePath))
            {
                string dllEntryName = pluginVariant + "/in_m4a.dll";
                ZipArchiveEntry dllEntry = archive.GetEntry(dllEntryName)
                    ?? throw new InvalidDataException("В пакете не найдена DLL для " + pluginVariant + ".");

                ZipArchiveEntry ffmpegEntry = archive.GetEntry("in_m4a_ffmpeg.exe")
                    ?? throw new InvalidDataException("В пакете отсутствует FFmpeg-helper.");
                ZipArchiveEntry ffprobeEntry = archive.GetEntry("in_m4a_ffprobe.exe")
                    ?? throw new InvalidDataException("В пакете отсутствует FFprobe-helper.");

                ExtractEntry(dllEntry, Path.Combine(pluginFolder, "in_m4a.dll"));
                ExtractEntry(ffmpegEntry, Path.Combine(pluginFolder, "in_m4a_ffmpeg.exe"));
                ExtractEntry(ffprobeEntry, Path.Combine(pluginFolder, "in_m4a_ffprobe.exe"));

                ZipArchiveEntry? readme = archive.GetEntry("README.txt");
                if (readme is not null)
                    ExtractEntry(readme, Path.Combine(pluginFolder, "M4A-Input-README.txt"));
            }

            if (downloadedArchive is not null)
            {
                try { File.Delete(downloadedArchive); } catch { }
            }

            UpdateOverlay.Visibility = Visibility.Collapsed;
            WinampPluginStatus = "Установлен · " + pluginVariant + " · v" + pluginVersion;
            MessageBox.Show(this,
                "Оригинальный M4A Input-плагин установлен.\n\n"
                + "Папка: " + pluginFolder + "\n"
                + "Вариант: " + pluginVariant + (legacyAnsi ? " (совместимость с Winamp 5.05 Pro)" : "") + "\n"
                + "Источник: " + (useBundledPlugin ? "встроенный пакет, интернет не потребовался." : "GitHub Releases.") + "\n\n"
                + "Запусти Winamp и открой M4A-файл обычным способом.",
                "Winamp-плагин установлен", MessageBoxButton.OK, MessageBoxImage.Information);
        }
        catch (Exception ex)
        {
            if (downloadedArchive is not null)
            {
                try { File.Delete(downloadedArchive); } catch { }
            }

            UpdateOverlay.Visibility = Visibility.Collapsed;
            WinampPluginStatus = "Не удалось установить: " + ex.Message;
            MessageBox.Show(this,
                "Не удалось установить Winamp Input-плагин.\n\n" + ex.Message,
                "Ошибка установки плагина", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private static void ExtractEntry(ZipArchiveEntry entry, string destination)
    {
        using Stream input = entry.Open();
        using var output = new FileStream(destination, FileMode.Create, FileAccess.Write, FileShare.None);
        input.CopyTo(output);
    }

    private static string? FindWinampExecutable(string folder)
    {
        string[] candidates =
        {
            Path.Combine(folder, "winamp.exe"),
            Path.Combine(folder, "wacup.exe"),
            Path.Combine(folder, "Winamp", "winamp.exe")
        };
        return candidates.FirstOrDefault(File.Exists);
    }

    private static string? FindWinampRoot()
    {
        var registryLocations = new[]
        {
            (Microsoft.Win32.Registry.LocalMachine, @"SOFTWARE\WOW6432Node\Winamp"),
            (Microsoft.Win32.Registry.LocalMachine, @"SOFTWARE\Winamp"),
            (Microsoft.Win32.Registry.CurrentUser, @"SOFTWARE\Winamp"),
            (Microsoft.Win32.Registry.CurrentUser, @"SOFTWARE\WOW6432Node\Winamp")
        };

        foreach (var (hive, keyPath) in registryLocations)
        {
            try
            {
                using (Microsoft.Win32.RegistryKey key = hive.OpenSubKey(keyPath))
                {
                    string? candidate = key == null ? null :
                        key.GetValue("InstallLocation") as string ??
                        key.GetValue("InstallPath") as string ??
                        key.GetValue("Path") as string;
                    if (!string.IsNullOrWhiteSpace(candidate) && FindWinampExecutable(candidate) is not null)
                        return candidate;
                }
            }
            catch { }
        }

        string pf86 = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86);
        string pf64 = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles);
        string[] common =
        {
            Path.Combine(pf86, "Winamp"),
            Path.Combine(pf64, "Winamp"),
            Path.Combine(pf86, "WACUP"),
            Path.Combine(pf64, "WACUP")
        };
        return common.FirstOrDefault(x => FindWinampExecutable(x) is not null);
    }

    private static bool IsClassicWinamp(string executablePath)
    {
        try
        {
            FileVersionInfo version = FileVersionInfo.GetVersionInfo(executablePath);
            int major = version.FileMajorPart;
            int minor = version.FileMinorPart;

            // Winamp 5.05 uses the classic ANSI Input API. The Unicode API is
            // used by Winamp 5.3+; unknown version resources default
            // to ANSI for 32-bit players to maximize old-player compatibility.
            return major == 0 || major < 5 || (major == 5 && minor < 30);
        }
        catch
        {
            return true;
        }
    }

    private static string ReadExecutableArchitecture(string executablePath)
    {
        using var stream = new FileStream(executablePath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
        using var reader = new BinaryReader(stream);
        if (stream.Length < 64) throw new InvalidDataException("Некорректный EXE Winamp.");
        stream.Position = 0x3C;
        int peOffset = reader.ReadInt32();
        if (peOffset < 0 || peOffset + 6 > stream.Length)
            throw new InvalidDataException("Некорректный PE-заголовок Winamp.");
        stream.Position = peOffset;
        if (reader.ReadUInt32() != 0x00004550)
            throw new InvalidDataException("Не найден PE-заголовок Winamp.");
        ushort machine = reader.ReadUInt16();
        return machine switch
        {
            0x8664 => "x64",
            0x014c => "x86",
            _ => throw new InvalidOperationException("Неизвестная архитектура Winamp (0x" + machine.ToString("X4") + ").")
        };
    }

    private async void CheckUpdates_Click(object sender, RoutedEventArgs e) =>
        await CheckForUpdatesAsync(true);

    private async Task CheckForUpdatesAsync(bool manual)
    {
        VersionAndUpdateStatus = "Проверяю GitHub Releases…";
        try
        {
            UpdateInfo? latest = await UpdateService.GetLatestWindowsReleaseAsync();
            if (latest is not null && latest.Version > AppVersion.Parsed)
            {
                _availableUpdate = latest;
                UpdateTitle.Text = "Доступна версия " + latest.Version;
                UpdateDescription.Text = "Текущая версия: " + AppVersion.Current +
                    ". Новая версия будет загружена с GitHub и установлена поверх текущей.";
                UpdateProgressBar.Visibility = Visibility.Collapsed;
                UpdateProgressText.Visibility = Visibility.Collapsed;
                UpdateActionButton.Visibility = Visibility.Visible;
                UpdateActionButton.IsEnabled = true;
                UpdateActionButton.Content = "Скачать и установить";
                UpdateOverlay.Visibility = Visibility.Visible;
                VersionAndUpdateStatus = "Доступна версия " + latest.Version;
            }
            else
            {
                VersionAndUpdateStatus = "Установлена последняя версия · " + AppVersion.Current;
                if (manual)
                {
                    UpdateTitle.Text = "У тебя актуальная версия";
                    UpdateDescription.Text = "Версия " + AppVersion.Current +
                        " уже последняя для Windows. Новые версии проверяются через GitHub Releases.";
                    UpdateProgressBar.Visibility = Visibility.Collapsed;
                    UpdateProgressText.Visibility = Visibility.Collapsed;
                    UpdateActionButton.Visibility = Visibility.Collapsed;
                    UpdateOverlay.Visibility = Visibility.Visible;
                }
            }
        }
        catch (Exception ex)
        {
            VersionAndUpdateStatus = "Не удалось проверить GitHub · " + ex.Message;
            if (manual)
            {
                UpdateTitle.Text = "Проверка не удалась";
                UpdateDescription.Text = "Не удалось связаться с GitHub. Проверь подключение и повтори попытку.";
                UpdateActionButton.Visibility = Visibility.Collapsed;
                UpdateOverlay.Visibility = Visibility.Visible;
            }
        }
    }

    private void DismissUpdate_Click(object sender, RoutedEventArgs e) => UpdateOverlay.Visibility = Visibility.Collapsed;

    private async void DownloadUpdate_Click(object sender, RoutedEventArgs e)
    {
        if (_availableUpdate is null) return;
        UpdateActionButton.IsEnabled = false;
        UpdateActionButton.Content = "Загрузка…";
        UpdateProgressBar.Visibility = Visibility.Visible;
        UpdateProgressText.Visibility = Visibility.Visible;
        UpdateProgressBar.Value = 0;

        try
        {
            string installer = Path.Combine(Path.GetTempPath(), "M4A-to-MP3-Setup-" + _availableUpdate.Version + ".exe");
            var progress = new Progress<double>(value =>
            {
                UpdateProgressBar.Value = value;
                UpdateProgressText.Text = "Загрузка установщика · " + value.ToString("0") + "%";
            });
            await UpdateService.DownloadInstallerAsync(_availableUpdate.AssetUrl, installer, progress, CancellationToken.None, _availableUpdate.Sha256);

            SaveState();
            var start = new ProcessStartInfo
            {
                FileName = installer,
                Arguments = "/SILENT /SUPPRESSMSGBOXES /NORESTART /CLOSEAPPLICATIONS /FORCECLOSEAPPLICATIONS",
                UseShellExecute = true,
                Verb = "runas"
            };
            Process.Start(start);
            Application.Current.Shutdown();
        }
        catch (Exception ex)
        {
            UpdateActionButton.IsEnabled = true;
            UpdateActionButton.Content = "Повторить";
            UpdateProgressText.Text = "Не удалось установить: " + ex.Message;
        }
    }

    private void DismissVersionNotice_Click(object sender, RoutedEventArgs e) =>
        UpdateOverlay.Visibility = Visibility.Collapsed;
}