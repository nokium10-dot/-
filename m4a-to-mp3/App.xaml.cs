using System;
using System.IO;
using System.Text;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Threading;

namespace M4aToMp3;

public partial class App : System.Windows.Application
{
    public App()
    {
        AppDomain.CurrentDomain.UnhandledException += CurrentDomain_UnhandledException;
        DispatcherUnhandledException += Application_DispatcherUnhandledException;
        TaskScheduler.UnobservedTaskException += TaskScheduler_UnobservedTaskException;
    }

    private void Application_DispatcherUnhandledException(
        object sender, DispatcherUnhandledExceptionEventArgs e)
    {
        LogException("WPF dispatcher", e.Exception);
        MessageBox.Show(
            "Во время запуска или работы конвертера произошла ошибка. Подробности записаны в журнал.\n\n"
            + e.Exception.Message + "\n\nЖурнал: " + GetLogPath(),
            "Ошибка приложения", MessageBoxButton.OK, MessageBoxImage.Error);
        e.Handled = true;
    }

    private static void CurrentDomain_UnhandledException(object sender, UnhandledExceptionEventArgs e)
    {
        LogException("AppDomain", e.ExceptionObject as Exception
            ?? new Exception(Convert.ToString(e.ExceptionObject) ?? "Unknown fatal exception"));
    }

    private static void TaskScheduler_UnobservedTaskException(
        object? sender, UnobservedTaskExceptionEventArgs e)
    {
        LogException("Unobserved task", e.Exception);
        e.SetObserved();
    }

    private static string GetLogPath()
    {
        string basePath = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        if (string.IsNullOrWhiteSpace(basePath))
            basePath = Path.GetTempPath();
        return Path.Combine(basePath, "M4A-to-MP3", "startup.log");
    }

    private static void LogException(string source, Exception exception)
    {
        try
        {
            string path = GetLogPath();
            string? directory = Path.GetDirectoryName(path);
            if (!string.IsNullOrEmpty(directory))
                Directory.CreateDirectory(directory);
            File.AppendAllText(path,
                Environment.NewLine + "==================================================" + Environment.NewLine
                + DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss") + " | " + source + Environment.NewLine
                + exception + Environment.NewLine, Encoding.UTF8);
        }
        catch
        {
            // Logging must never block application startup or shutdown.
        }
    }
}
