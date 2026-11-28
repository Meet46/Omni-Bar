// Omni-Bar Unlock: the pipe the receiver script forwards phone requests to (see UnlockServer.h).
// Nothing here throws into LogonUI: the thread body is guarded, and every failure just means
// "no unlock from the phone" (the PIN and password tiles are never affected).

#include "UnlockServer.h"
#include "Dll.h"
#include "Log.h"

#include <sddl.h>
#include <new>

namespace
{
    const ULONGLONG kArmedMs = 30 * 1000;           // the tile may sign in this long after a verified request
    const DWORD kResultWaitMs = 10 * 1000;          // how long the pipe waits for Windows' answer
    const DWORD kReadWaitMs = 3 * 1000;             // a connected client must send its request this fast
    const DWORD kReplyWaitMs = 2 * 1000;
    const int kMaxBadRequests = 5;                  // then every request is ignored ...
    const ULONGLONG kIgnoreMs = 5 * 60 * 1000;      // ... for this long
    const DWORD kStopWaitMs = 5 * 1000;

    std::string Reply(bool ok, const char* error)
    {
        if (ok)
        {
            return "{\"ok\":true}";
        }
        // Our own messages: ASCII without quotes or backslashes, so no escaping is needed.
        return std::string("{\"ok\":false,\"error\":\"") + error + "\"}";
    }

    // Waits for an overlapped operation on [pipe]; false on timeout or stop (the I/O is cancelled).
    bool WaitIo(HANDLE pipe, OVERLAPPED& ov, HANDLE stopEvent, DWORD timeoutMs, DWORD& bytes)
    {
        HANDLE handles[2] = { ov.hEvent, stopEvent };
        DWORD count = stopEvent ? 2 : 1;
        DWORD wait = WaitForMultipleObjects(count, handles, FALSE, timeoutMs);
        if (wait != WAIT_OBJECT_0)
        {
            CancelIoEx(pipe, &ov);
            GetOverlappedResult(pipe, &ov, &bytes, TRUE);
            return false;
        }
        return GetOverlappedResult(pipe, &ov, &bytes, FALSE) != FALSE;
    }
}

CUnlockServer::CUnlockServer() :
    _cRef(1),
    _events(nullptr),
    _context(0),
    _stopEvent(nullptr),
    _ioEvent(nullptr),
    _resultEvent(nullptr),
    _thread(nullptr),
    _lastAcceptedTs(0),
    _badRequests(0),
    _ignoreUntilTick(0),
    _armedUntilTick(0),
    _signInResult(0)
{
    InitializeCriticalSection(&_lock);
    DllAddRef();
}

CUnlockServer::~CUnlockServer()
{
    if (_events)
    {
        _events->Release();
    }
    if (_thread)
    {
        CloseHandle(_thread);
    }
    if (_stopEvent)
    {
        CloseHandle(_stopEvent);
    }
    if (_ioEvent)
    {
        CloseHandle(_ioEvent);
    }
    if (_resultEvent)
    {
        CloseHandle(_resultEvent);
    }
    DeleteCriticalSection(&_lock);
    DllRelease();
}

void CUnlockServer::AddRef()
{
    InterlockedIncrement(&_cRef);
}

void CUnlockServer::Release()
{
    if (InterlockedDecrement(&_cRef) == 0)
    {
        delete this;
    }
}

CUnlockServer* CUnlockServer::Start(_In_ ICredentialProviderEvents* events, UINT_PTR context)
{
    try
    {
        if (!events || OmniStore::IsDisabled())
        {
            return nullptr;
        }
        CUnlockServer* server = new (std::nothrow) CUnlockServer();
        if (!server)
        {
            return nullptr;
        }
        std::vector<BYTE> blob;
        if (!OmniStore::ReadString(OmniStore::ValueUserSid, server->_userSid) ||
            !OmniStore::ReadBlob(OmniStore::ValueSecret, blob) ||
            !OmniStore::Unprotect(blob, server->_secret) || server->_secret.bytes.size() != 32)
        {
            OmniLog(L"pipe: no unlock key stored (run OmniUnlockSetup.exe), phone unlock is off");
            server->Release();
            return nullptr;
        }
        ULONGLONG last = 0;
        DWORD size = sizeof(last);
        if (RegGetValueW(HKEY_LOCAL_MACHINE, OmniStore::KeyPath, OmniStore::ValueLastUnlockTs, RRF_RT_REG_QWORD, nullptr, &last, &size) == ERROR_SUCCESS)
        {
            server->_lastAcceptedTs = static_cast<long long>(last);
        }

        server->_stopEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
        server->_ioEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
        server->_resultEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
        if (!server->_stopEvent || !server->_ioEvent || !server->_resultEvent)
        {
            server->Release();
            return nullptr;
        }
        events->AddRef();
        server->_events = events;
        server->_context = context;

        server->AddRef();  // the thread's reference
        server->_thread = CreateThread(nullptr, 0, ThreadProc, server, 0, nullptr);
        if (!server->_thread)
        {
            server->Release();  // the thread's
            server->Release();
            return nullptr;
        }
        return server;
    }
    catch (...)
    {
        return nullptr;
    }
}

