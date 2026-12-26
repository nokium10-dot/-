using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Windows.Forms;
using System.Xml.Serialization;

namespace M4aToMp3
{
    public sealed class MainForm : Form
    {
        private readonly Color BackColorMain = Color.FromArgb(17, 24, 39);
        private readonly Color PanelColor = Color.FromArgb(26, 35, 51);
        private readonly Color AccentColor = Color.FromArgb(50, 190, 130);
        private readonly Color TextColor = Color.FromArgb(238, 242, 247);
        private readonly Color MutedColor = Color.FromArgb(151, 164, 184);

        private readonly List<QueueEntry> items = new List<QueueEntry>();
        private readonly ListView queueView = new ListView();
        private readonly Label summaryLabel = new Label();
        private readonly Label statusLabel = new Label();
        private readonly ComboBox bitrateBox = new ComboBox();
        private readonly RadioButton sameFolderRadio = new RadioButton();
        private readonly RadioButton customFolderRadio = new RadioButton();
        private readonly TextBox outputFolderBox = new TextBox();
        private readonly Button browseOutputButton = new Button();
        private readonly Button addFilesButton = new Button();
        private readonly Button addFolderButton = new Button();
        private readonly Button removeButton = new Button();
        private readonly Button clearButton = new Button();
        private readonly Button convertButton = new Button();
        private readonly ProgressBar progressBar = new ProgressBar();
        private readonly BackgroundWorker worker = new BackgroundWorker();

        private string statePath;
        private bool updatingControls;
        private int completedThisRun;
        private int failedThisRun;

        public MainForm()
        {
            Text = "Конвертер м4а в мп3";
            StartPosition = FormStartPosition.CenterScreen;
            MinimumSize = new Size(850, 600);
            Size = new Size(1040, 710);
            BackColor = BackColorMain;
            ForeColor = TextColor;
            Font = new Font("Segoe UI", 9F, FontStyle.Regular);
            AllowDrop = true;

            string dataDirectory = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                "Конвертер м4а в мп3");
            if (!Directory.Exists(dataDirectory)) Directory.CreateDirectory(dataDirectory);
            statePath = Path.Combine(dataDirectory, "state.xml");

            BuildInterface();
            LoadState();
            RefreshQueue();

            worker.WorkerReportsProgress = true;
            worker.DoWork += WorkerDoWork;
            worker.ProgressChanged += WorkerProgressChanged;
            worker.RunWorkerCompleted += WorkerCompleted;

            DragEnter += MainDragEnter;
            DragDrop += MainDragDrop;
            queueView.DragEnter += MainDragEnter;
            queueView.DragDrop += MainDragDrop;
            FormClosing += MainFormClosing;
        }

