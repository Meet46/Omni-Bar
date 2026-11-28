// Omni-Bar Unlock: its one tile (after Microsoft's SampleV2CredentialProvider, MIT, see
// THIRD-PARTY-NOTICES.txt). Every COM method is guarded: on any error it returns a failure
// HRESULT and never throws into LogonUI.

#include "Credential.h"
#include "Log.h"
#include "OmniUnlockShared.h"
#include "UnlockServer.h"

#include <propkey.h>
#include <new>

namespace
{
    const wchar_t kTitle[] = L"Omni-Bar Unlock";
    const wchar_t kHint[] = L"Unlocking from your phone";
    const wchar_t kNotSetUp[] = L"Omni-Bar Unlock isn't set up on this PC. Use your PIN.";
    const wchar_t kNotArmed[] = L"Unlock this PC from your phone (Omni-Bar: pc unlock), or use your PIN.";
    const wchar_t kRefused[] = L"Windows didn't accept the password Omni-Bar stored. Use your PIN, then run OmniUnlockSetup.exe again.";

    // The tile's icon, Omni-Bar's app icon: a white pill with a blue dot on black (24-bit).
    HBITMAP CreateTileBitmap()
    {
        const int size = 128;
        BITMAPINFO bmi = {};
        bmi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
        bmi.bmiHeader.biWidth = size;
        bmi.bmiHeader.biHeight = -size;  // top-down
        bmi.bmiHeader.biPlanes = 1;
        bmi.bmiHeader.biBitCount = 24;
        bmi.bmiHeader.biCompression = BI_RGB;
        void *bits = nullptr;
        HBITMAP bitmap = CreateDIBSection(nullptr, &bmi, DIB_RGB_COLORS, &bits, nullptr, 0);
        if (!bitmap)
        {
            return nullptr;
        }
        HDC dc = CreateCompatibleDC(nullptr);
        if (!dc)
        {
            DeleteObject(bitmap);
            return nullptr;
        }
        HGDIOBJ oldBitmap = SelectObject(dc, bitmap);
        HGDIOBJ oldPen = SelectObject(dc, GetStockObject(NULL_PEN));

        RECT all = { 0, 0, size, size };
        HBRUSH background = CreateSolidBrush(RGB(0, 0, 0));
        if (background)
        {
            FillRect(dc, &all, background);
            DeleteObject(background);
        }
        HBRUSH pill = CreateSolidBrush(RGB(255, 255, 255));
        if (pill)
        {
            HGDIOBJ old = SelectObject(dc, pill);
            RoundRect(dc, 16, 48, 112, 80, 32, 32);
            SelectObject(dc, old);
            DeleteObject(pill);
        }
        HBRUSH dot = CreateSolidBrush(RGB(10, 132, 255));
        if (dot)
        {
            HGDIOBJ old = SelectObject(dc, dot);
            Ellipse(dc, 26, 56, 42, 72);
            SelectObject(dc, old);
            DeleteObject(dot);
        }

        SelectObject(dc, oldPen);
        SelectObject(dc, oldBitmap);
        DeleteDC(dc);
        return bitmap;
    }

    // Wipes and frees a serialization buffer (it holds the encrypted password).
    void FreeSerialization(_Inout_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION *pcpcs)
    {
        if (pcpcs->rgbSerialization)
        {
            SecureZeroMemory(pcpcs->rgbSerialization, pcpcs->cbSerialization);
            CoTaskMemFree(pcpcs->rgbSerialization);
        }
        pcpcs->rgbSerialization = nullptr;
        pcpcs->cbSerialization = 0;
    }
}

COmniCredential::COmniCredential() :
    _cRef(1),
    _cpus(CPUS_INVALID),
    _pszUserSid(nullptr),
    _pszQualifiedUserName(nullptr),
    _fIsLocalUser(false),
    _pCredProvCredentialEvents(nullptr),
    _pServer(nullptr)
{
    DllAddRef();
    ZeroMemory(_rgCredProvFieldDescriptors, sizeof(_rgCredProvFieldDescriptors));
    ZeroMemory(_rgFieldStatePairs, sizeof(_rgFieldStatePairs));
    ZeroMemory(_rgFieldStrings, sizeof(_rgFieldStrings));
}

