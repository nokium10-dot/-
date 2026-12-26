#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <process.h>
#include <string>
#include <vector>
#include <atomic>
#include <algorithm>
#include <cwctype>
#include <cstdint>
#include <cstdio>

#pragma comment(lib, "user32.lib")

#ifdef WINAMP_LEGACY_ANSI
#define IN_VER 0x100
using in_char = char;
#else
#define IN_UNICODE 0x0F000000
#define IN_VER (IN_UNICODE | 0x100)
using in_char = wchar_t;
#endif
#define WM_WA_MPEG_EOF (WM_USER + 2)

struct Out_Module
{
    int version;
    char *description;
    intptr_t id;
    HWND hMainWindow;
    HINSTANCE hDllInstance;
    void (*Config)(HWND);
    void (*About)(HWND);
    void (*Init)();
    void (*Quit)();
    int (*Open)(int, int, int, int, int);
    void (*Close)();
    int (*Write)(char *, int);
    int (*CanWrite)();
    int (*IsPlaying)();
    int (*Pause)(int);
    void (*SetVolume)(int);
    void (*SetPan)(int);
    void (*Flush)(int);
    int (*GetOutputTime)();
    int (*GetWrittenTime)();
};

struct In_Module
{
    int version;
    in_char *description;
    HWND hMainWindow;
    HINSTANCE hDllInstance;
    in_char *FileExtensions;
    int is_seekable;
    int UsesOutputPlug;
    void (*Config)(HWND);
    void (*About)(HWND);
    void (*Init)();
    void (*Quit)();
    void (*GetFileInfo)(in_char *, in_char *, int *);
    int (*InfoBox)(in_char *, HWND);
    int (*IsOurFile)(in_char *);
    int (*Play)(in_char *);
    void (*Pause)();
    void (*UnPause)();
    int (*IsPaused)();
    void (*Stop)();
    int (*GetLength)();
    int (*GetOutputTime)();
    void (*SetOutputTime)(int);
    void (*SetVolume)(int);
    void (*SetPan)(int);
    void (*SAVSAInit)(int, int);
    void (*SAVSADeInit)();
    void (*SAAddPCMData)(void *, int, int, int);
    int (*SAGetMode)();
    void (*SAAdd)(void *, int, int);
    void (*VSAAddPCMData)(void *, int, int, int);
    int (*VSAGetMode)(int *, int *);
    void (*VSAAdd)(void *, int);
    void (*VSASetInfo)(int, int);
    int (*dsp_isactive)();
    int (*dsp_dosamples)(short *, int, int, int, int);
    void (*EQSet)(int, char[10], int);
    void (*SetInfo)(int, int, int, int);
    Out_Module *outMod;
};

static HMODULE g_module = nullptr;
static In_Module g_mod{};
#ifdef WINAMP_LEGACY_ANSI
static in_char g_description[] = "pirtech M4A Input Decoder 2.0 — FFmpeg based";
static in_char g_extensions[] = "m4a\0MPEG-4 Audio (AAC / ALAC)\0\0";
#else
static in_char g_description[] = L"pirtech M4A Input Decoder 2.0 — FFmpeg based";
static in_char g_extensions[] = L"m4a\0MPEG-4 Audio (AAC / ALAC)\0\0";
#endif
static HANDLE g_thread = nullptr;
static HANDLE g_stopEvent = nullptr;
static std::atomic<LONG> g_paused{0};
static volatile LONG64 g_seekMs = -1;
static volatile LONG g_decodePosMs = 0;
static volatile LONG g_trackLengthMs = -1000;
static std::wstring g_currentFile;
static std::wstring g_ffmpegPath;
static std::wstring g_ffprobePath;
static CRITICAL_SECTION g_stateLock;
static bool g_lockReady = false;

static std::wstring ToWide(const wchar_t *value)
{
    return value ? std::wstring(value) : std::wstring();
}