        private void BuildInterface()
        {
            Panel header = new Panel();
            header.Dock = DockStyle.Top;
            header.Height = 104;
            header.BackColor = PanelColor;
            Controls.Add(header);

            Label title = new Label();
            title.Text = "Конвертер м4а в мп3";
            title.Font = new Font("Segoe UI Semibold", 21F, FontStyle.Bold);
            title.ForeColor = TextColor;
            title.Location = new Point(28, 19);
            title.AutoSize = true;
            header.Controls.Add(title);

            Label subtitle = new Label();
            subtitle.Text = "Пакетная конвертация аудио в MP3";
            subtitle.Font = new Font("Segoe UI", 9.5F);
            subtitle.ForeColor = MutedColor;
            subtitle.Location = new Point(31, 62);
            subtitle.AutoSize = true;
            header.Controls.Add(subtitle);

            Panel main = new Panel();
            main.Dock = DockStyle.Fill;
            main.Padding = new Padding(24, 18, 24, 18);
            Controls.Add(main);

            Label queueTitle = new Label();
            queueTitle.Text = "Файлы для конвертации";
            queueTitle.Font = new Font("Segoe UI Semibold", 12F, FontStyle.Bold);
            queueTitle.ForeColor = TextColor;
            queueTitle.Location = new Point(0, 5);
            queueTitle.AutoSize = true;
            main.Controls.Add(queueTitle);

            addFilesButton.Text = "+ Добавить файлы";
            StyleButton(addFilesButton, AccentColor, Color.White);
            addFilesButton.Location = new Point(0, 42);
            addFilesButton.Size = new Size(145, 36);
            addFilesButton.Click += AddFilesClick;
            main.Controls.Add(addFilesButton);

            addFolderButton.Text = "Добавить папку";
            StyleButton(addFolderButton, Color.FromArgb(49, 65, 87), TextColor);
            addFolderButton.Location = new Point(154, 42);
            addFolderButton.Size = new Size(135, 36);
            addFolderButton.Click += AddFolderClick;
            main.Controls.Add(addFolderButton);

            removeButton.Text = "Убрать выбранное";
            StyleButton(removeButton, Color.FromArgb(49, 65, 87), TextColor);
            removeButton.Location = new Point(300, 42);
            removeButton.Size = new Size(150, 36);
            removeButton.Click += RemoveClick;
            main.Controls.Add(removeButton);

            clearButton.Text = "Очистить список";
            StyleButton(clearButton, Color.FromArgb(49, 65, 87), TextColor);
            clearButton.Location = new Point(461, 42);
            clearButton.Size = new Size(135, 36);
            clearButton.Click += ClearClick;
            main.Controls.Add(clearButton);

            queueView.Location = new Point(0, 91);
            queueView.Size = new Size(960, 310);
            queueView.Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right;
            queueView.View = View.Details;
            queueView.FullRowSelect = true;
            queueView.GridLines = false;
            queueView.HideSelection = false;
            queueView.MultiSelect = true;
            queueView.AllowDrop = true;
            queueView.BackColor = Color.FromArgb(22, 31, 46);
            queueView.ForeColor = TextColor;
            queueView.BorderStyle = BorderStyle.FixedSingle;
            queueView.Font = new Font("Segoe UI", 9F);
            queueView.Columns.Add("Имя файла", 400);
            queueView.Columns.Add("Размер", 105);
            queueView.Columns.Add("Формат", 85);
            queueView.Columns.Add("Состояние", 150);
            queueView.Columns.Add("Результат", 210);
            queueView.DoubleClick += QueueDoubleClick;
            main.Controls.Add(queueView);

            summaryLabel.Text = "Файлов: 0";
            summaryLabel.ForeColor = MutedColor;
            summaryLabel.AutoSize = true;
            summaryLabel.Location = new Point(2, 410);
            summaryLabel.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
            main.Controls.Add(summaryLabel);

            Panel settings = new Panel();
            settings.BackColor = PanelColor;
            settings.Location = new Point(0, 440);
            settings.Size = new Size(960, 116);
            settings.Anchor = AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right;
            settings.Padding = new Padding(14);
            main.Controls.Add(settings);

            Label saveTitle = new Label();
            saveTitle.Text = "Куда сохранять MP3";
            saveTitle.ForeColor = MutedColor;
            saveTitle.Location = new Point(14, 10);
            saveTitle.AutoSize = true;
            settings.Controls.Add(saveTitle);

            sameFolderRadio.Text = "Рядом с исходными файлами";
            sameFolderRadio.ForeColor = TextColor;
            sameFolderRadio.Location = new Point(14, 34);
            sameFolderRadio.AutoSize = true;
            sameFolderRadio.Checked = true;
            sameFolderRadio.CheckedChanged += OutputModeChanged;
            settings.Controls.Add(sameFolderRadio);

            customFolderRadio.Text = "В отдельную папку";
            customFolderRadio.ForeColor = TextColor;
            customFolderRadio.Location = new Point(14, 62);
            customFolderRadio.AutoSize = true;
            customFolderRadio.CheckedChanged += OutputModeChanged;
            settings.Controls.Add(customFolderRadio);

            outputFolderBox.Location = new Point(190, 61);
            outputFolderBox.Size = new Size(420, 25);
            outputFolderBox.Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right;
            outputFolderBox.BackColor = Color.FromArgb(17, 24, 39);
            outputFolderBox.ForeColor = TextColor;
            outputFolderBox.BorderStyle = BorderStyle.FixedSingle;
            outputFolderBox.TextChanged += OutputFolderChanged;
            settings.Controls.Add(outputFolderBox);

            browseOutputButton.Text = "Обзор…";
            StyleButton(browseOutputButton, Color.FromArgb(49, 65, 87), TextColor);
            browseOutputButton.Location = new Point(620, 57);
            browseOutputButton.Size = new Size(90, 30);
            browseOutputButton.Anchor = AnchorStyles.Top | AnchorStyles.Right;
            browseOutputButton.Click += BrowseOutputClick;
            settings.Controls.Add(browseOutputButton);

            Label qualityTitle = new Label();
            qualityTitle.Text = "Качество";
            qualityTitle.ForeColor = MutedColor;
            qualityTitle.Location = new Point(745, 10);
            qualityTitle.AutoSize = true;
            settings.Controls.Add(qualityTitle);

            bitrateBox.DropDownStyle = ComboBoxStyle.DropDownList;
            bitrateBox.Items.Add("320 кбит/с — максимум");
            bitrateBox.Items.Add("256 кбит/с");
            bitrateBox.Items.Add("192 кбит/с");
            bitrateBox.Items.Add("128 кбит/с");
            bitrateBox.SelectedIndex = 0;
            bitrateBox.Location = new Point(745, 35);
            bitrateBox.Size = new Size(195, 28);
            bitrateBox.Anchor = AnchorStyles.Top | AnchorStyles.Right;
            bitrateBox.BackColor = Color.FromArgb(17, 24, 39);
            bitrateBox.ForeColor = TextColor;
            bitrateBox.SelectedIndexChanged += BitrateChanged;
            settings.Controls.Add(bitrateBox);

            statusLabel.Text = "Готово к работе";
            statusLabel.ForeColor = MutedColor;
            statusLabel.Location = new Point(2, 568);
            statusLabel.AutoSize = true;
            statusLabel.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
            main.Controls.Add(statusLabel);

            progressBar.Location = new Point(0, 594);
            progressBar.Size = new Size(690, 14);
            progressBar.Anchor = AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right;
            progressBar.Style = ProgressBarStyle.Continuous;
            main.Controls.Add(progressBar);

            convertButton.Text = "Конвертировать";
            StyleButton(convertButton, AccentColor, Color.White);
            convertButton.Font = new Font("Segoe UI Semibold", 10F, FontStyle.Bold);
            convertButton.Size = new Size(230, 46);
            convertButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Right;
            convertButton.Location = new Point(730, 574);
            convertButton.Click += ConvertClick;
            main.Controls.Add(convertButton);

            header.BringToFront();

            main.Resize += delegate
            {
                queueView.Width = main.ClientSize.Width - 48;
                settings.Width = main.ClientSize.Width - 48;
                progressBar.Width = main.ClientSize.Width - 320;
                convertButton.Left = main.ClientSize.Width - 254;
                queueView.Height = Math.Max(170, main.ClientSize.Height - 350);
                summaryLabel.Top = queueView.Bottom + 9;
                settings.Top = summaryLabel.Bottom + 11;
                statusLabel.Top = settings.Bottom + 12;
                progressBar.Top = statusLabel.Bottom + 7;
                convertButton.Top = main.ClientSize.Height - convertButton.Height - 4;
            };

            outputFolderBox.Enabled = false;
            browseOutputButton.Enabled = false;
        }

