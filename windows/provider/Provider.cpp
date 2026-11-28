// Omni-Bar Unlock: the credential provider (after Microsoft's SampleV2CredentialProvider, MIT,
// see THIRD-PARTY-NOTICES.txt). Every COM method is guarded: on any error it returns a failure
// HRESULT and shows nothing.

#include "Provider.h"
#include "Credential.h"
#include "Log.h"
#include "OmniUnlockShared.h"
#include "UnlockServer.h"

#include <new>
#include <string>

COmniProvider::COmniProvider() :
    _cRef(1),
    _pCredential(nullptr),
    _pCredProviderUserArray(nullptr),
    _pServer(nullptr),
    _cpus(CPUS_INVALID)
{
    DllAddRef();
}

COmniProvider::~COmniProvider()
{
    _StopServer();
    _ReleaseCredential();
    if (_pCredProviderUserArray)
    {
        _pCredProviderUserArray->Release();
        _pCredProviderUserArray = nullptr;
    }
    DllRelease();
}

void COmniProvider::_StopServer()
{
    if (_pServer)
    {
        _pServer->Stop();
        _pServer->Release();
        _pServer = nullptr;
    }
}

// Only the lock screen and the sign-in screen. Everything else (UAC prompts, password
// change, ...) is unsupported.
HRESULT COmniProvider::SetUsageScenario(CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus, DWORD /*dwFlags*/)
{
    OMNI_GUARD_BEGIN
    switch (cpus)
    {
    case CPUS_LOGON:
    case CPUS_UNLOCK_WORKSTATION:
        // The tile only exists after a verified phone request (see GetCredentialCount).
        _cpus = cpus;
        OmniLog(L"provider: scenario %s", cpus == CPUS_LOGON ? L"sign-in" : L"unlock");
        return S_OK;
    default:
        return E_NOTIMPL;
    }
    OMNI_GUARD_END
}

HRESULT COmniProvider::SetSerialization(_In_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION const * /*pcpcs*/)
{
    return E_NOTIMPL;
}

// The login screen is showing: start listening for the phone (nothing starts if the kill switch
// is on or nothing is set up).
HRESULT COmniProvider::Advise(_In_ ICredentialProviderEvents *pcpe, _In_ UINT_PTR upAdviseContext)
{
    OMNI_GUARD_BEGIN
    _StopServer();
    if (_cpus == CPUS_LOGON || _cpus == CPUS_UNLOCK_WORKSTATION)
    {
        _pServer = CUnlockServer::Start(pcpe, upAdviseContext);
    }
    return S_OK;
    OMNI_GUARD_END
}

// The login screen is going away: stop listening.
HRESULT COmniProvider::UnAdvise()
{
    OMNI_GUARD_BEGIN
    _StopServer();
    return S_OK;
    OMNI_GUARD_END
}

HRESULT COmniProvider::GetFieldDescriptorCount(_Out_ DWORD *pdwCount)
{
    if (!pdwCount)
    {
        return E_POINTER;
    }
    *pdwCount = OFI_NUM_FIELDS;
    return S_OK;
}

HRESULT COmniProvider::GetFieldDescriptorAt(DWORD dwIndex, _Outptr_result_nullonfailure_ CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR **ppcpfd)
{
    if (!ppcpfd)
    {
        return E_POINTER;
    }
    *ppcpfd = nullptr;
    OMNI_GUARD_BEGIN
    if (dwIndex >= OFI_NUM_FIELDS)
    {
        return E_INVALIDARG;
    }
    return FieldDescriptorCoAllocCopy(s_rgCredProvFieldDescriptors[dwIndex], ppcpfd);
    OMNI_GUARD_END
}

// No tile at all, until a verified phone request arms it (then LogonUI asks again, after
// CredentialsChanged): then one tile, the default, signing in by itself. Nothing on the laptop
// itself can make it sign in.
HRESULT COmniProvider::GetCredentialCount(_Out_ DWORD *pdwCount,
                                          _Out_ DWORD *pdwDefault,
                                          _Out_ BOOL *pbAutoLogonWithDefault)
{
    if (!pdwCount || !pdwDefault || !pbAutoLogonWithDefault)
    {
        return E_POINTER;
    }
    *pdwCount = 0;
    *pdwDefault = CREDENTIAL_PROVIDER_NO_DEFAULT;
    *pbAutoLogonWithDefault = FALSE;
    OMNI_GUARD_BEGIN
    if (!_pServer || !_pServer->IsArmed())
    {
        _ReleaseCredential();
        return S_OK;
    }
    if (!_pCredential)
    {
        _CreateCredential();
    }
    if (_pCredential)
    {
        *pdwCount = 1;
        *pdwDefault = 0;
        *pbAutoLogonWithDefault = TRUE;
        OmniLog(L"provider: armed by the phone, signing in");
    }
    else
    {
        // Can't make the tile: tell the phone instead of leaving it waiting.
        _pServer->ReportSignIn(false);
    }
    return S_OK;
    OMNI_GUARD_END
}

