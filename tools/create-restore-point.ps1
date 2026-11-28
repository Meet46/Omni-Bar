#Requires -Version 5.1
#Requires -RunAsAdministrator
<#
.SYNOPSIS
    Creates the "Before Omni-Bar unlock" restore point (pc unlock).

.DESCRIPTION
    Run in an ADMIN Windows PowerShell (not PowerShell 7: it has no Checkpoint-Computer):
        powershell -ExecutionPolicy Bypass -File tools\create-restore-point.ps1

    Windows makes at most one restore point every 24 hours unless told otherwise. For this
    one call the script lifts that limit (SystemRestorePointCreationFrequency = 0) and puts
    the previous setting back afterwards. It then checks that the restore point exists.
    Nothing else on the laptop is changed.
#>

$ErrorActionPreference = 'Stop'
$description = 'Before Omni-Bar unlock'
$srKey = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\SystemRestore'
$frequencyName = 'SystemRestorePointCreationFrequency'

if ($PSVersionTable.PSEdition -ne 'Desktop') {
    Write-Host 'Run this in Windows PowerShell (powershell.exe), not PowerShell 7 (pwsh).' -ForegroundColor Red
    exit 1
}

# Remember the 24-hour limit setting as it is now (usually not set at all).
$previous = (Get-ItemProperty -Path $srKey -Name $frequencyName -ErrorAction SilentlyContinue).$frequencyName

$failure = $null
try {
    Set-ItemProperty -Path $srKey -Name $frequencyName -Value 0 -Type DWord
    Write-Host "Creating restore point '$description' (this can take a minute)..."
    Checkpoint-Computer -Description $description -RestorePointType MODIFY_SETTINGS
} catch {
    $failure = $_.Exception.Message
} finally {
    # Put the 24-hour limit back exactly as it was.
    if ($null -eq $previous) {
        Remove-ItemProperty -Path $srKey -Name $frequencyName -ErrorAction SilentlyContinue
    } else {
        Set-ItemProperty -Path $srKey -Name $frequencyName -Value $previous -Type DWord
    }
}
if ($failure) {
    Write-Host "Could not create the restore point: $failure" -ForegroundColor Red
    Write-Host 'Is System Protection on for C:? (Create a restore point > Configure > Turn on system protection)'
    exit 1
}

$points = @(Get-ComputerRestorePoint | Where-Object { $_.Description -eq $description })
if ($points.Count -eq 0) {
    Write-Host "No restore point named '$description' was found. Nothing was created." -ForegroundColor Red
    exit 1
}

$points | Select-Object SequenceNumber, @{ Name = 'Created'; Expression = { $_.ConvertToDateTime($_.CreationTime) } }, Description |
    Format-Table -AutoSize
Write-Host "OK: restore point '$description' exists." -ForegroundColor Green