void CUnlockServer::Stop()
{
    SetEvent(_stopEvent);
    ICredentialProviderEvents* events = nullptr;
    EnterCriticalSection(&_lock);
    events = _events;
    _events = nullptr;
    LeaveCriticalSection(&_lock);
    if (events)
    {
        events->Release();
    }
    _armedUntilTick = 0;
    if (_thread && WaitForSingleObject(_thread, kStopWaitMs) == WAIT_TIMEOUT)
    {
        // It holds its own reference (and the DLL's), so it finishes safely on its own.
        OmniLog(L"pipe: still finishing a request while the login screen closes");
    }
}

bool CUnlockServer::IsArmed() const
{
    return _armedUntilTick.load() > GetTickCount64();
}

bool CUnlockServer::TakeArmed()
{
    ULONGLONG until = _armedUntilTick.load();
    return until > GetTickCount64() && _armedUntilTick.compare_exchange_strong(until, 0);
}

void CUnlockServer::ReportSignIn(bool success)
{
    _signInResult = success ? 1 : 2;
    SetEvent(_resultEvent);
}

DWORD WINAPI CUnlockServer::ThreadProc(LPVOID parameter)
{
    CUnlockServer* server = static_cast<CUnlockServer*>(parameter);
    try
    {
        server->Run();
    }
    catch (...)
    {
        OmniLog(L"pipe: stopped after an unexpected error");
    }
    server->Release();
    return 0;
}

void CUnlockServer::Run()
{
    // Only the stored account (the receiver script runs as you) and SYSTEM; medium integrity
    // may write; no network clients.
    std::wstring sddl = L"D:P(A;;GA;;;SY)(A;;GRGW;;;" + _userSid + L")S:(ML;;NW;;;ME)";
    PSECURITY_DESCRIPTOR sd = nullptr;
    if (!ConvertStringSecurityDescriptorToSecurityDescriptorW(sddl.c_str(), SDDL_REVISION_1, &sd, nullptr))
    {
        OmniLog(L"pipe: couldn't build its access rules (%lu)", GetLastError());
        return;
    }
    SECURITY_ATTRIBUTES sa = { sizeof(sa), sd, FALSE };
    OmniLog(L"pipe: listening for the phone");

    while (WaitForSingleObject(_stopEvent, 0) == WAIT_TIMEOUT)
    {
        HANDLE pipe = CreateNamedPipeW(OmniStore::PipeName,
                                       PIPE_ACCESS_DUPLEX | FILE_FLAG_OVERLAPPED | FILE_FLAG_FIRST_PIPE_INSTANCE,
                                       PIPE_TYPE_MESSAGE | PIPE_READMODE_MESSAGE | PIPE_WAIT | PIPE_REJECT_REMOTE_CLIENTS,
                                       1, 4096, 4096, 0, &sa);
        if (pipe == INVALID_HANDLE_VALUE)
        {
            OmniLog(L"pipe: couldn't create it (%lu); phone unlock is off for this screen", GetLastError());
            break;
        }

        OVERLAPPED ov = {};
        ov.hEvent = _ioEvent;
        ResetEvent(_ioEvent);
        bool connected = ConnectNamedPipe(pipe, &ov) != FALSE;
        DWORD error = connected ? ERROR_SUCCESS : GetLastError();
        if (!connected && error == ERROR_IO_PENDING)
        {
            DWORD bytes = 0;
            connected = WaitIo(pipe, ov, _stopEvent, INFINITE, bytes);
        }
        else if (!connected && error == ERROR_PIPE_CONNECTED)
        {
            connected = true;
        }

        if (connected && WaitForSingleObject(_stopEvent, 0) == WAIT_TIMEOUT)
        {
            Serve(pipe);
        }
        DisconnectNamedPipe(pipe);
        CloseHandle(pipe);
    }
    LocalFree(sd);
}