COmniCredential::~COmniCredential()
{
    for (DWORD i = 0; i < ARRAYSIZE(_rgFieldStrings); i++)
    {
        CoTaskMemFree(_rgFieldStrings[i]);
        CoTaskMemFree(_rgCredProvFieldDescriptors[i].pszLabel);
    }
    CoTaskMemFree(_pszUserSid);
    CoTaskMemFree(_pszQualifiedUserName);
    if (_pCredProvCredentialEvents)
    {
        _pCredProvCredentialEvents->Release();
    }
    if (_pServer)
    {
        _pServer->Release();
    }
    DllRelease();
}

HRESULT COmniCredential::Initialize(CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus, _In_ ICredentialProviderUser *pcpUser, _In_opt_ CUnlockServer *pServer)
{
    OMNI_GUARD_BEGIN
    _cpus = cpus;
    if (pServer)
    {
        pServer->AddRef();
        _pServer = pServer;
    }

    GUID providerId = {};
    HRESULT hr = pcpUser->GetProviderID(&providerId);
    if (FAILED(hr))
    {
        return hr;
    }
    _fIsLocalUser = (providerId == Identity_LocalUserProvider);

    for (DWORD i = 0; SUCCEEDED(hr) && i < OFI_NUM_FIELDS; i++)
    {
        _rgFieldStatePairs[i] = s_rgFieldStatePairs[i];
        hr = FieldDescriptorCopy(s_rgCredProvFieldDescriptors[i], &_rgCredProvFieldDescriptors[i]);
    }
    if (SUCCEEDED(hr))
    {
        hr = SHStrDupW(kTitle, &_rgFieldStrings[OFI_LABEL]);
    }
    if (SUCCEEDED(hr))
    {
        hr = SHStrDupW(kTitle, &_rgFieldStrings[OFI_LARGE_TEXT]);
    }
    if (SUCCEEDED(hr))
    {
        hr = SHStrDupW(kHint, &_rgFieldStrings[OFI_HINT]);
    }
    if (SUCCEEDED(hr))
    {
        hr = SHStrDupW(L"Submit", &_rgFieldStrings[OFI_SUBMIT_BUTTON]);
    }
    if (SUCCEEDED(hr))
    {
        hr = pcpUser->GetStringValue(PKEY_Identity_QualifiedUserName, &_pszQualifiedUserName);
    }
    if (SUCCEEDED(hr))
    {
        hr = pcpUser->GetSid(&_pszUserSid);
    }
    return hr;
    OMNI_GUARD_END
}

HRESULT COmniCredential::Advise(_In_ ICredentialProviderCredentialEvents *pcpce)
{
    OMNI_GUARD_BEGIN
    if (_pCredProvCredentialEvents)
    {
        _pCredProvCredentialEvents->Release();
        _pCredProvCredentialEvents = nullptr;
    }
    if (!pcpce)
    {
        return E_INVALIDARG;
    }
    return pcpce->QueryInterface(IID_PPV_ARGS(&_pCredProvCredentialEvents));
    OMNI_GUARD_END
}

HRESULT COmniCredential::UnAdvise()
{
    OMNI_GUARD_BEGIN
    if (_pCredProvCredentialEvents)
    {
        _pCredProvCredentialEvents->Release();
        _pCredProvCredentialEvents = nullptr;
    }
    return S_OK;
    OMNI_GUARD_END
}

// Selected while the phone has armed it: sign in at once.
HRESULT COmniCredential::SetSelected(_Out_ BOOL *pbAutoLogon)
{
    if (!pbAutoLogon)
    {
        return E_POINTER;
    }
    *pbAutoLogon = (_pServer && _pServer->IsArmed()) ? TRUE : FALSE;
    return S_OK;
}

HRESULT COmniCredential::SetDeselected()
{
    return S_OK;
}

