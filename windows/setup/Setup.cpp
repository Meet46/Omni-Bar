// Omni-Bar Unlock setup (pc unlock). Run in an ADMIN terminal.
//
//   OmniUnlockSetup.exe                       store the account + password (and make the unlock key)
//   OmniUnlockSetup.exe --test                check the stored password with Windows (no sign-in)
//   OmniUnlockSetup.exe --new-key             make a new unlock key for the phone
//   OmniUnlockSetup.exe --remove-credentials  delete everything stored
//
// The password is typed here (hidden), encrypted with DPAPI (local machine + app entropy) and
// stored in HKLM\SOFTWARE\OmniBar\Unlock, which only SYSTEM and Administrators can read.

#include <windows.h>
#include <sddl.h>
#include <wincrypt.h>
#include <bcrypt.h>
#define SECURITY_WIN32
#include <security.h>

#include <cstdio>
#include <cwchar>
#include <string>
#include <vector>

#include "OmniUnlockShared.h"

namespace
{
    // SYSTEM and Administrators only, not inherited from HKLM\SOFTWARE.
    const wchar_t kStoreSddl[] = L"D:P(A;OICI;KA;;;SY)(A;OICI;KA;;;BA)";
    const wchar_t kMicrosoftAccount[] = L"MicrosoftAccount";
    const DWORD kSecretBytes = 32;

    void Print(PCWSTR text)
    {
        HANDLE out = GetStdHandle(STD_OUTPUT_HANDLE);
        DWORD written = 0;
        if (GetFileType(out) == FILE_TYPE_CHAR)
        {
            WriteConsoleW(out, text, static_cast<DWORD>(wcslen(text)), &written, nullptr);
        }
        else
        {
            int bytes = WideCharToMultiByte(CP_UTF8, 0, text, -1, nullptr, 0, nullptr, nullptr);
            if (bytes > 1)
            {
                std::vector<char> utf8(static_cast<size_t>(bytes));
                WideCharToMultiByte(CP_UTF8, 0, text, -1, utf8.data(), bytes, nullptr, nullptr);
                WriteFile(out, utf8.data(), static_cast<DWORD>(bytes - 1), &written, nullptr);
            }
        }
    }

    void Print(const std::wstring& text)
    {
        Print(text.c_str());
    }

    std::wstring ErrorText(DWORD error)
    {
        wchar_t* message = nullptr;
        FormatMessageW(FORMAT_MESSAGE_ALLOCATE_BUFFER | FORMAT_MESSAGE_FROM_SYSTEM | FORMAT_MESSAGE_IGNORE_INSERTS,
                       nullptr, error, 0, reinterpret_cast<wchar_t*>(&message), 0, nullptr);
        std::wstring text = L"error " + std::to_wstring(error);
        if (message)
        {
            std::wstring m(message);
            while (!m.empty() && (m.back() == L'\r' || m.back() == L'\n' || m.back() == L' '))
            {
                m.pop_back();
            }
            text += L": " + m;
            LocalFree(message);
        }
        return text;
    }

