// Omni-Bar Unlock: what the credential provider and its setup tool share.
//
// Storage: HKLM\SOFTWARE\OmniBar\Unlock, readable by SYSTEM and Administrators only.
// Secrets are DPAPI blobs (CRYPTPROTECT_LOCAL_MACHINE + a fixed app entropy), so the
// login screen (SYSTEM) can read them and nothing is ever stored in plain text.
#pragma once

#include <windows.h>
#include <string>
#include <vector>

// {D56FA9F1-8595-4958-A84C-52CDE343A6D3}: the provider's CLSID (also in the README's recovery steps and
// tools\install.ps1 / tools\uninstall.ps1).
inline constexpr GUID CLSID_OmniUnlockProvider =
    { 0xd56fa9f1, 0x8595, 0x4958, { 0xa8, 0x4c, 0x52, 0xcd, 0xe3, 0x43, 0xa6, 0xd3 } };

namespace OmniStore
{
    inline constexpr wchar_t KeyPath[] = L"SOFTWARE\\OmniBar\\Unlock";

    // REG_DWORD: anything but 0 = kill switch, the provider shows no tile.
    inline constexpr wchar_t ValueDisabled[] = L"Disabled";
    // REG_SZ: SID of the account the tile belongs to.
    inline constexpr wchar_t ValueUserSid[] = L"UserSid";
    // REG_SZ: that account's name, e.g. MicrosoftAccount\me@outlook.com (for --test).
    inline constexpr wchar_t ValueUserName[] = L"UserName";
    // REG_BINARY: the account password (UTF-16, no terminator), DPAPI-protected.
    inline constexpr wchar_t ValuePassword[] = L"Password";
    // REG_BINARY: 32 random bytes for signing phone requests, DPAPI-protected.
    inline constexpr wchar_t ValueSecret[] = L"Secret";
    // REG_QWORD: the newest request ts (unix ms) ever accepted; written by the login screen,
    // so a copied request can't be used again, even after locking again.
    inline constexpr wchar_t ValueLastUnlockTs[] = L"LastUnlockTs";

    // The pipe the receiver script forwards phone requests to (exists only while the login
    // screen shows; your account and SYSTEM only).
    inline constexpr wchar_t PipeName[] = L"\\\\.\\pipe\\OmniBarUnlock";

    // Bytes that are wiped when they go away (passwords, keys).
    class SecretBytes
    {
    public:
        SecretBytes() = default;
        SecretBytes(const SecretBytes&) = delete;
        SecretBytes& operator=(const SecretBytes&) = delete;
        ~SecretBytes() { Wipe(); }
        void Wipe();
        std::vector<BYTE> bytes;
    };

    // A NUL-terminated UTF-16 string that is wiped when it goes away.
    class SecretString
    {
    public:
        SecretString() = default;
        SecretString(const SecretString&) = delete;
        SecretString& operator=(const SecretString&) = delete;
        ~SecretString() { Wipe(); }
        void Wipe();
        bool Empty() const { return chars.size() <= 1; }
        PWSTR Data() { return chars.empty() ? nullptr : chars.data(); }
        PCWSTR CStr() const { return chars.empty() ? L"" : chars.data(); }
        std::vector<wchar_t> chars;  // always ends with L'\0' when not empty
    };

    // The kill switch is on (Disabled is set to anything but 0).
    bool IsDisabled();

    bool ReadString(PCWSTR name, std::wstring& value);
    bool ReadBlob(PCWSTR name, std::vector<BYTE>& value);

    // DPAPI with CRYPTPROTECT_LOCAL_MACHINE and the app entropy.
    bool Protect(const BYTE* data, DWORD size, std::vector<BYTE>& blob);
    bool Unprotect(const std::vector<BYTE>& blob, SecretBytes& plain);

    // The stored account password; false if it's missing or can't be decrypted.
    bool ReadPassword(SecretString& password);
}