static std::wstring InputPath(const in_char *value)
{
    if (!value) return {};
#ifdef WINAMP_LEGACY_ANSI
    int needed = MultiByteToWideChar(CP_ACP, 0, value, -1, nullptr, 0);
    if (needed <= 0) return {};
    std::vector<wchar_t> buffer((size_t)needed);
    if (MultiByteToWideChar(CP_ACP, 0, value, -1, buffer.data(), needed) <= 0)
        return {};
    return std::wstring(buffer.data());
#else
    return ToWide(reinterpret_cast<const wchar_t *>(value));
#endif
}

static bool EndsWithM4a(const std::wstring &path)
{
    if (path.size() < 4) return false;
    std::wstring ext = path.substr(path.size() - 4);
    std::transform(ext.begin(), ext.end(), ext.begin(), towlower);
    return ext == L".m4a";
}

static std::wstring ModuleDirectory()
{
    wchar_t path[32768]{};
    DWORD length = GetModuleFileNameW(g_module, path, (DWORD)(sizeof(path) / sizeof(path[0])));
    if (!length || length >= sizeof(path) / sizeof(path[0])) return {};
    std::wstring result(path, length);
    size_t slash = result.find_last_of(L"\\/");
    if (slash != std::wstring::npos) result.resize(slash + 1);
    else result.clear();
    return result;
}

static std::wstring Quote(const std::wstring &value)
{
    std::wstring result = L"\"";
    for (wchar_t ch : value)
    {
        if (ch == L'"') result += L"\\\"";
        else result += ch;
    }
    result += L"\"";
    return result;
}

