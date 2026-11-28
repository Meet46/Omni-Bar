// Omni-Bar Unlock: the credential provider (after Microsoft's SampleV2CredentialProvider, MIT,
// see THIRD-PARTY-NOTICES.txt). It never filters or hides other providers: the PIN and
// password tiles always stay.
#pragma once

#include "helpers.h"
#include "Dll.h"

class COmniCredential;
class CUnlockServer;

class COmniProvider : public ICredentialProvider,
                      public ICredentialProviderSetUserArray
{
public:
    // IUnknown
    IFACEMETHODIMP_(ULONG) AddRef()
    {
        return InterlockedIncrement(&_cRef);
    }

    IFACEMETHODIMP_(ULONG) Release()
    {
        long cRef = InterlockedDecrement(&_cRef);
        if (!cRef)
        {
            delete this;
        }
        return cRef;
    }

    IFACEMETHODIMP QueryInterface(_In_ REFIID riid, _COM_Outptr_ void **ppv)
    {
        static const QITAB qit[] =
        {
            QITABENT(COmniProvider, ICredentialProvider),
            QITABENT(COmniProvider, ICredentialProviderSetUserArray),
            { 0 },
        };
        return QISearch(this, qit, riid, ppv);
    }

public:
    // ICredentialProvider
    IFACEMETHODIMP SetUsageScenario(CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus, DWORD dwFlags);
    IFACEMETHODIMP SetSerialization(_In_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION const *pcpcs);

    IFACEMETHODIMP Advise(_In_ ICredentialProviderEvents *pcpe, _In_ UINT_PTR upAdviseContext);
    IFACEMETHODIMP UnAdvise();

    IFACEMETHODIMP GetFieldDescriptorCount(_Out_ DWORD *pdwCount);
    IFACEMETHODIMP GetFieldDescriptorAt(DWORD dwIndex, _Outptr_result_nullonfailure_ CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR **ppcpfd);

    IFACEMETHODIMP GetCredentialCount(_Out_ DWORD *pdwCount,
                                      _Out_ DWORD *pdwDefault,
                                      _Out_ BOOL *pbAutoLogonWithDefault);
    IFACEMETHODIMP GetCredentialAt(DWORD dwIndex, _Outptr_result_nullonfailure_ ICredentialProviderCredential **ppcpc);

    // ICredentialProviderSetUserArray
    IFACEMETHODIMP SetUserArray(_In_ ICredentialProviderUserArray *users);

    friend HRESULT COmniProvider_CreateInstance(_In_ REFIID riid, _COM_Outptr_ void **ppv);

protected:
    COmniProvider();
    virtual ~COmniProvider();

private:
    // The tile, only if: the kill switch is off, the stored password can be decrypted, and the
    // stored account is among LogonUI's users.
    void _CreateCredential();
    void _ReleaseCredential();
    void _StopServer();

    long                                _cRef;
    COmniCredential                    *_pCredential;
    ICredentialProviderUserArray       *_pCredProviderUserArray;
    CUnlockServer                      *_pServer;  // the phone's pipe, while LogonUI is advised
    CREDENTIAL_PROVIDER_USAGE_SCENARIO  _cpus;
};
