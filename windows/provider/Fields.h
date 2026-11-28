// Omni-Bar Unlock: the fields of its one tile (after Microsoft's SampleV2CredentialProvider,
// MIT, see THIRD-PARTY-NOTICES.txt). No password box: the stored password is used.
#pragma once

#include "helpers.h"
#include <shlguid.h>  // CPFG_CREDENTIAL_PROVIDER_LOGO / _LABEL

enum OMNI_FIELD_ID
{
    OFI_TILEIMAGE     = 0,  // icon in "Sign-in options"
    OFI_LABEL         = 1,  // its tooltip
    OFI_LARGE_TEXT    = 2,  // "Omni-Bar Unlock"
    OFI_HINT          = 3,  // one line under it; the submit arrow sits next to it
    OFI_SUBMIT_BUTTON = 4,
    OFI_NUM_FIELDS    = 5,  // keep last
};

struct FIELD_STATE_PAIR
{
    CREDENTIAL_PROVIDER_FIELD_STATE cpfs;
    CREDENTIAL_PROVIDER_FIELD_INTERACTIVE_STATE cpfis;
};

static const FIELD_STATE_PAIR s_rgFieldStatePairs[] =
{
    { CPFS_DISPLAY_IN_BOTH,          CPFIS_NONE },  // OFI_TILEIMAGE
    { CPFS_HIDDEN,                   CPFIS_NONE },  // OFI_LABEL
    { CPFS_DISPLAY_IN_BOTH,          CPFIS_NONE },  // OFI_LARGE_TEXT
    { CPFS_DISPLAY_IN_SELECTED_TILE, CPFIS_NONE },  // OFI_HINT
    { CPFS_DISPLAY_IN_SELECTED_TILE, CPFIS_NONE },  // OFI_SUBMIT_BUTTON
};

// The third member is the field's name, not its value.
static const CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR s_rgCredProvFieldDescriptors[] =
{
    { OFI_TILEIMAGE,     CPFT_TILE_IMAGE,    const_cast<PWSTR>(L"Image"),           CPFG_CREDENTIAL_PROVIDER_LOGO },
    { OFI_LABEL,         CPFT_SMALL_TEXT,    const_cast<PWSTR>(L"Tooltip"),         CPFG_CREDENTIAL_PROVIDER_LABEL },
    { OFI_LARGE_TEXT,    CPFT_LARGE_TEXT,    const_cast<PWSTR>(L"Omni-Bar Unlock") },
    { OFI_HINT,          CPFT_SMALL_TEXT,    const_cast<PWSTR>(L"Hint") },
    { OFI_SUBMIT_BUTTON, CPFT_SUBMIT_BUTTON, const_cast<PWSTR>(L"Submit") },
};

static_assert(ARRAYSIZE(s_rgFieldStatePairs) == OFI_NUM_FIELDS, "one state per field");
static_assert(ARRAYSIZE(s_rgCredProvFieldDescriptors) == OFI_NUM_FIELDS, "one descriptor per field");