static bool RunCapture(const std::wstring &exe, const std::wstring &arguments, std::string &output)
{
    SECURITY_ATTRIBUTES sa{ sizeof(sa), nullptr, TRUE };
    HANDLE readPipe = nullptr, writePipe = nullptr;
    if (!CreatePipe(&readPipe, &writePipe, &sa, 0)) return false;
    SetHandleInformation(readPipe, HANDLE_FLAG_INHERIT, 0);

    HANDLE nullHandle = CreateFileW(L"NUL", GENERIC_WRITE, FILE_SHARE_WRITE, &sa,
                                    OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
    STARTUPINFOW si{};
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESTDHANDLES | STARTF_USESHOWWINDOW;
    si.wShowWindow = SW_HIDE;
    si.hStdOutput = writePipe;
    si.hStdError = nullHandle;
    si.hStdInput = GetStdHandle(STD_INPUT_HANDLE);

    std::wstring command = Quote(exe) + L" " + arguments;
    std::vector<wchar_t> mutableCommand(command.begin(), command.end());
    mutableCommand.push_back(L'\0');

    PROCESS_INFORMATION pi{};
    BOOL started = CreateProcessW(exe.c_str(), mutableCommand.data(), nullptr, nullptr, TRUE,
                                  CREATE_NO_WINDOW, nullptr, nullptr, &si, &pi);
    CloseHandle(writePipe);
    if (nullHandle != INVALID_HANDLE_VALUE) CloseHandle(nullHandle);
    if (!started)
    {
        CloseHandle(readPipe);
        return false;
    }

    char buffer[2048];
    DWORD read = 0;
    while (ReadFile(readPipe, buffer, sizeof(buffer), &read, nullptr) && read)
    {
        output.append(buffer, read);
        if (output.size() > 1024 * 1024) break;
    }
    CloseHandle(readPipe);
    WaitForSingleObject(pi.hProcess, 15000);
    DWORD code = 1;
    GetExitCodeProcess(pi.hProcess, &code);
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    return code == 0;
}

static int ProbeLengthMs(const std::wstring &file)
{
    std::string output;
    std::wstring args = L"-v error -show_entries format=duration "
                        L"-of default=noprint_wrappers=1:nokey=1 " + Quote(file);
    if (!RunCapture(g_ffprobePath, args, output)) return -1000;
    try
    {
        double seconds = std::stod(output);
        if (!(seconds >= 0.0) || seconds > 2147483.0) return -1000;
        return (int)(seconds * 1000.0);
    }
    catch (...) { return -1000; }
}

struct DecoderProcess
{
    HANDLE process = nullptr;
    HANDLE readPipe = nullptr;
};

static void CloseDecoder(DecoderProcess &decoder)
{
    if (decoder.process)
    {
        DWORD code = STILL_ACTIVE;
        GetExitCodeProcess(decoder.process, &code);
        if (code == STILL_ACTIVE) TerminateProcess(decoder.process, 1);
        WaitForSingleObject(decoder.process, 1000);
        CloseHandle(decoder.process);
        decoder.process = nullptr;
    }
    if (decoder.readPipe)
    {
        CloseHandle(decoder.readPipe);
        decoder.readPipe = nullptr;
    }
}

static bool StartDecoder(DecoderProcess &decoder, const std::wstring &file, LONG64 seekMs)
{
    CloseDecoder(decoder);

    SECURITY_ATTRIBUTES sa{ sizeof(sa), nullptr, TRUE };
    HANDLE readPipe = nullptr, writePipe = nullptr;
    if (!CreatePipe(&readPipe, &writePipe, &sa, 1024 * 1024)) return false;
    SetHandleInformation(readPipe, HANDLE_FLAG_INHERIT, 0);

    HANDLE nullHandle = CreateFileW(L"NUL", GENERIC_WRITE, FILE_SHARE_WRITE, &sa,
                                    OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);

    std::wstring args = L"-hide_banner -loglevel error -nostdin -threads 0 ";
    if (seekMs > 0)
    {
        wchar_t seek[64]{};
        swprintf_s(seek, L"-ss %.3f ", (double)seekMs / 1000.0);
        args += seek;
    }
    args += L"-i " + Quote(file) +
            L" -map 0:a:0 -vn -sn -dn -f s16le -acodec pcm_s16le -ac 2 -ar 44100 pipe:1";

    std::wstring command = Quote(g_ffmpegPath) + L" " + args;
    std::vector<wchar_t> mutableCommand(command.begin(), command.end());
    mutableCommand.push_back(L'\0');

    STARTUPINFOW si{};
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESTDHANDLES | STARTF_USESHOWWINDOW;
    si.wShowWindow = SW_HIDE;
    si.hStdOutput = writePipe;
    si.hStdError = nullHandle;
    si.hStdInput = GetStdHandle(STD_INPUT_HANDLE);

    PROCESS_INFORMATION pi{};
    BOOL started = CreateProcessW(g_ffmpegPath.c_str(), mutableCommand.data(),
                                   nullptr, nullptr, TRUE, CREATE_NO_WINDOW,
                                   nullptr, nullptr, &si, &pi);

    CloseHandle(writePipe);
    if (nullHandle != INVALID_HANDLE_VALUE) CloseHandle(nullHandle);
    if (!started)
    {
        CloseHandle(readPipe);
        return false;
    }

    CloseHandle(pi.hThread);
    decoder.process = pi.hProcess;
    decoder.readPipe = readPipe;
    return true;
}

static DWORD WINAPI DecodeThread(LPVOID)
{
    constexpr DWORD bytesPerSecond = 44100 * 2 * 2;
    constexpr DWORD chunkSize = 8192;
    char buffer[chunkSize];
    DecoderProcess decoder;
    LONG64 startMs = 0;
    uint64_t decodedBytes = 0;

    if (!StartDecoder(decoder, g_currentFile, 0))
    {
        PostMessageW(g_mod.hMainWindow, WM_WA_MPEG_EOF, 0, 0);
        return 1;
    }

    while (WaitForSingleObject(g_stopEvent, 0) != WAIT_OBJECT_0)
    {
        LONG64 requestedSeek = InterlockedExchange64(&g_seekMs, -1);
        if (requestedSeek >= 0)
        {
            startMs = requestedSeek;
            decodedBytes = 0;
            InterlockedExchange(&g_decodePosMs, (LONG)startMs);
            if (g_mod.outMod && g_mod.outMod->Flush)
                g_mod.outMod->Flush((int)startMs);
            if (!StartDecoder(decoder, g_currentFile, startMs)) break;
        }

        if (g_paused.load() != 0)
        {
            Sleep(12);
            continue;
        }

        DWORD available = 0;
        if (!PeekNamedPipe(decoder.readPipe, nullptr, 0, nullptr, &available, nullptr))
        {
            DWORD exitCode = 0;
            if (decoder.process) GetExitCodeProcess(decoder.process, &exitCode);
            if (exitCode != STILL_ACTIVE) break;
            Sleep(5);
            continue;
        }

        if (available == 0)
        {
            DWORD exitCode = STILL_ACTIVE;
            if (decoder.process) GetExitCodeProcess(decoder.process, &exitCode);
            if (exitCode != STILL_ACTIVE) break;
            Sleep(5);
            continue;
        }

        DWORD toRead = std::min<DWORD>(available, chunkSize);
        DWORD readBytes = 0;
        if (!ReadFile(decoder.readPipe, buffer, toRead, &readBytes, nullptr) || readBytes == 0)
            continue;

        int written = 1;
        while (written != 0 && WaitForSingleObject(g_stopEvent, 0) != WAIT_OBJECT_0)
        {
            if (g_paused.load() != 0)
            {
                if (g_mod.outMod && g_mod.outMod->Pause) g_mod.outMod->Pause(1);
                Sleep(12);
                continue;
            }

            if (g_mod.outMod && g_mod.outMod->Pause) g_mod.outMod->Pause(0);
            if (!g_mod.outMod || !g_mod.outMod->CanWrite || g_mod.outMod->CanWrite() >= (int)readBytes)
            {
                written = g_mod.outMod ? g_mod.outMod->Write(buffer, (int)readBytes) : 0;
            }
            if (written != 0) Sleep(4);
        }

        decodedBytes += readBytes;
        LONG position = (LONG)(startMs + (decodedBytes * 1000ULL) / bytesPerSecond);
        InterlockedExchange(&g_decodePosMs, position);

        int timestamp = position;
        if (g_mod.SAAddPCMData) g_mod.SAAddPCMData(buffer, 2, 16, timestamp);
        if (g_mod.VSAAddPCMData) g_mod.VSAAddPCMData(buffer, 2, 16, timestamp);
    }

    CloseDecoder(decoder);

    while (WaitForSingleObject(g_stopEvent, 0) != WAIT_OBJECT_0 &&
           g_mod.outMod && g_mod.outMod->IsPlaying && g_mod.outMod->IsPlaying())
        Sleep(10);

    bool stopped = WaitForSingleObject(g_stopEvent, 0) == WAIT_OBJECT_0;
    if (!stopped)
        PostMessageW(g_mod.hMainWindow, WM_WA_MPEG_EOF, 0, 0);
    return 0;
}

static void Config(HWND parent)
{
    MessageBoxW(parent,
        L"M4A Input by pirtech\n\n"
        L"Поддержка M4A/AAC/ALAC через FFmpeg.\n"
        L"PCM 44.1 kHz stereo · seek · pause · Unicode paths.\n"
        L"Параметры декодирования управляются автоматически.",
        L"M4A Input — настройки", MB_OK | MB_ICONINFORMATION);
}

static void About(HWND parent)
{
    MessageBoxW(parent,
        L"M4A Input Decoder 1.0\n"
        L"Оригинальный Winamp Input-плагин pirtech.\n"
        L"Движок декодирования: FFmpeg.",
        L"О плагине M4A Input", MB_OK | MB_ICONINFORMATION);
}

static void Init()
{
    InitializeCriticalSection(&g_stateLock);
    g_lockReady = true;
    g_stopEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);

    std::wstring base = ModuleDirectory();
    g_ffmpegPath = base + L"in_m4a_ffmpeg.exe";
    g_ffprobePath = base + L"in_m4a_ffprobe.exe";
}