        private void StyleButton(Button button, Color back, Color fore)
        {
            button.FlatStyle = FlatStyle.Flat;
            button.FlatAppearance.BorderSize = 0;
            button.BackColor = back;
            button.ForeColor = fore;
            button.Cursor = Cursors.Hand;
            button.Font = new Font("Segoe UI Semibold", 9F, FontStyle.Bold);
            button.UseVisualStyleBackColor = false;
        }

        private void AddFilesClick(object sender, EventArgs e)
        {
            using (OpenFileDialog dialog = new OpenFileDialog())
            {
                dialog.Title = "Выберите M4A-файлы";
                dialog.Filter = "Аудиофайлы M4A (*.m4a)|*.m4a";
                dialog.Multiselect = true;
                if (dialog.ShowDialog(this) == DialogResult.OK)
                    AddPaths(dialog.FileNames);
            }
        }

        private void AddFolderClick(object sender, EventArgs e)
        {
            using (FolderBrowserDialog dialog = new FolderBrowserDialog())
            {
                dialog.Description = "Выберите папку с M4A-файлами";
                if (dialog.ShowDialog(this) == DialogResult.OK)
                {
                    try
                    {
                        string[] paths = Directory.GetFiles(dialog.SelectedPath, "*.m4a", SearchOption.AllDirectories);
                        AddPaths(paths);
                    }
                    catch (Exception ex)
                    {
                        MessageBox.Show(this, "Не удалось прочитать папку:\r\n" + ex.Message,
                            Text, MessageBoxButtons.OK, MessageBoxIcon.Warning);
                    }
                }
            }
        }

