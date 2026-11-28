#Requires -Version 5.1
#Requires -RunAsAdministrator
<#
.SYNOPSIS
    Removes the Omni-Bar Unlock login plugin: the exact reverse of tools\install.ps1. Safe to
    run again.

    In an ADMIN Windows PowerShell, from the project folder:
        powershell -ExecutionPolicy Bypass -File tools\uninstall.ps1

    Then restart the laptop. The stored password is left alone; to delete it as well:
        tools\OmniUnlockSetup.exe --remove-credentials
#>

$ErrorActionPreference = 'Stop'
$clsid = '{D56FA9F1-8595-4958-A84C-52CDE343A6D3}'
$targetDir = Join-Path $env:ProgramFiles 'OmniBar'
$target = Join-Path $targetDir 'OmniUnlockProvider.dll'
$classKey = "HKLM:\SOFTWARE\Classes\CLSID\$clsid"
$providerKey = "HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\$clsid"

# The registration first: without it Windows never loads the DLL.
foreach ($key in $providerKey, $classKey) {
    if (Test-Path -LiteralPath $key) {
        Remove-Item -LiteralPath $key -Recurse -Force
        Write-Host "Removed $key"
    }
}

if (Test-Path -LiteralPath $target) {
    try {
        Remove-Item -LiteralPath $target -Force
        Write-Host "Deleted $target"
    } catch {
        Write-Host "The DLL is in use, so it stays until a restart (Windows no longer loads it): $target" -ForegroundColor Yellow
        Write-Host 'Run this again after restarting to delete it.'
    }
}
if ((Test-Path -LiteralPath $targetDir) -and -not (Get-ChildItem -LiteralPath $targetDir -Force)) {
    Remove-Item -LiteralPath $targetDir -Force
}

Write-Host 'Omni-Bar Unlock is uninstalled. Restart the laptop to finish.' -ForegroundColor Green
