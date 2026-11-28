// Omni-Bar Unlock: DLL reference counting (after Microsoft's SampleV2CredentialProvider, MIT).
#pragma once

#include <windows.h>

extern HINSTANCE g_hinst;

void DllAddRef();
void DllRelease();

// Wraps a COM method body so nothing can ever escape into LogonUI.
#define OMNI_GUARD_BEGIN try {
#define OMNI_GUARD_END   } catch (...) { return E_FAIL; }