        private void AddPaths(IEnumerable<string> paths)
        {
            int added = 0;
            HashSet<string> existing = new HashSet<string>(
                items.Select(x => x.InputPath), StringComparer.OrdinalIgnoreCase);
            queueView.BeginUpdate();
            foreach (string path in paths)
            {
                if (String.IsNullOrEmpty(path) || !File.Exists(path)) continue;
                if (!String.Equals(Path.GetExtension(path), ".m4a", StringComparison.OrdinalIgnoreCase)) continue;
                string full = Path.GetFullPath(path);
                if (existing.Contains(full)) continue;
                QueueEntry entry = new QueueEntry();
                entry.InputPath = full;
                items.Add(entry);
                existing.Add(full);
                AddQueueRow(entry);
                added++;
            }
            queueView.EndUpdate();
            SaveState();
            UpdateSummary();
            if (added > 0) statusLabel.Text = "Добавлено файлов: " + added;
        }

        private void AddQueueRow(QueueEntry entry)
        {
            string name = Path.GetFileName(entry.InputPath);
            string size = "—";
            try { size = FormatBytes(new FileInfo(entry.InputPath).Length); } catch { }
            ListViewItem row = new ListViewItem(name);
            row.SubItems.Add(size);
            row.SubItems.Add(".M4A");
            row.SubItems.Add(entry.Status);
            row.SubItems.Add(String.IsNullOrEmpty(entry.OutputPath) ? "—" : Path.GetFileName(entry.OutputPath));
            row.Tag = entry;
            if (entry.Status == "Готово") row.ForeColor = Color.FromArgb(120, 213, 164);
            if (entry.Status == "Ошибка") row.ForeColor = Color.FromArgb(255, 145, 145);
            queueView.Items.Add(row);
        }

        private void RemoveClick(object sender, EventArgs e)
        {
            if (queueView.SelectedItems.Count == 0) return;
            List<QueueEntry> remove = new List<QueueEntry>();
            foreach (ListViewItem row in queueView.SelectedItems)
                remove.Add((QueueEntry)row.Tag);
            foreach (QueueEntry entry in remove) items.Remove(entry);
            RefreshQueue();
            SaveState();
        }

        private void ClearClick(object sender, EventArgs e)
        {
            if (items.Count == 0) return;
            DialogResult answer = MessageBox.Show(this, "Удалить все файлы из списка?", Text,
                MessageBoxButtons.YesNo, MessageBoxIcon.Question);
            if (answer != DialogResult.Yes) return;
            items.Clear();
            RefreshQueue();
            SaveState();
        }

        private void BrowseOutputClick(object sender, EventArgs e)
        {
            using (FolderBrowserDialog dialog = new FolderBrowserDialog())
            {
                dialog.Description = "Выберите папку для готовых MP3";
                if (Directory.Exists(outputFolderBox.Text)) dialog.SelectedPath = outputFolderBox.Text;
                if (dialog.ShowDialog(this) == DialogResult.OK)
                    outputFolderBox.Text = dialog.SelectedPath;
            }
        }

        private void OutputModeChanged(object sender, EventArgs e)
        {
            if (updatingControls) return;
            bool custom = customFolderRadio.Checked;
            outputFolderBox.Enabled = custom;
            browseOutputButton.Enabled = custom;
            SaveState();
        }

        private void OutputFolderChanged(object sender, EventArgs e)
        {
            if (!updatingControls) SaveState();
        }

        private void BitrateChanged(object sender, EventArgs e)
        {
            if (!updatingControls) SaveState();
        }

        private int SelectedBitrate()
        {
            if (bitrateBox.SelectedIndex == 1) return 256;
            if (bitrateBox.SelectedIndex == 2) return 192;
            if (bitrateBox.SelectedIndex == 3) return 128;
            return 320;
        }