HRESULT COmniProvider::GetCredentialAt(DWORD dwIndex, _Outptr_result_nullonfailure_ ICredentialProviderCredential **ppcpc)
{
    if (!ppcpc)
    {
        return E_POINTER;
    }
    *ppcpc = nullptr;
    OMNI_GUARD_BEGIN
    if (dwIndex != 0 || !_pCredential)
    {
        return E_INVALIDARG;
    }
    return _pCredential->QueryInterface(IID_PPV_ARGS(ppcpc));
    OMNI_GUARD_END
}

HRESULT COmniProvider::SetUserArray(_In_ ICredentialProviderUserArray *users)
{
    OMNI_GUARD_BEGIN
    if (_pCredProviderUserArray)
    {
        _pCredProviderUserArray->Release();
        _pCredProviderUserArray = nullptr;
    }
    if (users)
    {
        _pCredProviderUserArray = users;
        _pCredProviderUserArray->AddRef();
    }
    return S_OK;
    OMNI_GUARD_END
}

void COmniProvider::_ReleaseCredential()
{
    if (_pCredential)
    {
        _pCredential->Release();
        _pCredential = nullptr;
    }
}

void COmniProvider::_CreateCredential()
{
    _ReleaseCredential();

    if (OmniStore::IsDisabled())
    {
        OmniLog(L"provider: kill switch is on, no tile");
        return;
    }
    std::wstring storedSid;
    if (!OmniStore::ReadString(OmniStore::ValueUserSid, storedSid))
    {
        OmniLog(L"provider: not set up (no stored account), no tile");
        return;
    }
    {
        // Only checks that it decrypts; it's wiped at once and read again on submit.
        OmniStore::SecretString password;
        if (!OmniStore::ReadPassword(password))
        {
            OmniLog(L"provider: stored password missing or can't be decrypted, no tile");
            return;
        }
    }
    if (!_pCredProviderUserArray)
    {
        OmniLog(L"provider: no user list from Windows, no tile");
        return;
    }

    DWORD count = 0;
    if (FAILED(_pCredProviderUserArray->GetCount(&count)))
    {
        return;
    }
    for (DWORD i = 0; i < count; i++)
    {
        ICredentialProviderUser *user = nullptr;
        if (FAILED(_pCredProviderUserArray->GetAt(i, &user)) || !user)
        {
            continue;
        }
        PWSTR sid = nullptr;
        bool match = SUCCEEDED(user->GetSid(&sid)) && sid && _wcsicmp(sid, storedSid.c_str()) == 0;
        CoTaskMemFree(sid);
        if (match)
        {
            COmniCredential *credential = new (std::nothrow) COmniCredential();
            if (credential)
            {
                HRESULT hr = credential->Initialize(_cpus, user, _pServer);
                if (SUCCEEDED(hr))
                {
                    _pCredential = credential;
                    OmniLog(L"provider: tile ready for the stored account");
                }
                else
                {
                    credential->Release();
                    OmniLog(L"provider: tile setup failed (0x%08lX), no tile", static_cast<unsigned long>(hr));
                }
            }
            user->Release();
            return;
        }
        user->Release();
    }
    OmniLog(L"provider: the stored account isn't on this screen (%lu users), no tile", count);
}

// Boilerplate code to create our provider.
HRESULT COmniProvider_CreateInstance(_In_ REFIID riid, _COM_Outptr_ void **ppv)
{
    *ppv = nullptr;
    COmniProvider *pProvider = new (std::nothrow) COmniProvider();
    if (!pProvider)
    {
        return E_OUTOFMEMORY;
    }
    HRESULT hr = pProvider->QueryInterface(riid, ppv);
    pProvider->Release();
    return hr;
}
