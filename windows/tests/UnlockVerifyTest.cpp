// Omni-Bar Unlock: console test for the login plugin's request check (UnlockVerify).
// Built and run by tools\build-unlock.ps1. Exit code 0 = all passed.
//
// The test vector is shared with the phone's unit test (PcUnlockTest.kt):
//   secret = bytes 0..31, ts = 1764000000000, nonce = base64(bytes 16..31)
//   mac    = P5GlYRXT4fyJT18uUMG4q1yRQ//fSbmroY/GkkJhG4E=

#include "UnlockVerify.h"

#include <cstdio>
#include <string>
#include <vector>

using namespace OmniUnlock;

namespace
{
    int g_failures = 0;

    void Expect(bool condition, const char* name)
    {
        std::printf("%s  %s\n", condition ? "PASS" : "FAIL", name);
        if (!condition)
        {
            g_failures++;
        }
    }

    std::vector<BYTE> Bytes(int from, int count)
    {
        std::vector<BYTE> bytes;
        for (int i = 0; i < count; i++)
        {
            bytes.push_back(static_cast<BYTE>(from + i));
        }
        return bytes;
    }

    const long long kTs = 1764000000000LL;
    const char kNonce[] = "EBESExQVFhcYGRobHB0eHw==";
    const char kMac[] = "P5GlYRXT4fyJT18uUMG4q1yRQ//fSbmroY/GkkJhG4E=";

    Request Good()
    {
        Request r;
        r.ts = kTs;
        r.nonce = kNonce;
        r.mac = kMac;
        return r;
    }

    bool Parses(const std::string& json, Request& r)
    {
        return ParseRequest(json.data(), json.size(), r);
    }
}

int main()
{
    const std::vector<BYTE> secret = Bytes(0, 32);
    NonceMemory nonces;

    // The exact signature the phone makes.
    std::vector<BYTE> mac;
    std::vector<BYTE> expected;
    Expect(HmacSha256(secret, SignedText(Good()), mac) && Base64Decode(kMac, expected) && mac == expected,
           "HMAC matches the shared test vector");
    Expect(SignedText(Good()) == "unlock|1764000000000|EBESExQVFhcYGRobHB0eHw==", "signed text format");

    // Good.
    Expect(Verify(secret, Good(), kTs + 1000, nonces, 0) == Check::Ok, "good request (1 s old)");
    Expect(Verify(secret, Good(), kTs - 5000, nonces, 0) == Check::Ok, "good request (phone clock 5 s ahead)");

    // Expired.
    Expect(Verify(secret, Good(), kTs + 31000, nonces, 0) == Check::Expired, "expired (31 s old)");
    Expect(Verify(secret, Good(), kTs - 31000, nonces, 0) == Check::Expired, "expired (31 s in the future)");

    // Wrong MAC.
    Expect(Verify(Bytes(1, 32), Good(), kTs + 1000, nonces, 0) == Check::BadMac, "wrong key");
    Request tampered = Good();
    tampered.ts = kTs + 1;
    Expect(Verify(secret, tampered, kTs + 1000, nonces, 0) == Check::BadMac, "tampered ts");
    Request otherNonce = Good();
    otherNonce.nonce = "AAAAAAAAAAAAAAAAAAAAAA==";
    Expect(Verify(secret, otherNonce, kTs + 1000, nonces, 0) == Check::BadMac, "tampered nonce");

    // Replayed: the same nonce again, or a ts that isn't newer than the last accepted one.
    nonces.Remember(kNonce, kTs + 1000);
    Expect(Verify(secret, Good(), kTs + 2000, nonces, 0) == Check::Replayed, "replayed nonce");
    Expect(Verify(secret, Good(), kTs + 1000 + kNonceMemoryMs - 29000, nonces, 0) == Check::Expired,
           "nonce memory outlives the 30 s window");
    NonceMemory fresh;
    Expect(Verify(secret, Good(), kTs + 1000, fresh, kTs) == Check::Replayed, "ts not newer than last accepted (after re-lock)");
    Expect(Verify(secret, Good(), kTs + 1000, fresh, kTs - 1) == Check::Ok, "ts newer than last accepted");

    // Bad format.
    Request shortNonce = Good();
    shortNonce.nonce = "AAAA";
    Expect(Verify(secret, shortNonce, kTs + 1000, fresh, 0) == Check::BadFormat, "nonce not 16 bytes");
    Request shortMac = Good();
    shortMac.mac = "AAAA";
    Expect(Verify(secret, shortMac, kTs + 1000, fresh, 0) == Check::BadFormat, "mac not 32 bytes");

    // Parsing.
    Request r;
    Expect(Parses("{\"ts\":1764000000000,\"nonce\":\"EBESExQVFhcYGRobHB0eHw==\",\"mac\":\"P5GlYRXT4fyJT18uUMG4q1yRQ//fSbmroY/GkkJhG4E=\"}", r) &&
               r.ts == kTs && r.nonce == kNonce && r.mac == kMac,
           "parses the request the receiver forwards");
    Expect(Parses(" { \"mac\" : \"a\" , \"ts\" : 1 , \"nonce\" : \"b\" } ", r), "any key order and spaces");
    Expect(!Parses("{\"ts\":1,\"nonce\":\"b\"}", r), "rejects a missing mac");
    Expect(!Parses("{\"ts\":1,\"nonce\":\"b\",\"mac\":\"c\",\"x\":1}", r), "rejects an unknown key");
    Expect(!Parses("{\"ts\":1,\"ts\":2,\"nonce\":\"b\",\"mac\":\"c\"}", r), "rejects a repeated key");
    Expect(!Parses("{\"ts\":\"1\",\"nonce\":\"b\",\"mac\":\"c\"}", r), "rejects ts as a string");
    Expect(!Parses("{\"ts\":-1,\"nonce\":\"b\",\"mac\":\"c\"}", r), "rejects a negative ts");
    Expect(!Parses("{\"ts\":1,\"nonce\":\"b\\\"\",\"mac\":\"c\"}", r), "rejects escapes");
    Expect(!Parses("{\"ts\":1,\"nonce\":\"b!\",\"mac\":\"c\"}", r), "rejects non-base64 characters");
    Expect(!Parses("{\"ts\":1,\"nonce\":\"b\",\"mac\":\"c\"} x", r), "rejects trailing text");
    Expect(!Parses("", r), "rejects empty input");
    Expect(!Parses(std::string(2000, '{'), r), "rejects oversized input");

    std::printf("\n%s (%d failed)\n", g_failures == 0 ? "ALL PASSED" : "FAILURES", g_failures);
    return g_failures == 0 ? 0 : 1;
}
