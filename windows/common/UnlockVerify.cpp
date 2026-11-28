// Omni-Bar Unlock: checking a phone's unlock request (see UnlockVerify.h).

#include "UnlockVerify.h"

#include <bcrypt.h>
#include <wincrypt.h>
#include <cstdio>
#include <cstring>

namespace OmniUnlock
{
    namespace
    {
        bool IsBase64Char(char c)
        {
            return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '+' || c == '/' || c == '=';
        }

        void SkipSpaces(const char*& p, const char* end)
        {
            while (p < end && (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n'))
            {
                p++;
            }
        }

        // "..." without escapes; at most 128 characters.
        bool ReadString(const char*& p, const char* end, std::string& out)
        {
            if (p >= end || *p != '"')
            {
                return false;
            }
            p++;
            const char* start = p;
            while (p < end && *p != '"')
            {
                if (*p == '\\' || static_cast<unsigned char>(*p) < 0x20 || p - start > 128)
                {
                    return false;
                }
                p++;
            }
            if (p >= end)
            {
                return false;
            }
            out.assign(start, p);
            p++;
            return true;
        }

        // A non-negative integer of at most 15 digits (unix ms fits).
        bool ReadInteger(const char*& p, const char* end, long long& out)
        {
            const char* start = p;
            long long value = 0;
            while (p < end && *p >= '0' && *p <= '9')
            {
                if (p - start >= 15)
                {
                    return false;
                }
                value = value * 10 + (*p - '0');
                p++;
            }
            if (p == start)
            {
                return false;
            }
            out = value;
            return true;
        }

        bool ConstantTimeEqual(const std::vector<BYTE>& a, const std::vector<BYTE>& b)
        {
            if (a.size() != b.size())
            {
                return false;
            }
            BYTE diff = 0;
            for (size_t i = 0; i < a.size(); i++)
            {
                diff |= static_cast<BYTE>(a[i] ^ b[i]);
            }
            return diff == 0;
        }
    }

    bool NonceMemory::Seen(const std::string& nonce, long long nowMs) const
    {
        for (const auto& entry : _entries)
        {
            if (entry.second == nonce && nowMs - entry.first < kNonceMemoryMs)
            {
                return true;
            }
        }
        return false;
    }

    void NonceMemory::Remember(const std::string& nonce, long long nowMs)
    {
        Forget(nowMs);
        _entries.emplace_back(nowMs, nonce);
    }

    void NonceMemory::Forget(long long nowMs)
    {
        while (!_entries.empty() && nowMs - _entries.front().first >= kNonceMemoryMs)
        {
            _entries.pop_front();
        }
    }

    bool ParseRequest(const char* data, size_t size, Request& request)
    {
        request = Request();
        if (!data || size == 0 || size > kMaxRequestBytes)
        {
            return false;
        }
        const char* p = data;
        const char* end = data + size;
        bool haveTs = false;
        bool haveNonce = false;
        bool haveMac = false;

        SkipSpaces(p, end);
        if (p >= end || *p != '{')
        {
            return false;
        }
        p++;
        for (;;)
        {
            SkipSpaces(p, end);
            std::string key;
            if (!ReadString(p, end, key))
            {
                return false;
            }
            SkipSpaces(p, end);
            if (p >= end || *p != ':')
            {
                return false;
            }
            p++;
            SkipSpaces(p, end);
            if (key == "ts" && !haveTs)
            {
                if (!ReadInteger(p, end, request.ts))
                {
                    return false;
                }
                haveTs = true;
            }
            else if (key == "nonce" && !haveNonce)
            {
                if (!ReadString(p, end, request.nonce))
                {
                    return false;
                }
                haveNonce = true;
            }
            else if (key == "mac" && !haveMac)
            {
                if (!ReadString(p, end, request.mac))
                {
                    return false;
                }
                haveMac = true;
            }
            else
            {
                return false;  // unknown or repeated key
            }
            SkipSpaces(p, end);
            if (p < end && *p == ',')
            {
                p++;
                continue;
            }
            if (p < end && *p == '}')
            {
                p++;
                break;
            }
            return false;
        }
        SkipSpaces(p, end);
        if (p != end || !haveTs || !haveNonce || !haveMac)
        {
            return false;
        }
        for (char c : request.nonce)
        {
            if (!IsBase64Char(c))
            {
                return false;
            }
        }
        for (char c : request.mac)
        {
            if (!IsBase64Char(c))
            {
                return false;
            }
        }
        return true;
    }

    std::string SignedText(const Request& request)
    {
        char ts[32];
        sprintf_s(ts, "%lld", request.ts);
        return std::string("unlock|") + ts + "|" + request.nonce;
    }

    bool HmacSha256(const std::vector<BYTE>& key, const std::string& text, std::vector<BYTE>& mac)
    {
        mac.clear();
        BCRYPT_ALG_HANDLE algorithm = nullptr;
        if (!BCRYPT_SUCCESS(BCryptOpenAlgorithmProvider(&algorithm, BCRYPT_SHA256_ALGORITHM, nullptr, BCRYPT_ALG_HANDLE_HMAC_FLAG)))
        {
            return false;
        }
        bool ok = false;
        BCRYPT_HASH_HANDLE hash = nullptr;
        if (BCRYPT_SUCCESS(BCryptCreateHash(algorithm, &hash, nullptr, 0, const_cast<PUCHAR>(key.data()),
                                            static_cast<ULONG>(key.size()), 0)))
        {
            BYTE out[32];
            if (BCRYPT_SUCCESS(BCryptHashData(hash, reinterpret_cast<PUCHAR>(const_cast<char*>(text.data())),
                                              static_cast<ULONG>(text.size()), 0)) &&
                BCRYPT_SUCCESS(BCryptFinishHash(hash, out, sizeof(out), 0)))
            {
                mac.assign(out, out + sizeof(out));
                ok = true;
            }
            SecureZeroMemory(out, sizeof(out));
            BCryptDestroyHash(hash);
        }
        BCryptCloseAlgorithmProvider(algorithm, 0);
        return ok;
    }

    bool Base64Decode(const std::string& text, std::vector<BYTE>& bytes)
    {
        bytes.clear();
        if (text.empty())
        {
            return false;
        }
        DWORD size = 0;
        if (!CryptStringToBinaryA(text.c_str(), static_cast<DWORD>(text.size()), CRYPT_STRING_BASE64, nullptr, &size, nullptr, nullptr) || size == 0)
        {
            return false;
        }
        bytes.resize(size);
        if (!CryptStringToBinaryA(text.c_str(), static_cast<DWORD>(text.size()), CRYPT_STRING_BASE64, bytes.data(), &size, nullptr, nullptr))
        {
            bytes.clear();
            return false;
        }
        bytes.resize(size);
        return true;
    }

    Check Verify(const std::vector<BYTE>& secret, const Request& request, long long nowMs,
                 const NonceMemory& nonces, long long lastAcceptedTs)
    {
        std::vector<BYTE> nonce;
        std::vector<BYTE> mac;
        if (secret.empty() || !Base64Decode(request.nonce, nonce) || nonce.size() != kNonceBytes ||
            !Base64Decode(request.mac, mac) || mac.size() != kMacBytes)
        {
            return Check::BadFormat;
        }
        long long skew = nowMs - request.ts;
        if (skew > kMaxClockSkewMs || skew < -kMaxClockSkewMs)
        {
            return Check::Expired;
        }
        std::vector<BYTE> expected;
        if (!HmacSha256(secret, SignedText(request), expected))
        {
            return Check::BadFormat;
        }
        bool macOk = ConstantTimeEqual(expected, mac);
        SecureZeroMemory(expected.data(), expected.size());
        if (!macOk)
        {
            return Check::BadMac;
        }
        if (request.ts <= lastAcceptedTs || nonces.Seen(request.nonce, nowMs))
        {
            return Check::Replayed;
        }
        return Check::Ok;
    }

    long long NowUnixMs()
    {
        FILETIME ft;
        GetSystemTimeAsFileTime(&ft);
        ULARGE_INTEGER t;
        t.LowPart = ft.dwLowDateTime;
        t.HighPart = ft.dwHighDateTime;
        // 100 ns ticks since 1601 -> ms since 1970.
        return static_cast<long long>((t.QuadPart - 116444736000000000ULL) / 10000ULL);
    }

    const char* ErrorText(Check check)
    {
        switch (check)
        {
        case Check::Ok:
            return "";
        case Check::Expired:
            return "Unlock failed: the phone's and laptop's clocks are more than 30 seconds apart";
        case Check::BadMac:
            return "Unlock failed: the unlock key doesn't match this laptop";
        case Check::Replayed:
            return "Unlock failed: this request was already used";
        case Check::BadFormat:
        default:
            return "Unlock failed: not a valid unlock request";
        }
    }
}
