// Omni-Bar Unlock: reading the encrypted store (shared by the provider and the setup tool).
// Never throws on its own; std::vector can throw std::bad_alloc, which callers catch.

#include "OmniUnlockShared.h"

#include <wincrypt.h>

namespace
{
    // Fixed app entropy: a blob is only readable with it (and by this machine).
    const BYTE kEntropy[] = { 'O', 'm', 'n', 'i', 'B', 'a', 'r', '.', 'U', 'n', 'l', 'o', 'c', 'k', '.', 'v', '1' };

    DATA_BLOB EntropyBlob()
    {
        DATA_BLOB blob;
        blob.pbData = const_cast<BYTE*>(kEntropy);
        blob.cbData = sizeof(kEntropy);
        return blob;
    }
}

namespace OmniStore
{
    void SecretBytes::Wipe()
    {
        if (!bytes.empty())
        {
            SecureZeroMemory(bytes.data(), bytes.size());
            bytes.clear();
        }
    }

    void SecretString::Wipe()
    {
        if (!chars.empty())
        {
            SecureZeroMemory(chars.data(), chars.size() * sizeof(wchar_t));
            chars.clear();
        }
    }

    bool IsDisabled()
    {
        DWORD value = 0;
        DWORD size = sizeof(value);
        LSTATUS status = RegGetValueW(HKEY_LOCAL_MACHINE, KeyPath, ValueDisabled, RRF_RT_REG_DWORD, nullptr, &value, &size);
        return status == ERROR_SUCCESS && value != 0;
    }

    bool ReadString(PCWSTR name, std::wstring& value)
    {
        value.clear();
        DWORD size = 0;
        if (RegGetValueW(HKEY_LOCAL_MACHINE, KeyPath, name, RRF_RT_REG_SZ, nullptr, nullptr, &size) != ERROR_SUCCESS || size < sizeof(wchar_t))
        {
            return false;
        }
        std::vector<wchar_t> buffer(size / sizeof(wchar_t) + 1, L'\0');
        DWORD bufferSize = static_cast<DWORD>(buffer.size() * sizeof(wchar_t));
        if (RegGetValueW(HKEY_LOCAL_MACHINE, KeyPath, name, RRF_RT_REG_SZ, nullptr, buffer.data(), &bufferSize) != ERROR_SUCCESS)
        {
            return false;
        }
        buffer.back() = L'\0';
        value.assign(buffer.data());
        return !value.empty();
    }

    bool ReadBlob(PCWSTR name, std::vector<BYTE>& value)
    {
        value.clear();
        DWORD size = 0;
        if (RegGetValueW(HKEY_LOCAL_MACHINE, KeyPath, name, RRF_RT_REG_BINARY, nullptr, nullptr, &size) != ERROR_SUCCESS || size == 0)
        {
            return false;
        }
        value.resize(size);
        if (RegGetValueW(HKEY_LOCAL_MACHINE, KeyPath, name, RRF_RT_REG_BINARY, nullptr, value.data(), &size) != ERROR_SUCCESS)
        {
            value.clear();
            return false;
        }
        value.resize(size);
        return true;
    }

    bool Protect(const BYTE* data, DWORD size, std::vector<BYTE>& blob)
    {
        blob.clear();
        DATA_BLOB in;
        in.pbData = const_cast<BYTE*>(data);
        in.cbData = size;
        DATA_BLOB entropy = EntropyBlob();
        DATA_BLOB out = {};
        if (!CryptProtectData(&in, L"Omni-Bar Unlock", &entropy, nullptr, nullptr,
                              CRYPTPROTECT_LOCAL_MACHINE | CRYPTPROTECT_UI_FORBIDDEN, &out))
        {
            return false;
        }
        bool ok = false;
        try
        {
            blob.assign(out.pbData, out.pbData + out.cbData);
            ok = true;
        }
        catch (...)
        {
            ok = false;
        }
        LocalFree(out.pbData);
        return ok;
    }

    bool Unprotect(const std::vector<BYTE>& blob, SecretBytes& plain)
    {
        plain.Wipe();
        if (blob.empty())
        {
            return false;
        }
        DATA_BLOB in;
        in.pbData = const_cast<BYTE*>(blob.data());
        in.cbData = static_cast<DWORD>(blob.size());
        DATA_BLOB entropy = EntropyBlob();
        DATA_BLOB out = {};
        if (!CryptUnprotectData(&in, nullptr, &entropy, nullptr, nullptr, CRYPTPROTECT_UI_FORBIDDEN, &out))
        {
            return false;
        }
        bool ok = false;
        try
        {
            plain.bytes.assign(out.pbData, out.pbData + out.cbData);
            ok = true;
        }
        catch (...)
        {
            ok = false;
        }
        SecureZeroMemory(out.pbData, out.cbData);
        LocalFree(out.pbData);
        return ok;
    }

    bool ReadPassword(SecretString& password)
    {
        password.Wipe();
        std::vector<BYTE> blob;
        if (!ReadBlob(ValuePassword, blob))
        {
            return false;
        }
        SecretBytes plain;
        if (!Unprotect(blob, plain) || plain.bytes.empty() || plain.bytes.size() % sizeof(wchar_t) != 0)
        {
            return false;
        }
        size_t count = plain.bytes.size() / sizeof(wchar_t);
        password.chars.assign(count + 1, L'\0');
        memcpy(password.chars.data(), plain.bytes.data(), plain.bytes.size());
        return !password.Empty();
    }
}
