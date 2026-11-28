// Omni-Bar Unlock: a tiny event log for the login screen, %ProgramData%\OmniBar\OmniUnlock.log.
// Events only (never a password or key). Any failure to write is ignored; it never throws.
#pragma once

#include <windows.h>

void OmniLog(_In_z_ _Printf_format_string_ PCWSTR format, ...);