static void Quit()
{
    if (g_thread) g_mod.Stop();
    if (g_stopEvent) { CloseHandle(g_stopEvent); g_stopEvent = nullptr; }
    if (g_lockReady) { DeleteCriticalSection(&g_stateLock); g_lockReady = false; }
}

static void GetFileInfo(in_char *file, in_char *title, int *lengthMs)
{
    std::wstring path = file ? InputPath(file) : g_currentFile;
    if (title)
    {
        std::wstring name = path;
        size_t slash = name.find_last_of(L"\\/");
        if (slash != std::wstring::npos) name = name.substr(slash + 1);
#ifdef WINAMP_LEGACY_ANSI
        WideCharToMultiByte(CP_ACP, 0, name.c_str(), -1, title, MAX_PATH, nullptr, nullptr);
        title[MAX_PATH - 1] = '\0';
#else
        wcsncpy_s(title, 260, name.c_str(), _TRUNCATE);
#endif
    }
    if (lengthMs) *lengthMs = ProbeLengthMs(path);
}

static int InfoBox(in_char *file, HWND parent)
{
    std::wstring path = file ? InputPath(file) : g_currentFile;
    int length = ProbeLengthMs(path);
    wchar_t message[1024]{};
    swprintf_s(message, L"Файл: %s\nДлительность: %s\nФормат: MPEG-4 Audio\n"
                        L"Декодирование: FFmpeg → PCM 16-bit / 44.1 kHz / Stereo",
                path.c_str(), length >= 0 ? (std::to_wstring(length / 1000) + L" сек.").c_str() : L"не определена");
    MessageBoxW(parent, message, L"Информация о M4A", MB_OK | MB_ICONINFORMATION);
    return 0;
}