        private void ConvertClick(object sender, EventArgs e)
        {
            List<ConvertTask> tasks = new List<ConvertTask>();
            for (int i = 0; i < items.Count; i++)
            {
                if (items[i].Status == "Готово") continue;
                ConvertTask task = new ConvertTask();
                task.Index = i;
                task.InputPath = items[i].InputPath;
                task.SaveNextToSource = sameFolderRadio.Checked;
                task.OutputDirectory = outputFolderBox.Text;
                task.Bitrate = SelectedBitrate();
                tasks.Add(task);
            }

            if (tasks.Count == 0)
            {
                MessageBox.Show(this, "В очереди нет файлов для конвертации.", Text,
                    MessageBoxButtons.OK, MessageBoxIcon.Information);
                return;
            }
            if (!sameFolderRadio.Checked && String.IsNullOrWhiteSpace(outputFolderBox.Text))
            {
                MessageBox.Show(this, "Выберите папку для сохранения MP3.", Text,
                    MessageBoxButtons.OK, MessageBoxIcon.Warning);
                return;
            }

            completedThisRun = 0;
            failedThisRun = 0;
            SetBusy(true);
            statusLabel.Text = "Подготовка очереди…";
            progressBar.Style = ProgressBarStyle.Marquee;
            progressBar.MarqueeAnimationSpeed = 25;
            SaveState();
            worker.RunWorkerAsync(tasks);
        }

        private void SetBusy(bool busy)
        {
            addFilesButton.Enabled = !busy;
            addFolderButton.Enabled = !busy;
            removeButton.Enabled = !busy;
            clearButton.Enabled = !busy;
            sameFolderRadio.Enabled = !busy;
            customFolderRadio.Enabled = !busy;
            outputFolderBox.Enabled = !busy && customFolderRadio.Checked;
            browseOutputButton.Enabled = !busy && customFolderRadio.Checked;
            bitrateBox.Enabled = !busy;
            convertButton.Enabled = !busy;
            queueView.Enabled = !busy;
            convertButton.Text = busy ? "Конвертация…" : "Конвертировать";
        }

        private void WorkerDoWork(object sender, DoWorkEventArgs e)
        {
            BackgroundWorker background = (BackgroundWorker)sender;
            List<ConvertTask> tasks = (List<ConvertTask>)e.Argument;
            string ffmpeg = Path.Combine(Application.StartupPath, "ffmpeg.exe");

            for (int i = 0; i < tasks.Count; i++)
            {
                ConvertTask task = tasks[i];
                ConvertResult result = new ConvertResult();
                result.Index = task.Index;
                result.Status = "Ошибка";
                result.OutputPath = "";
                result.ErrorText = "";

                try
                {
                    if (!File.Exists(task.InputPath))
                        throw new FileNotFoundException("Исходный файл не найден.");
                    if (!File.Exists(ffmpeg))
                        throw new FileNotFoundException("Не найден встроенный конвертер FFmpeg.");

                    string directory = task.SaveNextToSource
                        ? Path.GetDirectoryName(task.InputPath) : task.OutputDirectory;
                    if (String.IsNullOrWhiteSpace(directory))
                        throw new DirectoryNotFoundException("Не выбрана папка сохранения.");
                    if (!Directory.Exists(directory)) Directory.CreateDirectory(directory);

                    string name = Path.GetFileNameWithoutExtension(task.InputPath);
                    string output = Path.Combine(directory, name + ".mp3");
                    int suffix = 1;
                    while (File.Exists(output))
                    {
                        output = Path.Combine(directory, name + " (" + suffix + ").mp3");
                        suffix++;
                    }

                    background.ReportProgress(0, new ConvertResult {
                        Index = task.Index, Status = "Конвертация", OutputPath = "", ErrorText = "" });

                    ProcessStartInfo start = new ProcessStartInfo();
                    start.FileName = ffmpeg;
                    start.WorkingDirectory = Path.GetDirectoryName(task.InputPath);
                    start.Arguments = "-hide_banner -loglevel error -nostdin -n -i " +
                        Quote(task.InputPath) + " -map 0:a:0 -vn -c:a libmp3lame -b:a " +
                        task.Bitrate + "k -map_metadata 0 -id3v2_version 3 " + Quote(output);
                    start.UseShellExecute = false;
                    start.CreateNoWindow = true;
                    start.RedirectStandardError = true;

                    using (Process process = new Process())
                    {
                        process.StartInfo = start;
                        process.Start();
                        string error = process.StandardError.ReadToEnd();
                        process.WaitForExit();
                        if (process.ExitCode != 0 || !File.Exists(output) || new FileInfo(output).Length == 0)
                        {
                            if (File.Exists(output)) File.Delete(output);
                            throw new InvalidOperationException(String.IsNullOrWhiteSpace(error)
                                ? "FFmpeg не смог обработать этот файл." : error.Trim());
                        }
                    }

                    result.Status = "Готово";
                    result.OutputPath = output;
                }
                catch (Exception ex)
                {
                    result.Status = "Ошибка";
                    result.ErrorText = ex.Message;
                }

                background.ReportProgress(0, result);
            }
        }