HRESULT COmniCredential::GetFieldState(DWORD dwFieldID,
                                       _Out_ CREDENTIAL_PROVIDER_FIELD_STATE *pcpfs,
                                       _Out_ CREDENTIAL_PROVIDER_FIELD_INTERACTIVE_STATE *pcpfis)
{
    if (!pcpfs || !pcpfis)
    {
        return E_POINTER;
    }
    if (dwFieldID >= OFI_NUM_FIELDS)
    {
        return E_INVALIDARG;
    }
    *pcpfs = _rgFieldStatePairs[dwFieldID].cpfs;
    *pcpfis = _rgFieldStatePairs[dwFieldID].cpfis;
    return S_OK;
}

HRESULT COmniCredential::GetStringValue(DWORD dwFieldID, _Outptr_result_nullonfailure_ PWSTR *ppwsz)
{
    if (!ppwsz)
    {
        return E_POINTER;
    }
    *ppwsz = nullptr;
    OMNI_GUARD_BEGIN
    if (dwFieldID >= OFI_NUM_FIELDS || !_rgFieldStrings[dwFieldID])
    {
        return E_INVALIDARG;
    }
    return SHStrDupW(_rgFieldStrings[dwFieldID], ppwsz);
    OMNI_GUARD_END
}

HRESULT COmniCredential::GetBitmapValue(DWORD dwFieldID, _Outptr_result_nullonfailure_ HBITMAP *phbmp)
{
    if (!phbmp)
    {
        return E_POINTER;
    }
    *phbmp = nullptr;
    OMNI_GUARD_BEGIN
    if (dwFieldID != OFI_TILEIMAGE)
    {
        return E_INVALIDARG;
    }
    HBITMAP bitmap = CreateTileBitmap();
    if (!bitmap)
    {
        return E_FAIL;
    }
    *phbmp = bitmap;
    return S_OK;
    OMNI_GUARD_END
}

HRESULT COmniCredential::GetSubmitButtonValue(DWORD dwFieldID, _Out_ DWORD *pdwAdjacentTo)
{
    if (!pdwAdjacentTo)
    {
        return E_POINTER;
    }
    if (dwFieldID != OFI_SUBMIT_BUTTON)
    {
        return E_INVALIDARG;
    }
    *pdwAdjacentTo = OFI_HINT;
    return S_OK;
}

// The tile has no check boxes, combo boxes, links or editable text.
HRESULT COmniCredential::GetCheckboxValue(DWORD, _Out_ BOOL *pbChecked, _Outptr_result_nullonfailure_ PWSTR *ppwszLabel)
{
    if (pbChecked)
    {
        *pbChecked = FALSE;
    }
    if (ppwszLabel)
    {
        *ppwszLabel = nullptr;
    }
    return E_NOTIMPL;
}

HRESULT COmniCredential::GetComboBoxValueCount(DWORD, _Out_ DWORD *pcItems, _Out_ DWORD *pdwSelectedItem)
{
    if (pcItems)
    {
        *pcItems = 0;
    }
    if (pdwSelectedItem)
    {
        *pdwSelectedItem = 0;
    }
    return E_NOTIMPL;
}

HRESULT COmniCredential::GetComboBoxValueAt(DWORD, DWORD, _Outptr_result_nullonfailure_ PWSTR *ppwszItem)
{
    if (ppwszItem)
    {
        *ppwszItem = nullptr;
    }
    return E_NOTIMPL;
}

HRESULT COmniCredential::SetStringValue(DWORD, _In_ PCWSTR)
{
    return E_NOTIMPL;
}

HRESULT COmniCredential::SetCheckboxValue(DWORD, BOOL)
{
    return E_NOTIMPL;
}

HRESULT COmniCredential::SetComboBoxSelectedValue(DWORD, DWORD)
{
    return E_NOTIMPL;
}

HRESULT COmniCredential::CommandLinkClicked(DWORD)
{
    return E_NOTIMPL;
}