void CUnlockServer::Serve(HANDLE pipe)
{
    char buffer[OmniUnlock::kMaxRequestBytes + 1];
    OVERLAPPED ov = {};
    ov.hEvent = _ioEvent;
    ResetEvent(_ioEvent);
    DWORD bytes = 0;
    bool read = ReadFile(pipe, buffer, OmniUnlock::kMaxRequestBytes, nullptr, &ov) != FALSE;
    DWORD error = read ? ERROR_SUCCESS : GetLastError();
    if (read || error == ERROR_IO_PENDING)
    {
        read = WaitIo(pipe, ov, _stopEvent, kReadWaitMs, bytes);
        error = read ? ERROR_SUCCESS : GetLastError();
    }

    std::string reply;
    if (!read && error == ERROR_MORE_DATA)
    {
        reply = Reply(false, OmniUnlock::ErrorText(OmniUnlock::Check::BadFormat));
    }
    else if (!read || bytes == 0)
    {
        return;  // nothing sent in time, or the login screen is closing
    }
    else
    {
        reply = Handle(buffer, bytes);
    }

    ResetEvent(_ioEvent);
    OVERLAPPED wov = {};
    wov.hEvent = _ioEvent;
    DWORD written = 0;
    bool wrote = WriteFile(pipe, reply.data(), static_cast<DWORD>(reply.size()), nullptr, &wov) != FALSE;
    if (wrote || GetLastError() == ERROR_IO_PENDING)
    {
        wrote = WaitIo(pipe, wov, nullptr, kReplyWaitMs, written);
    }
    if (!wrote)
    {
        OmniLog(L"pipe: couldn't send the answer back");
        return;
    }
    // Let the script read the answer before disconnecting (that would drop it): wait for it to
    // close its end.
    ResetEvent(_ioEvent);
    OVERLAPPED cov = {};
    cov.hEvent = _ioEvent;
    char ignored[16];
    DWORD extra = 0;
    if (!ReadFile(pipe, ignored, sizeof(ignored), nullptr, &cov) && GetLastError() == ERROR_IO_PENDING)
    {
        WaitIo(pipe, cov, nullptr, kReplyWaitMs, extra);
    }
}

std::string CUnlockServer::Handle(const char* data, size_t size)
{
    ULONGLONG tick = GetTickCount64();
    if (tick < _ignoreUntilTick)
    {
        OmniLog(L"pipe: request ignored (too many bad ones lately)");
        return Reply(false, "Unlock failed: too many wrong requests. Try again in 5 minutes.");
    }

    long long now = OmniUnlock::NowUnixMs();
    OmniUnlock::Request request;
    OmniUnlock::Check check = OmniUnlock::ParseRequest(data, size, request)
        ? OmniUnlock::Verify(_secret.bytes, request, now, _nonces, _lastAcceptedTs)
        : OmniUnlock::Check::BadFormat;
    if (check != OmniUnlock::Check::Ok)
    {
        _badRequests++;
        OmniLog(L"pipe: refused a request (%S), %d bad in a row", OmniUnlock::ErrorText(check), _badRequests);
        if (_badRequests >= kMaxBadRequests)
        {
            _badRequests = 0;
            _ignoreUntilTick = tick + kIgnoreMs;
            OmniLog(L"pipe: ignoring every request for 5 minutes");
        }
        return Reply(false, OmniUnlock::ErrorText(check));
    }

    _badRequests = 0;
    _nonces.Remember(request.nonce, now);
    _lastAcceptedTs = request.ts;
    ULONGLONG last = static_cast<ULONGLONG>(request.ts);
    RegSetKeyValueW(HKEY_LOCAL_MACHINE, OmniStore::KeyPath, OmniStore::ValueLastUnlockTs, REG_QWORD, &last, sizeof(last));

    _signInResult = 0;
    ResetEvent(_resultEvent);
    _armedUntilTick = GetTickCount64() + kArmedMs;
    OmniLog(L"pipe: verified a request from the phone, asking Windows to sign in");
    NotifyLogonUi();

    HANDLE handles[2] = { _resultEvent, _stopEvent };
    DWORD wait = WaitForMultipleObjects(2, handles, FALSE, kResultWaitMs);
    if (wait == WAIT_OBJECT_0 && _signInResult == 1)
    {
        return Reply(true, nullptr);
    }
    _armedUntilTick = 0;
    if (wait == WAIT_OBJECT_0)
    {
        return Reply(false, "Unlock failed: Windows refused the stored password. Run OmniUnlockSetup.exe again.");
    }
    OmniLog(L"pipe: Windows didn't sign in within 10 s");
    return Reply(false, "Unlock failed: the laptop didn't finish signing in");
}

void CUnlockServer::NotifyLogonUi()
{
    ICredentialProviderEvents* events = nullptr;
    EnterCriticalSection(&_lock);
    events = _events;
    if (events)
    {
        events->AddRef();
    }
    LeaveCriticalSection(&_lock);
    if (events)
    {
        events->CredentialsChanged(_context);
        events->Release();
    }
}