    bool IsElevated()
    {
        HANDLE token = nullptr;
        if (!OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &token))
        {
            return false;
        }
        TOKEN_ELEVATION elevation = {};
        DWORD size = 0;
        bool elevated = GetTokenInformation(token, TokenElevation, &elevation, sizeof(elevation), &size) && elevation.TokenIsElevated;
        CloseHandle(token);
        return elevated;
    }

    // The SID of the account running this (in an admin terminal: still your own account).
    std::wstring CurrentUserSid()
    {
        HANDLE token = nullptr;
        if (!OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &token))
        {
            return L"";
        }
        std::wstring result;
        DWORD size = 0;
        GetTokenInformation(token, TokenUser, nullptr, 0, &size);
        if (size > 0)
        {
            std::vector<BYTE> buffer(size);
            if (GetTokenInformation(token, TokenUser, buffer.data(), size, &size))
            {
                PWSTR sid = nullptr;
                if (ConvertSidToStringSidW(reinterpret_cast<TOKEN_USER*>(buffer.data())->User.Sid, &sid))
                {
                    result = sid;
                    LocalFree(sid);
                }
            }
        }
        CloseHandle(token);
        return result;
    }

    std::wstring SamName()
    {
        wchar_t name[512];
        ULONG size = ARRAYSIZE(name);
        return GetUserNameExW(NameSamCompatible, name, &size) ? std::wstring(name) : std::wstring();
    }

    // The Microsoft account email Windows caches for this account, or "" for a local account.
    // Checked in the two places Windows keeps it (which one depends on the Windows build).
    std::wstring MicrosoftAccountEmail(const std::wstring& sid)
    {
        std::wstring key = L"SOFTWARE\\Microsoft\\IdentityStore\\Cache\\" + sid + L"\\IdentityCache\\" + sid;
        DWORD size = 0;
        if (RegGetValueW(HKEY_LOCAL_MACHINE, key.c_str(), L"UserName", RRF_RT_REG_SZ, nullptr, nullptr, &size) == ERROR_SUCCESS && size > 2)
        {
            std::vector<wchar_t> email(size / sizeof(wchar_t) + 1, L'\0');
            DWORD bufferSize = static_cast<DWORD>(email.size() * sizeof(wchar_t));
            if (RegGetValueW(HKEY_LOCAL_MACHINE, key.c_str(), L"UserName", RRF_RT_REG_SZ, nullptr, email.data(), &bufferSize) == ERROR_SUCCESS &&
                wcschr(email.data(), L'@') != nullptr)
            {
                return email.data();
            }
        }
        // HKCU\Software\Microsoft\IdentityCRL\UserExtendedProperties\<email> (this account's hive:
        // an admin terminal still runs as you).
        HKEY properties = nullptr;
        std::wstring result;
        if (RegOpenKeyExW(HKEY_CURRENT_USER, L"Software\\Microsoft\\IdentityCRL\\UserExtendedProperties", 0, KEY_READ, &properties) == ERROR_SUCCESS)
        {
            wchar_t name[256];
            for (DWORD i = 0; result.empty(); i++)
            {
                DWORD length = ARRAYSIZE(name);
                if (RegEnumKeyExW(properties, i, name, &length, nullptr, nullptr, nullptr, nullptr) != ERROR_SUCCESS)
                {
                    break;
                }
                if (wcschr(name, L'@') != nullptr)
                {
                    result = name;
                }
            }
            RegCloseKey(properties);
        }
        return result;
    }

    // Microsoft account: "MicrosoftAccount\<email>". Local account: "PC\name".
    std::wstring DefaultAccountName(const std::wstring& sid)
    {
        std::wstring email = MicrosoftAccountEmail(sid);
        return email.empty() ? SamName() : std::wstring(kMicrosoftAccount) + L"\\" + email;
    }

    // SID of a typed account name (when it isn't the default).
    std::wstring SidOfAccount(const std::wstring& name)
    {
        DWORD sidSize = 0;
        DWORD domainSize = 0;
        SID_NAME_USE use;
        LookupAccountNameW(nullptr, name.c_str(), nullptr, &sidSize, nullptr, &domainSize, &use);
        if (sidSize == 0)
        {
            return L"";
        }
        std::vector<BYTE> sid(sidSize);
        std::vector<wchar_t> domain(domainSize + 1);
        if (!LookupAccountNameW(nullptr, name.c_str(), sid.data(), &sidSize, domain.data(), &domainSize, &use))
        {
            return L"";
        }
        PWSTR text = nullptr;
        std::wstring result;
        if (ConvertSidToStringSidW(sid.data(), &text))
        {
            result = text;
            LocalFree(text);
        }
        return result;
    }

    std::wstring ReadLine(PCWSTR prompt)
    {
        Print(prompt);
        HANDLE in = GetStdHandle(STD_INPUT_HANDLE);
        wchar_t buffer[512];
        DWORD read = 0;
        if (!ReadConsoleW(in, buffer, ARRAYSIZE(buffer) - 1, &read, nullptr))
        {
            return L"";
        }
        buffer[read] = L'\0';
        std::wstring line(buffer);
        while (!line.empty() && (line.back() == L'\r' || line.back() == L'\n'))
        {
            line.pop_back();
        }
        while (!line.empty() && line.front() == L' ')
        {
            line.erase(line.begin());
        }
        while (!line.empty() && line.back() == L' ')
        {
            line.pop_back();
        }
        return line;
    }

    // Typed with echo off; the buffer is wiped.
    bool ReadHidden(PCWSTR prompt, OmniStore::SecretString& out)
    {
        out.Wipe();
        Print(prompt);
        HANDLE in = GetStdHandle(STD_INPUT_HANDLE);
        DWORD mode = 0;
        if (!GetConsoleMode(in, &mode))
        {
            Print(L"\nThis needs a real terminal window (the password is typed hidden).\n");
            return false;
        }
        SetConsoleMode(in, (mode & ~ENABLE_ECHO_INPUT) | ENABLE_LINE_INPUT | ENABLE_PROCESSED_INPUT);
        wchar_t buffer[512];
        DWORD read = 0;
        BOOL ok = ReadConsoleW(in, buffer, ARRAYSIZE(buffer) - 1, &read, nullptr);
        SetConsoleMode(in, mode);
        Print(L"\n");
        if (!ok)
        {
            SecureZeroMemory(buffer, sizeof(buffer));
            return false;
        }
        while (read > 0 && (buffer[read - 1] == L'\r' || buffer[read - 1] == L'\n'))
        {
            read--;
        }
        out.chars.assign(buffer, buffer + read);
        out.chars.push_back(L'\0');
        SecureZeroMemory(buffer, sizeof(buffer));
        return !out.Empty();
    }

    HKEY CreateStoreKey()
    {
        PSECURITY_DESCRIPTOR sd = nullptr;
        if (!ConvertStringSecurityDescriptorToSecurityDescriptorW(kStoreSddl, SDDL_REVISION_1, &sd, nullptr))
        {
            return nullptr;
        }
        SECURITY_ATTRIBUTES sa = { sizeof(sa), sd, FALSE };
        HKEY key = nullptr;
        DWORD disposition = 0;
        LSTATUS status = RegCreateKeyExW(HKEY_LOCAL_MACHINE, OmniStore::KeyPath, 0, nullptr, 0,
                                         KEY_ALL_ACCESS | KEY_WOW64_64KEY, &sa, &key, &disposition);
        if (status == ERROR_SUCCESS && disposition == REG_OPENED_EXISTING_KEY)
        {
            // An older key (e.g. made by the kill-switch command): lock it down too.
            status = RegSetKeySecurity(key, DACL_SECURITY_INFORMATION | PROTECTED_DACL_SECURITY_INFORMATION, sd);
            if (status != ERROR_SUCCESS)
            {
                RegCloseKey(key);
                key = nullptr;
            }
        }
        LocalFree(sd);
        return status == ERROR_SUCCESS ? key : nullptr;
    }

    bool SetString(HKEY key, PCWSTR name, const std::wstring& value)
    {
        return RegSetValueExW(key, name, 0, REG_SZ, reinterpret_cast<const BYTE*>(value.c_str()),
                              static_cast<DWORD>((value.size() + 1) * sizeof(wchar_t))) == ERROR_SUCCESS;
    }

    bool SetBlob(HKEY key, PCWSTR name, const std::vector<BYTE>& blob)
    {
        return RegSetValueExW(key, name, 0, REG_BINARY, blob.data(), static_cast<DWORD>(blob.size())) == ERROR_SUCCESS;
    }

    // Makes, stores and prints (once) a new 32-byte unlock key.
    bool MakeUnlockKey(HKEY key)
    {
        OmniStore::SecretBytes secret;
        secret.bytes.assign(kSecretBytes, 0);
        if (!BCRYPT_SUCCESS(BCryptGenRandom(nullptr, secret.bytes.data(), kSecretBytes, BCRYPT_USE_SYSTEM_PREFERRED_RNG)))
        {
            Print(L"Couldn't make a random unlock key.\n");
            return false;
        }
        std::vector<BYTE> blob;
        if (!OmniStore::Protect(secret.bytes.data(), kSecretBytes, blob) || !SetBlob(key, OmniStore::ValueSecret, blob))
        {
            Print(L"Couldn't store the unlock key.\n");
            return false;
        }
        DWORD chars = 0;
        CryptBinaryToStringW(secret.bytes.data(), kSecretBytes, CRYPT_STRING_BASE64 | CRYPT_STRING_NOCRLF, nullptr, &chars);
        std::vector<wchar_t> base64(chars + 1, L'\0');
        if (!CryptBinaryToStringW(secret.bytes.data(), kSecretBytes, CRYPT_STRING_BASE64 | CRYPT_STRING_NOCRLF, base64.data(), &chars))
        {
            Print(L"Couldn't show the unlock key.\n");
            return false;
        }
        Print(L"\nUNLOCK KEY for the phone. It is shown ONLY NOW: save it somewhere safe\n"
              L"(a password manager). Anyone with it could unlock this PC from the network.\n\n    ");
        Print(base64.data());
        Print(L"\n\n");
        SecureZeroMemory(base64.data(), base64.size() * sizeof(wchar_t));
        return true;
    }

    // LogonUserW only checks the password; nothing signs in. 0 = OK, 1 = wrong password.
    int TestStoredPassword()
    {
        std::wstring account;
        OmniStore::SecretString password;
        if (!OmniStore::ReadString(OmniStore::ValueUserName, account) || !OmniStore::ReadPassword(password))
        {
            Print(L"Nothing is stored (or it can't be decrypted). Run OmniUnlockSetup.exe first.\n");
            return 2;
        }
        Print(L"Checking the stored password for " + account + L" with Windows (no sign-in)...\n");
        // A Microsoft account's password is accepted under "MicrosoftAccount\<email>" (and on
        // some builds under the local name too): if the stored form is refused, the other form
        // is tried once. At most two attempts, so a wrong password never risks a lockout.
        std::vector<std::wstring> names = { account };
        std::wstring email = MicrosoftAccountEmail(CurrentUserSid());
        std::wstring local = SamName();
        if (_wcsnicmp(account.c_str(), kMicrosoftAccount, wcslen(kMicrosoftAccount)) == 0)
        {
            if (!local.empty())
            {
                names.push_back(local);
            }
        }
        else if (!email.empty())
        {
            names.push_back(std::wstring(kMicrosoftAccount) + L"\\" + email);
        }

        HANDLE token = nullptr;
        BOOL ok = FALSE;
        DWORD error = ERROR_LOGON_FAILURE;
        for (const std::wstring& name : names)
        {
            size_t slash = name.find(L'\\');
            std::wstring domain = slash == std::wstring::npos ? L"." : name.substr(0, slash);
            std::wstring user = slash == std::wstring::npos ? name : name.substr(slash + 1);
            ok = LogonUserW(user.c_str(), domain.c_str(), password.CStr(), LOGON32_LOGON_INTERACTIVE, LOGON32_PROVIDER_DEFAULT, &token);
            error = ok ? ERROR_SUCCESS : GetLastError();
            if (ok || error != ERROR_LOGON_FAILURE)
            {
                break;
            }
        }
        if (ok)
        {
            CloseHandle(token);
            Print(L"OK\n");
            return 0;
        }
        if (error == ERROR_LOGON_FAILURE)
        {
            Print(L"Wrong password\n");
            return 1;
        }
        Print(L"Couldn't check it: " + ErrorText(error) + L"\n");
        return 3;
    }

    int Setup()
    {
        Print(L"Omni-Bar Unlock setup\n\n");
        std::wstring sid = CurrentUserSid();
        if (sid.empty())
        {
            Print(L"Couldn't read your account.\n");
            return 3;
        }
        std::wstring account = DefaultAccountName(sid);
        std::wstring typed = ReadLine((L"Windows account [" + account + L"]: ").c_str());
        if (!typed.empty() && _wcsicmp(typed.c_str(), account.c_str()) != 0)
        {
            std::wstring typedSid = SidOfAccount(typed);
            bool microsoftAccount = _wcsnicmp(typed.c_str(), kMicrosoftAccount, wcslen(kMicrosoftAccount)) == 0;
            if (typedSid.empty() && !microsoftAccount)
            {
                Print(L"Couldn't find the account \"" + typed + L"\".\n");
                return 3;
            }
            account = typed;
            if (!typedSid.empty())
            {
                sid = typedSid;
            }
            // A Microsoft account name Windows can't look up here: it's taken to be yours.
        }

        OmniStore::SecretString password;
        OmniStore::SecretString again;
        if (!ReadHidden(L"Account password (not your PIN, hidden): ", password) || !ReadHidden(L"Type it again: ", again))
        {
            Print(L"No password typed; nothing was changed.\n");
            return 3;
        }
        if (password.chars != again.chars)
        {
            Print(L"The two passwords don't match; nothing was changed.\n");
            return 3;
        }
        again.Wipe();

        std::vector<BYTE> blob;
        DWORD bytes = static_cast<DWORD>((password.chars.size() - 1) * sizeof(wchar_t));
        if (!OmniStore::Protect(reinterpret_cast<const BYTE*>(password.CStr()), bytes, blob))
        {
            Print(L"Couldn't encrypt the password: " + ErrorText(GetLastError()) + L"\n");
            return 3;
        }
        password.Wipe();

        HKEY key = CreateStoreKey();
        if (!key)
        {
            Print(L"Couldn't create HKLM\\SOFTWARE\\OmniBar\\Unlock. Is this an ADMIN terminal?\n");
            return 3;
        }
        bool stored = SetString(key, OmniStore::ValueUserSid, sid) &&
                      SetString(key, OmniStore::ValueUserName, account) &&
                      SetBlob(key, OmniStore::ValuePassword, blob);
        if (!stored)
        {
            RegCloseKey(key);
            Print(L"Couldn't store the password.\n");
            return 3;
        }
        Print(L"Stored for " + account + L" (encrypted; only Windows sign-in and administrators can read it).\n\n");

        std::vector<BYTE> existing;
        if (OmniStore::ReadBlob(OmniStore::ValueSecret, existing))
        {
            Print(L"An unlock key already exists (not shown again; --new-key makes a new one).\n\n");
        }
        else if (!MakeUnlockKey(key))
        {
            RegCloseKey(key);
            return 3;
        }
        RegCloseKey(key);

        int test = TestStoredPassword();
        if (test == 1)
        {
            Print(L"\nWindows says the password is wrong. Run OmniUnlockSetup.exe again and retype it.\n");
        }
        return test;
    }

    int NewKey()
    {
        std::vector<BYTE> password;
        if (!OmniStore::ReadBlob(OmniStore::ValuePassword, password))
        {
            Print(L"Nothing is stored yet. Run OmniUnlockSetup.exe first.\n");
            return 2;
        }
        HKEY key = CreateStoreKey();
        if (!key)
        {
            Print(L"Couldn't open HKLM\\SOFTWARE\\OmniBar\\Unlock. Is this an ADMIN terminal?\n");
            return 3;
        }
        bool ok = MakeUnlockKey(key);
        RegCloseKey(key);
        if (ok)
        {
            Print(L"The old unlock key no longer works; enter this one in the phone app.\n");
        }
        return ok ? 0 : 3;
    }

    int RemoveCredentials()
    {
        LSTATUS status = RegDeleteTreeW(HKEY_LOCAL_MACHINE, OmniStore::KeyPath);
        if (status == ERROR_SUCCESS || status == ERROR_FILE_NOT_FOUND)
        {
            RegDeleteKeyExW(HKEY_LOCAL_MACHINE, OmniStore::KeyPath, KEY_WOW64_64KEY, 0);
            // HKLM\SOFTWARE\OmniBar, only if nothing else is in it.
            RegDeleteKeyExW(HKEY_LOCAL_MACHINE, L"SOFTWARE\\OmniBar", KEY_WOW64_64KEY, 0);
            Print(L"Removed everything Omni-Bar Unlock stored. Its tile won't show any more.\n");
            return 0;
        }
        Print(L"Couldn't remove it: " + ErrorText(static_cast<DWORD>(status)) + L"\n");
        return 3;
    }

    void Usage()
    {
        Print(L"Omni-Bar Unlock setup (run in an ADMIN terminal)\n\n"
              L"  OmniUnlockSetup.exe                       store your account password (and make the unlock key)\n"
              L"  OmniUnlockSetup.exe --test                check the stored password with Windows\n"
              L"  OmniUnlockSetup.exe --new-key             make a new unlock key for the phone\n"
              L"  OmniUnlockSetup.exe --remove-credentials  delete everything stored\n");
    }
}

int wmain(int argc, wchar_t* argv[])
{
    try
    {
        std::wstring option = argc > 1 ? argv[1] : L"";
        if (option == L"--help" || option == L"-h" || option == L"/?" || argc > 2)
        {
            Usage();
            return 0;
        }
        if (!IsElevated())
        {
            Print(L"Run this in an ADMIN terminal: Start > type Terminal > right-click > Run as administrator.\n");
            return 4;
        }
        if (option.empty())
        {
            return Setup();
        }
        if (option == L"--test")
        {
            return TestStoredPassword();
        }
        if (option == L"--new-key")
        {
            return NewKey();
        }
        if (option == L"--remove-credentials")
        {
            return RemoveCredentials();
        }
        Usage();
        return 4;
    }
    catch (...)
    {
        Print(L"Something went wrong (out of memory?). Nothing more was changed.\n");
        return 3;
    }
}