static int IsOurFile(in_char *filename)
{
    if (!filename) return 0;
    return EndsWithM4a(InputPath(filename)) ? 1 : 0;
}

static int Play(in_char *filename)
{
    if (!filename) return -1;
    std::wstring path = InputPath(filename);
    if (!EndsWithM4a(path) || GetFileAttributesW(path.c_str()) == INVALID_FILE_ATTRIBUTES)
        return -1;
    if (GetFileAttributesW(g_ffmpegPath.c_str()) == INVALID_FILE_ATTRIBUTES ||
        GetFileAttributesW(g_ffprobePath.c_str()) == INVALID_FILE_ATTRIBUTES)
        return 1;

    if (g_thread) g_mod.Stop();
    g_currentFile = path;
    int duration = ProbeLengthMs(path);
    InterlockedExchange(&g_trackLengthMs, duration);
    InterlockedExchange(&g_decodePosMs, 0);
    InterlockedExchange64(&g_seekMs, -1);
    g_paused.store(0);
    ResetEvent(g_stopEvent);

    if (!g_mod.outMod || !g_mod.outMod->Open) return 1;
    g_mod.is_seekable = 1;
    int latency = g_mod.outMod->Open(44100, 2, 16, -1, -1);
    if (latency < 0) return 1;
    if (g_mod.SAVSAInit) g_mod.SAVSAInit(latency, 44100);
    if (g_mod.VSASetInfo) g_mod.VSASetInfo(44100, 2);
    if (g_mod.SetInfo) g_mod.SetInfo(192, 44100, 1, 1);
    if (g_mod.outMod->SetVolume) g_mod.outMod->SetVolume(-666);
    if (g_mod.outMod->SetPan) g_mod.outMod->SetPan(0);

    g_thread = CreateThread(nullptr, 0, DecodeThread, nullptr, 0, nullptr);
    if (!g_thread)
    {
        g_mod.outMod->Close();
        if (g_mod.SAVSADeInit) g_mod.SAVSADeInit();
        return 1;
    }
    return 0;
}