// Signs in with the stored password (decrypted only here, wiped right after), and only once
// per verified phone request: without one, nothing on the laptop can make it sign in.
HRESULT COmniCredential::GetSerialization(_Out_ CREDENTIAL_PROVIDER_GET_SERIALIZATION_RESPONSE *pcpgsr,
                                          _Out_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION *pcpcs,
                                          _Outptr_result_maybenull_ PWSTR *ppwszOptionalStatusText,
                                          _Out_ CREDENTIAL_PROVIDER_STATUS_ICON *pcpsiOptionalStatusIcon)
{
    if (!pcpgsr || !pcpcs || !ppwszOptionalStatusText || !pcpsiOptionalStatusIcon)
    {
        return E_POINTER;
    }
    *pcpgsr = CPGSR_NO_CREDENTIAL_NOT_FINISHED;
    *ppwszOptionalStatusText = nullptr;
    *pcpsiOptionalStatusIcon = CPSI_NONE;
    ZeroMemory(pcpcs, sizeof(*pcpcs));

    try
    {
        if (!_pServer || !_pServer->TakeArmed())
        {
            OmniLog(L"tile: submit without a phone request, refused");
            *pcpgsr = CPGSR_NO_CREDENTIAL_FINISHED;
            if (SUCCEEDED(SHStrDupW(kNotArmed, ppwszOptionalStatusText)))
            {
                *pcpsiOptionalStatusIcon = CPSI_WARNING;
            }
            return S_OK;
        }
        OmniStore::SecretString password;
        if (OmniStore::IsDisabled() || !OmniStore::ReadPassword(password))
        {
            OmniLog(L"tile: submit, but no usable stored password (or the kill switch is on)");
            _pServer->ReportSignIn(false);
            *pcpgsr = CPGSR_NO_CREDENTIAL_FINISHED;
            if (SUCCEEDED(SHStrDupW(kNotSetUp, ppwszOptionalStatusText)))
            {
                *pcpsiOptionalStatusIcon = CPSI_ERROR;
            }
            return S_OK;
        }

        HRESULT hr = _fIsLocalUser ? _SerializeLocal(password.CStr(), pcpcs) : _SerializeIdentityProvider(password.Data(), pcpcs);
        if (SUCCEEDED(hr))
        {
            pcpcs->clsidCredentialProvider = CLSID_OmniUnlockProvider;
            *pcpgsr = CPGSR_RETURN_CREDENTIAL_FINISHED;
            OmniLog(L"tile: submit, credentials handed to Windows (%s account, scenario %d)",
                    _fIsLocalUser ? L"local" : L"Microsoft", static_cast<int>(_cpus));
        }
        else
        {
            FreeSerialization(pcpcs);
            _pServer->ReportSignIn(false);
            OmniLog(L"tile: submit failed to package the credentials (0x%08lX)", static_cast<unsigned long>(hr));
        }
        return hr;
    }
    catch (...)
    {
        FreeSerialization(pcpcs);
        if (_pServer)
        {
            _pServer->ReportSignIn(false);
        }
        *pcpgsr = CPGSR_NO_CREDENTIAL_NOT_FINISHED;
        return E_FAIL;
    }
}

HRESULT COmniCredential::_SerializeLocal(_In_ PCWSTR pwzPassword, _Inout_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION *pcpcs)
{
    // For a local user, the domain and user name come from the qualified name (domain\username).
    // CredPackAuthenticationBuffer() can't be used: it doesn't work for unlocking.
    if (!_pszQualifiedUserName)
    {
        return E_UNEXPECTED;
    }
    PWSTR pwzProtectedPassword = nullptr;
    HRESULT hr = ProtectIfNecessaryAndCopyPassword(pwzPassword, _cpus, &pwzProtectedPassword);
    if (SUCCEEDED(hr))
    {
        PWSTR pszDomain = nullptr;
        PWSTR pszUsername = nullptr;
        hr = SplitDomainAndUsername(_pszQualifiedUserName, &pszDomain, &pszUsername);
        if (SUCCEEDED(hr))
        {
            KERB_INTERACTIVE_UNLOCK_LOGON kiul;
            hr = KerbInteractiveUnlockLogonInit(pszDomain, pszUsername, pwzProtectedPassword, _cpus, &kiul);
            if (SUCCEEDED(hr))
            {
                // KERB_INTERACTIVE_UNLOCK_LOGON is used for both unlock and logon; Winlogon fills
                // in its LUID as needed.
                hr = KerbInteractiveUnlockLogonPack(kiul, &pcpcs->rgbSerialization, &pcpcs->cbSerialization);
                if (SUCCEEDED(hr))
                {
                    ULONG ulAuthPackage = 0;
                    hr = RetrieveNegotiateAuthPackage(&ulAuthPackage);
                    if (SUCCEEDED(hr))
                    {
                        pcpcs->ulAuthenticationPackage = ulAuthPackage;
                    }
                }
            }
            CoTaskMemFree(pszDomain);
            CoTaskMemFree(pszUsername);
        }
        SecureZeroMemory(pwzProtectedPassword, wcslen(pwzProtectedPassword) * sizeof(wchar_t));
        CoTaskMemFree(pwzProtectedPassword);
    }
    return hr;
}