        private void WorkerProgressChanged(object sender, ProgressChangedEventArgs e)
        {
            ConvertResult result = e.UserState as ConvertResult;
            if (result == null || result.Index < 0 || result.Index >= items.Count) return;
            QueueEntry entry = items[result.Index];
            entry.Status = result.Status;
            entry.OutputPath = result.OutputPath;
            entry.ErrorText = result.ErrorText;

            ListViewItem row = queueView.Items[result.Index];
            row.SubItems[3].Text = result.Status;
            row.SubItems[4].Text = String.IsNullOrEmpty(result.OutputPath)
                ? (result.Status == "Ошибка" ? "Не создан" : "—")
                : Path.GetFileName(result.OutputPath);
            row.ForeColor = result.Status == "Готово"
                ? Color.FromArgb(120, 213, 164)
                : (result.Status == "Ошибка" ? Color.FromArgb(255, 145, 145) : TextColor);

            if (result.Status == "Готово") completedThisRun++;
            if (result.Status == "Ошибка") failedThisRun++;
            statusLabel.Text = "Обработано: " + (completedThisRun + failedThisRun) +
                " из " + items.Count;
            UpdateSummary();
            SaveState();
        }

        private void WorkerCompleted(object sender, RunWorkerCompletedEventArgs e)
        {
            progressBar.Style = ProgressBarStyle.Continuous;
            progressBar.MarqueeAnimationSpeed = 0;
            progressBar.Value = 0;
            SetBusy(false);
            statusLabel.Text = "Готово. Успешно: " + completedThisRun + ", с ошибкой: " + failedThisRun;
            SaveState();

            if (failedThisRun > 0)
            {
                MessageBox.Show(this,
                    "Конвертация завершена.\r\nУспешно: " + completedThisRun +
                    "\r\nС ошибкой: " + failedThisRun +
                    "\r\nПодробности можно посмотреть двойным нажатием на файл.",
                    Text, MessageBoxButtons.OK, MessageBoxIcon.Information);
            }
            else
            {
                MessageBox.Show(this, "Готово! Конвертировано файлов: " + completedThisRun,
                    Text, MessageBoxButtons.OK, MessageBoxIcon.Information);
            }
        }

        private void QueueDoubleClick(object sender, EventArgs e)
        {
            if (queueView.SelectedItems.Count == 0) return;
            QueueEntry entry = (QueueEntry)queueView.SelectedItems[0].Tag;
            if (entry.Status == "Ошибка" && !String.IsNullOrEmpty(entry.ErrorText))
                MessageBox.Show(this, entry.ErrorText, "Ошибка конвертации",
                    MessageBoxButtons.OK, MessageBoxIcon.Warning);
            else if (entry.Status == "Готово" && File.Exists(entry.OutputPath))
                Process.Start("explorer.exe", "/select,\"" + entry.OutputPath + "\"");
        }

        private void MainDragEnter(object sender, DragEventArgs e)
        {
            if (e.Data.GetDataPresent(DataFormats.FileDrop))
                e.Effect = DragDropEffects.Copy;
        }

