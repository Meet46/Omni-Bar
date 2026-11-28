// Omni-Bar Unlock: checking a phone's unlock request (pc unlock). Pure logic, so the
// console test (windows\tests) runs exactly what the login plugin runs.
//
// Request (one JSON object): {"ts": unix_ms, "nonce": "<16 bytes base64>", "mac": "<32 bytes base64>"}
// mac = HMAC-SHA256(secret, "unlock|" + ts + "|" + nonce)   (nonce exactly as sent)
#pragma once

#include <windows.h>
#include <string>
#include <vector>
#include <deque>

namespace OmniUnlock
{
    // Phone and laptop clocks may differ by this much.
    inline constexpr long long kMaxClockSkewMs = 30 * 1000;
    // A nonce is remembered this long.
    inline constexpr long long kNonceMemoryMs = 10 * 60 * 1000;
    inline constexpr size_t kNonceBytes = 16;
    inline constexpr size_t kMacBytes = 32;
    inline constexpr size_t kMaxRequestBytes = 1024;

    struct Request
    {
        long long ts = 0;
        std::string nonce;  // base64, as sent (signed as-is)
        std::string mac;    // base64
    };

    enum class Check
    {
        Ok,
        BadFormat,  // not a request at all
        Expired,    // ts more than 30 s away from the laptop's clock
        BadMac,     // signed with another key
        Replayed,   // this nonce (or an older ts) was already accepted
    };

    // Nonces accepted in the last 10 minutes.
    class NonceMemory
    {
    public:
        bool Seen(const std::string& nonce, long long nowMs) const;
        void Remember(const std::string& nonce, long long nowMs);

    private:
        void Forget(long long nowMs);
        std::deque<std::pair<long long, std::string>> _entries;
    };

    // {"ts":123,"nonce":"...","mac":"..."}: a flat object with exactly these keys; strings
    // without escapes. False for anything else.
    bool ParseRequest(const char* data, size_t size, Request& request);

    // The exact text the phone signs.
    std::string SignedText(const Request& request);

    // HMAC-SHA256 with BCrypt. False if it couldn't be computed.
    bool HmacSha256(const std::vector<BYTE>& key, const std::string& text, std::vector<BYTE>& mac);

    bool Base64Decode(const std::string& text, std::vector<BYTE>& bytes);

    // Everything except the bookkeeping: format, clock window, MAC (constant time), then replay
    // ([lastAcceptedTs]: newest ts ever accepted; a request must be newer). On Ok the caller
    // remembers the nonce and stores the new ts.
    Check Verify(const std::vector<BYTE>& secret, const Request& request, long long nowMs,
                 const NonceMemory& nonces, long long lastAcceptedTs);

    // The laptop's clock as unix milliseconds.
    long long NowUnixMs();

    // What the phone shows for a refused request.
    const char* ErrorText(Check check);
}
