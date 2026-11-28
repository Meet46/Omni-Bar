#Requires -Version 5.1
#Requires -RunAsAdministrator
<#
.SYNOPSIS
    Installs the Omni-Bar Unlock login plugin (pc unlock). Safe to run again.

    In an ADMIN Windows PowerShell, from the project folder:
        powershell -ExecutionPolicy Bypass -File tools\install.ps1

    1. Copies windows\bin\OmniUnlockProvider.dll to C:\Program Files\OmniBar\
    2. Registers its COM class:  HKLM\SOFTWARE\Classes\CLSID\{D56FA9F1-8595-4958-A84C-52CDE343A6D3}
    3. Registers it as a credential provider:
       HKLM\SOFTWARE\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\{D56FA9F1-...}

    It never touches the stored password (that's OmniUnlockSetup.exe) or other sign-in options.
    Undo: tools\uninstall.ps1, or the README: PC Unlock, If something goes wrong.
#>

$ErrorActionPreference = 'Stop'
$clsid = '{D56FA9F1-8595-4958-A84C-52CDE343A6D3}'
$name = 'OmniUnlockProvider'
$root = Split-Path $PSScriptRoot -Parent
$source = Join-Path $root 'windows\bin\OmniUnlockProvider.dll'
$targetDir = Join-Path $env:ProgramFiles 'OmniBar'
$target = Join-Path $targetDir 'OmniUnlockProvider.dll'
$classKey = "HKLM:\SOFTWARE\Classes\CLSID\$clsid"
$providerKey = "HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\$clsid"

if (-not (Test-Path -LiteralPath $source)) {
    Write-Host "Not built yet: run tools\build-unlock.ps1 first." -ForegroundColor Red
    exit 1
}

function Set-KeyValue([string]$Path, [string]$Name, [string]$Value) {
    if (-not (Test-Path -LiteralPath $Path)) {
        New-Item -Path $Path | Out-Null
    }
    Set-ItemProperty -LiteralPath $Path -Name $Name -Value $Value
}

try {
    New-Item -ItemType Directory -Path $targetDir -Force | Out-Null
    Copy-Item -LiteralPath $source -Destination $target -Force
} catch {
    Write-Host "Couldn't copy the DLL: $($_.Exception.Message)" -ForegroundColor Red
    Write-Host 'If it is in use, restart the laptop and run this again.'
    exit 1
}

Set-KeyValue $classKey '(default)' $name
Set-KeyValue "$classKey\InprocServer32" '(default)' $target
Set-KeyValue "$classKey\InprocServer32" 'ThreadingModel' 'Apartment'
Set-KeyValue $providerKey '(default)' $name

Write-Host "Installed: $target" -ForegroundColor Green
Write-Host "Registered credential provider $clsid."
$disabled = (Get-ItemProperty -LiteralPath 'HKLM:\SOFTWARE\OmniBar\Unlock' -Name Disabled -ErrorAction SilentlyContinue).Disabled
if ($disabled) {
    Write-Host 'Note: the kill switch is ON (Disabled = 1), so the tile stays hidden.' -ForegroundColor Yellow
}
Write-Host 'Lock with Win+L to see it. To undo: tools\uninstall.ps1 (or the README: PC Unlock, If something goes wrong).'
