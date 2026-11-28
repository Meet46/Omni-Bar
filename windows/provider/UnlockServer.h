// Omni-Bar Unlock: the pipe the receiver script forwards phone requests to (pc unlock).
//
// Runs on its own thread while the login screen shows (Advise .. UnAdvise). For each verified
// request it arms the tile for 30 s and asks LogonUI to enumerate again (CredentialsChanged);
// the tile then signs in by itself, and the pipe answers with Windows' result.
#pragma once

#include "helpers.h"
#include "OmniUnlockShared.h"
#include "UnlockVerify.h"

#include <atomic>
#include <string>
#include <vector>

class CUnlockServer
{
public:
    // Starts it, or returns nullptr when it mustn't run (kill switch, not set up, no unlock
    // key, or another login screen already owns the pipe).
    static CUnlockServer* Start(_In_ ICredentialProviderEvents* events, UINT_PTR context);

    void AddRef();
    void Release();

    // UnAdvise / provider going away: no more requests; waits (at most 5 s) for the thread.
    void Stop();

    // The tile may sign in: a verified request came in the last 30 s and hasn't been used.
    bool IsArmed() const;
    // Uses up the armed state (GetSerialization). False if it wasn't armed.
    bool TakeArmed();
    // Windows' answer to the sign-in (ReportResult), or a failure to package the credentials.
    void ReportSignIn(bool success);

private:
    CUnlockServer();
    ~CUnlockServer();
    CUnlockServer(const CUnlockServer&) = delete;
    CUnlockServer& operator=(const CUnlockServer&) = delete;

    static DWORD WINAPI ThreadProc(LPVOID parameter);
    void Run();
    void Serve(HANDLE pipe);
    std::string Handle(const char* data, size_t size);
    void NotifyLogonUi();

    long _cRef;
    CRITICAL_SECTION _lock;
    ICredentialProviderEvents* _events;  // guarded by _lock
    UINT_PTR _context;
    HANDLE _stopEvent;
    HANDLE _ioEvent;
    HANDLE _resultEvent;
    HANDLE _thread;

    std::wstring _userSid;
    OmniStore::SecretBytes _secret;
    OmniUnlock::NonceMemory _nonces;
    long long _lastAcceptedTs;
    int _badRequests;
    ULONGLONG _ignoreUntilTick;

    std::atomic<ULONGLONG> _armedUntilTick;
    std::atomic<int> _signInResult;  // 0 waiting, 1 signed in, 2 refused
};
