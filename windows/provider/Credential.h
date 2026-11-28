// Omni-Bar Unlock: its one tile (after Microsoft's SampleV2CredentialProvider, MIT, see
// THIRD-PARTY-NOTICES.txt). It belongs to the stored account and exists only after a verified
// phone request; it then signs in by itself with the stored password, once.
#pragma once

#include "helpers.h"
#include "Fields.h"
#include "Dll.h"

class CUnlockServer;

class COmniCredential : public ICredentialProviderCredential2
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
            QITABENT(COmniCredential, ICredentialProviderCredential),
            QITABENT(COmniCredential, ICredentialProviderCredential2),
            { 0 },
        };
        return QISearch(this, qit, riid, ppv);
    }

    // ICredentialProviderCredential
    IFACEMETHODIMP Advise(_In_ ICredentialProviderCredentialEvents *pcpce);
    IFACEMETHODIMP UnAdvise();

    IFACEMETHODIMP SetSelected(_Out_ BOOL *pbAutoLogon);
    IFACEMETHODIMP SetDeselected();

    IFACEMETHODIMP GetFieldState(DWORD dwFieldID,
                                 _Out_ CREDENTIAL_PROVIDER_FIELD_STATE *pcpfs,
                                 _Out_ CREDENTIAL_PROVIDER_FIELD_INTERACTIVE_STATE *pcpfis);

    IFACEMETHODIMP GetStringValue(DWORD dwFieldID, _Outptr_result_nullonfailure_ PWSTR *ppwsz);
    IFACEMETHODIMP GetBitmapValue(DWORD dwFieldID, _Outptr_result_nullonfailure_ HBITMAP *phbmp);
    IFACEMETHODIMP GetCheckboxValue(DWORD dwFieldID, _Out_ BOOL *pbChecked, _Outptr_result_nullonfailure_ PWSTR *ppwszLabel);
    IFACEMETHODIMP GetComboBoxValueCount(DWORD dwFieldID, _Out_ DWORD *pcItems, _Out_ DWORD *pdwSelectedItem);
    IFACEMETHODIMP GetComboBoxValueAt(DWORD dwFieldID, DWORD dwItem, _Outptr_result_nullonfailure_ PWSTR *ppwszItem);
    IFACEMETHODIMP GetSubmitButtonValue(DWORD dwFieldID, _Out_ DWORD *pdwAdjacentTo);

    IFACEMETHODIMP SetStringValue(DWORD dwFieldID, _In_ PCWSTR pwz);
    IFACEMETHODIMP SetCheckboxValue(DWORD dwFieldID, BOOL bChecked);
    IFACEMETHODIMP SetComboBoxSelectedValue(DWORD dwFieldID, DWORD dwSelectedItem);
    IFACEMETHODIMP CommandLinkClicked(DWORD dwFieldID);

    IFACEMETHODIMP GetSerialization(_Out_ CREDENTIAL_PROVIDER_GET_SERIALIZATION_RESPONSE *pcpgsr,
                                    _Out_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION *pcpcs,
                                    _Outptr_result_maybenull_ PWSTR *ppwszOptionalStatusText,
                                    _Out_ CREDENTIAL_PROVIDER_STATUS_ICON *pcpsiOptionalStatusIcon);
    IFACEMETHODIMP ReportResult(NTSTATUS ntsStatus,
                                NTSTATUS ntsSubstatus,
                                _Outptr_result_maybenull_ PWSTR *ppwszOptionalStatusText,
                                _Out_ CREDENTIAL_PROVIDER_STATUS_ICON *pcpsiOptionalStatusIcon);

    // ICredentialProviderCredential2
    IFACEMETHODIMP GetUserSid(_Outptr_result_nullonfailure_ PWSTR *ppszSid);

public:
    COmniCredential();

    // The tile for [pcpUser] (the stored account) in scenario [cpus]; [pServer] says whether it
    // may sign in and hears Windows' answer.
    HRESULT Initialize(CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus, _In_ ICredentialProviderUser *pcpUser, _In_opt_ CUnlockServer *pServer);

private:
    virtual ~COmniCredential();

    // Local account: a packed KERB_INTERACTIVE_UNLOCK_LOGON (works for unlock and logon).
    HRESULT _SerializeLocal(_In_ PCWSTR pwzPassword, _Inout_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION *pcpcs);
    // Microsoft account: CredPackAuthenticationBuffer with the identity provider's user name.
    HRESULT _SerializeIdentityProvider(_In_ PWSTR pwzPassword, _Inout_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION *pcpcs);

    long                                    _cRef;
    CREDENTIAL_PROVIDER_USAGE_SCENARIO      _cpus;
    CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR    _rgCredProvFieldDescriptors[OFI_NUM_FIELDS];
    FIELD_STATE_PAIR                        _rgFieldStatePairs[OFI_NUM_FIELDS];
    PWSTR                                   _rgFieldStrings[OFI_NUM_FIELDS];
    PWSTR                                   _pszUserSid;
    PWSTR                                   _pszQualifiedUserName;
    bool                                    _fIsLocalUser;
    ICredentialProviderCredentialEvents    *_pCredProvCredentialEvents;
    CUnlockServer                          *_pServer;
};
