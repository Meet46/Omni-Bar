//
// Trimmed from Microsoft's SampleV2CredentialProvider (MIT, see THIRD-PARTY-NOTICES.txt).
// Copyright (c) Microsoft Corporation. All rights reserved.
//
// Helper functions for copying parameters and packaging the buffer for GetSerialization.
// Only the functions Omni-Bar Unlock uses are kept.

#pragma once

#include <windows.h>

#pragma warning(push)
#pragma warning(disable: 28251)
#include <credentialprovider.h>
#include <ntsecapi.h>
#pragma warning(pop)

#define SECURITY_WIN32
#include <security.h>
#include <intsafe.h>

#include <strsafe.h>

#pragma warning(push)
#pragma warning(disable: 4995)
#include <shlwapi.h>
#pragma warning(pop)

#pragma warning(push)
#pragma warning(disable: 28301)
#include <wincred.h>
#pragma warning(pop)

// Makes a copy of a field descriptor using CoTaskMemAlloc.
HRESULT FieldDescriptorCoAllocCopy(
    _In_ const CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR &rcpfd,
    _Outptr_result_nullonfailure_ CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR **ppcpfd
    );

// Makes a copy of a field descriptor (its label with CoTaskMemAlloc).
HRESULT FieldDescriptorCopy(
    _In_ const CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR &rcpfd,
    _Out_ CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR *pcpfd
    );

// Initializes a KERB_INTERACTIVE_UNLOCK_LOGON with weak references to the provided credentials.
HRESULT KerbInteractiveUnlockLogonInit(
    _In_ PWSTR pwzDomain,
    _In_ PWSTR pwzUsername,
    _In_ PWSTR pwzPassword,
    _In_ CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus,
    _Out_ KERB_INTERACTIVE_UNLOCK_LOGON *pkiul
    );

// Packages the credentials into the buffer that the system expects.
HRESULT KerbInteractiveUnlockLogonPack(
    _In_ const KERB_INTERACTIVE_UNLOCK_LOGON &rkiulIn,
    _Outptr_result_bytebuffer_(*pcb) BYTE **prgb,
    _Out_ DWORD *pcb
    );

// Gets the authentication package that will be used for our logon attempt.
HRESULT RetrieveNegotiateAuthPackage(
    _Out_ ULONG *pulAuthPackage
    );

// Encrypts a password (if necessary) and copies it; if not, just copies it.
HRESULT ProtectIfNecessaryAndCopyPassword(
    _In_ PCWSTR pwzPassword,
    _In_ CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus,
    _Outptr_result_nullonfailure_ PWSTR *ppwzProtectedPassword
    );

// Splits "domain\username" into its two parts (CoTaskMemAlloc).
HRESULT SplitDomainAndUsername(
    _In_ PCWSTR pszQualifiedUserName,
    _Outptr_result_nullonfailure_ PWSTR *ppszDomain,
    _Outptr_result_nullonfailure_ PWSTR *ppszUsername
    );