static void Pause() { g_paused.store(1); if (g_mod.outMod && g_mod.outMod->Pause) g_mod.outMod->Pause(1); }
static void UnPause() { g_paused.store(0); if (g_mod.outMod && g_mod.outMod->Pause) g_mod.outMod->Pause(0); }
static int IsPaused() { return g_paused.load() != 0; }

static void Stop()
{
    if (g_stopEvent) SetEvent(g_stopEvent);
    if (g_thread)
    {
        WaitForSingleObject(g_thread, 5000);
        CloseHandle(g_thread);
        g_thread = nullptr;
    }
    if (g_mod.outMod && g_mod.outMod->Close) g_mod.outMod->Close();
    if (g_mod.SAVSADeInit) g_mod.SAVSADeInit();
    g_paused.store(0);
}

static int GetLength() { return InterlockedCompareExchange(&g_trackLengthMs, 0, 0); }

static int GetOutputTime()
{
    LONG base = InterlockedCompareExchange(&g_decodePosMs, 0, 0);
    if (g_mod.outMod && g_mod.outMod->GetOutputTime && g_mod.outMod->GetWrittenTime)
        return base + (g_mod.outMod->GetOutputTime() - g_mod.outMod->GetWrittenTime());
    return base;
}

static void SetOutputTime(int timeMs)
{
    int length = GetLength();
    if (timeMs < 0) timeMs = 0;
    if (length > 0 && timeMs > length) timeMs = length;
    InterlockedExchange64(&g_seekMs, timeMs);
}

static void SetVolume(int volume) { if (g_mod.outMod && g_mod.outMod->SetVolume) g_mod.outMod->SetVolume(volume); }
static void SetPan(int pan) { if (g_mod.outMod && g_mod.outMod->SetPan) g_mod.outMod->SetPan(pan); }

extern "C" __declspec(dllexport) In_Module *winampGetInModule2()
{
#ifdef WINAMP_LEGACY_ANSI
    g_mod.version = 0x100;
#else
    g_mod.version = IN_VER;
#endif
    g_mod.description = g_description;
    g_mod.hMainWindow = nullptr;
    g_mod.hDllInstance = nullptr;
    g_mod.FileExtensions = g_extensions;
    g_mod.is_seekable = 1;
    g_mod.UsesOutputPlug = 1;
    g_mod.Config = Config;
    g_mod.About = About;
    g_mod.Init = Init;
    g_mod.Quit = Quit;
    g_mod.GetFileInfo = GetFileInfo;
    g_mod.InfoBox = InfoBox;
    g_mod.IsOurFile = IsOurFile;
    g_mod.Play = Play;
    g_mod.Pause = Pause;
    g_mod.UnPause = UnPause;
    g_mod.IsPaused = IsPaused;
    g_mod.Stop = Stop;
    g_mod.GetLength = GetLength;
    g_mod.GetOutputTime = GetOutputTime;
    g_mod.SetOutputTime = SetOutputTime;
    g_mod.SetVolume = SetVolume;
    g_mod.SetPan = SetPan;
    g_mod.SAVSAInit = nullptr;
    g_mod.SAVSADeInit = nullptr;
    g_mod.SAAddPCMData = nullptr;
    g_mod.SAGetMode = nullptr;
    g_mod.SAAdd = nullptr;
    g_mod.VSAAddPCMData = nullptr;
    g_mod.VSAGetMode = nullptr;
    g_mod.VSAAdd = nullptr;
    g_mod.VSASetInfo = nullptr;
    g_mod.dsp_isactive = nullptr;
    g_mod.dsp_dosamples = nullptr;
    g_mod.EQSet = nullptr;
    g_mod.SetInfo = nullptr;
    g_mod.outMod = nullptr;
    return &g_mod;
}

BOOL WINAPI DllMain(HINSTANCE instance, DWORD reason, LPVOID)
{
    if (reason == DLL_PROCESS_ATTACH)
    {
        g_module = instance;
        DisableThreadLibraryCalls(instance);
    }
    return TRUE;
}