        private void MainDragDrop(object sender, DragEventArgs e)
        {
            string[] paths = (string[])e.Data.GetData(DataFormats.FileDrop);
            List<string> files = new List<string>();
            foreach (string path in paths)
            {
                if (File.Exists(path)) files.Add(path);
                else if (Directory.Exists(path))
                {
                    try { files.AddRange(Directory.GetFiles(path, "*.m4a", SearchOption.AllDirectories)); }
                    catch { }
                }
            }
            AddPaths(files);
        }

        private void RefreshQueue()
        {
            queueView.BeginUpdate();
            queueView.Items.Clear();
            foreach (QueueEntry entry in items) AddQueueRow(entry);
            queueView.EndUpdate();
            UpdateSummary();
        }

        private void UpdateSummary()
        {
            long bytes = 0;
            int done = 0;
            int errors = 0;
            foreach (QueueEntry entry in items)
            {
                try { if (File.Exists(entry.InputPath)) bytes += new FileInfo(entry.InputPath).Length; } catch { }
                if (entry.Status == "Готово") done++;
                if (entry.Status == "Ошибка") errors++;
            }
            summaryLabel.Text = "Файлов: " + items.Count + "   •   " + FormatBytes(bytes) +
                "   •   Готово: " + done + "   •   Ошибки: " + errors;
        }

        private void LoadState()
        {
            if (!File.Exists(statePath)) return;
            try
            {
                XmlSerializer serializer = new XmlSerializer(typeof(AppState));
                using (FileStream stream = File.OpenRead(statePath))
                {
                    AppState state = (AppState)serializer.Deserialize(stream);
                    if (state.Items != null)
                    {
                        items.Clear();
                        foreach (QueueEntry entry in state.Items)
                        {
                            if (entry == null || String.IsNullOrEmpty(entry.InputPath)) continue;
                            if (entry.Status == "Конвертация") entry.Status = "В очереди";
                            if (!File.Exists(entry.InputPath) && entry.Status != "Готово")
                                entry.Status = "Файл не найден";
                            items.Add(entry);
                        }
                    }
                    updatingControls = true;
                    sameFolderRadio.Checked = state.SaveNextToSource;
                    customFolderRadio.Checked = !state.SaveNextToSource;
                    outputFolderBox.Text = state.OutputDirectory ?? "";
                    bitrateBox.SelectedIndex = state.Bitrate == 256 ? 1 :
                        (state.Bitrate == 192 ? 2 : (state.Bitrate == 128 ? 3 : 0));
                    outputFolderBox.Enabled = customFolderRadio.Checked;
                    browseOutputButton.Enabled = customFolderRadio.Checked;
                    updatingControls = false;
                }
            }
            catch
            {
                updatingControls = false;
                items.Clear();
            }
        }

        private void SaveState()
        {
            try
            {
                AppState state = new AppState();
                state.Items = new List<QueueEntry>(items);
                state.SaveNextToSource = sameFolderRadio.Checked;
                state.OutputDirectory = outputFolderBox.Text;
                state.Bitrate = SelectedBitrate();
                string temp = statePath + ".tmp";
                XmlSerializer serializer = new XmlSerializer(typeof(AppState));
                using (FileStream stream = File.Create(temp))
                    serializer.Serialize(stream, state);
                if (File.Exists(statePath)) File.Delete(statePath);
                File.Move(temp, statePath);
            }
            catch { }
        }

        private void MainFormClosing(object sender, FormClosingEventArgs e)
        {
            if (worker.IsBusy)
            {
                e.Cancel = true;
                MessageBox.Show(this, "Дождитесь завершения текущей конвертации.", Text,
                    MessageBoxButtons.OK, MessageBoxIcon.Information);
                return;
            }
            SaveState();
        }

        private static string Quote(string value)
        {
            return "\"" + value.Replace("\"", "\\\"") + "\"";
        }

        private static string FormatBytes(long value)
        {
            if (value >= 1024L * 1024L * 1024L)
                return (value / 1024.0 / 1024.0 / 1024.0).ToString("0.0") + " ГБ";
            if (value >= 1024L * 1024L)
                return (value / 1024.0 / 1024.0).ToString("0.0") + " МБ";
            if (value >= 1024L)
                return (value / 1024.0).ToString("0") + " КБ";
            return value + " Б";
        }
    }
}