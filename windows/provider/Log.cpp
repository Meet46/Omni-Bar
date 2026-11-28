// Omni-Bar Unlock: the event log (see Log.h).

#include "Log.h"

#include <strsafe.h>

namespace
{
    const LONGLONG kMaxLogBytes = 256 * 1024;  // then it starts over (the old one is kept as .old)

    bool LogPaths(wchar_t (&dir)[MAX_PATH], wchar_t (&file)[MAX_PATH], wchar_t (&old)[MAX_PATH])
    {
        dir[0] = file[0] = old[0] = L'\0';
        DWORD n = ExpandEnvironmentStringsW(L"%ProgramData%\\OmniBar", dir, MAX_PATH);
        dir[MAX_PATH - 1] = L'\0';
        if (n == 0 || n > MAX_PATH)
        {
            return false;
        }
        bool ok = SUCCEEDED(StringCchPrintfW(file, MAX_PATH, L"%s\\OmniUnlock.log", dir)) &&
                  SUCCEEDED(StringCchPrintfW(old, MAX_PATH, L"%s\\OmniUnlock.old.log", dir));
        file[MAX_PATH - 1] = L'\0';
        old[MAX_PATH - 1] = L'\0';
        return ok;
    }
}

void OmniLog(_In_z_ _Printf_format_string_ PCWSTR format, ...)
{
    try
    {
        wchar_t dir[MAX_PATH] = {};
        wchar_t file[MAX_PATH] = {};
        wchar_t old[MAX_PATH] = {};
        if (!LogPaths(dir, file, old))
        {
            return;
        }
        CreateDirectoryW(dir, nullptr);

        WIN32_FILE_ATTRIBUTE_DATA info;
        if (GetFileAttributesExW(file, GetFileExInfoStandard, &info))
        {
            LARGE_INTEGER size;
            size.HighPart = static_cast<LONG>(info.nFileSizeHigh);
            size.LowPart = info.nFileSizeLow;
            if (size.QuadPart > kMaxLogBytes)
            {
                MoveFileExW(file, old, MOVEFILE_REPLACE_EXISTING);
            }
        }

        wchar_t message[512];
        va_list args;
        va_start(args, format);
        HRESULT hr = StringCchVPrintfW(message, ARRAYSIZE(message), format, args);
        va_end(args);
        if (FAILED(hr) && hr != STRSAFE_E_INSUFFICIENT_BUFFER)
        {
            return;
        }

        SYSTEMTIME now;
        GetLocalTime(&now);
        wchar_t line[600];
        if (FAILED(StringCchPrintfW(line, ARRAYSIZE(line), L"%04u-%02u-%02u %02u:%02u:%02u.%03u pid %lu  %s\r\n",
                                    now.wYear, now.wMonth, now.wDay, now.wHour, now.wMinute, now.wSecond,
                                    now.wMilliseconds, GetCurrentProcessId(), message)))
        {
            return;
        }

        char utf8[1800];
        int bytes = WideCharToMultiByte(CP_UTF8, 0, line, -1, utf8, sizeof(utf8), nullptr, nullptr);
        if (bytes <= 1)
        {
            return;
        }

        HANDLE handle = CreateFileW(file, FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                                    nullptr, OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
        if (handle == INVALID_HANDLE_VALUE)
        {
            return;
        }
        DWORD written = 0;
        WriteFile(handle, utf8, static_cast<DWORD>(bytes - 1), &written, nullptr);
        CloseHandle(handle);
    }
    catch (...)
    {
        // Logging must never take the login screen down.
    }
}