HRESULT COmniCredential::_SerializeIdentityProvider(_In_ PWSTR pwzPassword, _Inout_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION *pcpcs)
{
    if (!_pszQualifiedUserName || !pwzPassword)
    {
        return E_UNEXPECTED;
    }
    DWORD dwAuthFlags = CRED_PACK_PROTECTED_CREDENTIALS | CRED_PACK_ID_PROVIDER_CREDENTIALS;

    // First the size of the authentication buffer.
    DWORD cb = 0;
    if (CredPackAuthenticationBufferW(dwAuthFlags, _pszQualifiedUserName, pwzPassword, nullptr, &cb) ||
        GetLastError() != ERROR_INSUFFICIENT_BUFFER || cb == 0)
    {
        return E_FAIL;
    }
    BYTE *buffer = static_cast<BYTE *>(CoTaskMemAlloc(cb));
    if (!buffer)
    {
        return E_OUTOFMEMORY;
    }
    HRESULT hr;
    if (CredPackAuthenticationBufferW(dwAuthFlags, _pszQualifiedUserName, pwzPassword, buffer, &cb))
    {
        ULONG ulAuthPackage = 0;
        hr = RetrieveNegotiateAuthPackage(&ulAuthPackage);
        if (SUCCEEDED(hr))
        {
            pcpcs->rgbSerialization = buffer;
            pcpcs->cbSerialization = cb;
            pcpcs->ulAuthenticationPackage = ulAuthPackage;
            return S_OK;
        }
    }
    else
    {
        hr = HRESULT_FROM_WIN32(GetLastError());
        if (SUCCEEDED(hr))
        {
            hr = E_FAIL;
        }
    }
    SecureZeroMemory(buffer, cb);
    CoTaskMemFree(buffer);
    return hr;
}

HRESULT COmniCredential::ReportResult(NTSTATUS ntsStatus,
                                      NTSTATUS ntsSubstatus,
                                      _Outptr_result_maybenull_ PWSTR *ppwszOptionalStatusText,
                                      _Out_ CREDENTIAL_PROVIDER_STATUS_ICON *pcpsiOptionalStatusIcon)
{
    if (!ppwszOptionalStatusText || !pcpsiOptionalStatusIcon)
    {
        return E_POINTER;
    }
    *ppwszOptionalStatusText = nullptr;
    *pcpsiOptionalStatusIcon = CPSI_NONE;
    OMNI_GUARD_BEGIN
    if (FAILED(HRESULT_FROM_NT(ntsStatus)))
    {
        OmniLog(L"tile: Windows refused the sign-in (status 0x%08lX, substatus 0x%08lX)",
                static_cast<unsigned long>(ntsStatus), static_cast<unsigned long>(ntsSubstatus));
        if (SUCCEEDED(SHStrDupW(kRefused, ppwszOptionalStatusText)))
        {
            *pcpsiOptionalStatusIcon = CPSI_ERROR;
        }
        if (_pServer)
        {
            _pServer->ReportSignIn(false);
        }
    }
    else
    {
        OmniLog(L"tile: signed in");
        if (_pServer)
        {
            _pServer->ReportSignIn(true);
        }
    }
    // nullptr is a valid status text, so this can't fail.
    return S_OK;
    OMNI_GUARD_END
}

HRESULT COmniCredential::GetUserSid(_Outptr_result_nullonfailure_ PWSTR *ppszSid)
{
    if (!ppszSid)
    {
        return E_POINTER;
    }
    *ppszSid = nullptr;
    OMNI_GUARD_BEGIN
    if (!_pszUserSid)
    {
        return E_UNEXPECTED;
    }
    return SHStrDupW(_pszUserSid, ppszSid);
    OMNI_GUARD_END
}
