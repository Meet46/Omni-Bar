// Omni-Bar Unlock: standard DLL exports and the class factory (after Microsoft's
// SampleV2CredentialProvider, MIT, see THIRD-PARTY-NOTICES.txt).

#include <windows.h>
#include <unknwn.h>
#include <new>

#include "Dll.h"
#include "helpers.h"
#include "OmniUnlockShared.h"

static long g_cRef = 0;     // global dll reference count
HINSTANCE g_hinst = nullptr;

extern HRESULT COmniProvider_CreateInstance(_In_ REFIID riid, _COM_Outptr_ void **ppv);

class CClassFactory : public IClassFactory
{
public:
    CClassFactory() : _cRef(1)
    {
    }

    // IUnknown
    IFACEMETHODIMP QueryInterface(_In_ REFIID riid, _COM_Outptr_ void **ppv)
    {
        static const QITAB qit[] =
        {
            QITABENT(CClassFactory, IClassFactory),
            { 0 },
        };
        return QISearch(this, qit, riid, ppv);
    }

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

    // IClassFactory
    IFACEMETHODIMP CreateInstance(_In_opt_ IUnknown *pUnkOuter, _In_ REFIID riid, _COM_Outptr_ void **ppv)
    {
        if (!ppv)
        {
            return E_POINTER;
        }
        *ppv = nullptr;
        if (pUnkOuter)
        {
            return CLASS_E_NOAGGREGATION;
        }
        try
        {
            return COmniProvider_CreateInstance(riid, ppv);
        }
        catch (...)
        {
            *ppv = nullptr;
            return E_FAIL;
        }
    }

    IFACEMETHODIMP LockServer(_In_ BOOL bLock)
    {
        if (bLock)
        {
            DllAddRef();
        }
        else
        {
            DllRelease();
        }
        return S_OK;
    }

private:
    ~CClassFactory()
    {
    }
    long _cRef;
};

void DllAddRef()
{
    InterlockedIncrement(&g_cRef);
}

void DllRelease()
{
    InterlockedDecrement(&g_cRef);
}

__control_entrypoint(DllExport)
STDAPI DllCanUnloadNow(void)
{
    return (g_cRef > 0) ? S_FALSE : S_OK;
}

_Check_return_
STDAPI DllGetClassObject(_In_ REFCLSID rclsid, _In_ REFIID riid, _Outptr_ LPVOID FAR *ppv)
{
    if (!ppv)
    {
        return E_POINTER;
    }
    *ppv = nullptr;
    if (rclsid != CLSID_OmniUnlockProvider)
    {
        return CLASS_E_CLASSNOTAVAILABLE;
    }
    try
    {
        CClassFactory *pcf = new (std::nothrow) CClassFactory();
        if (!pcf)
        {
            return E_OUTOFMEMORY;
        }
        HRESULT hr = pcf->QueryInterface(riid, ppv);
        pcf->Release();
        return hr;
    }
    catch (...)
    {
        *ppv = nullptr;
        return E_FAIL;
    }
}

STDAPI_(BOOL) DllMain(_In_ HINSTANCE hinstDll, _In_ DWORD dwReason, _In_opt_ void *)
{
    if (dwReason == DLL_PROCESS_ATTACH)
    {
        g_hinst = hinstDll;
        DisableThreadLibraryCalls(hinstDll);
    }
    return TRUE;
}
