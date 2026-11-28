<#
.SYNOPSIS
    Builds Omni-Bar Unlock (pc unlock): the credential provider DLL and the setup tool.
    x64 Release. No admin needed.

    powershell -ExecutionPolicy Bypass -File tools\build-unlock.ps1

    Output:
      windows\bin\OmniUnlockProvider.dll   (installed by tools\install.ps1)
      tools\OmniUnlockSetup.exe
    Then runs windows\bin\UnlockVerifyTest.exe (the plugin's request check); a failure stops here.
#>

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent

$vswhere = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
if (-not (Test-Path $vswhere)) {
    Write-Host 'Visual Studio Installer not found. Install Visual Studio with "Desktop development with C++".' -ForegroundColor Red
    exit 1
}
$msbuild = & $vswhere -latest -products * -requires Microsoft.Component.MSBuild Microsoft.VisualStudio.Component.VC.Tools.x86.x64 `
    -find 'MSBuild\**\Bin\amd64\MSBuild.exe' | Select-Object -First 1
if (-not $msbuild) {
    Write-Host 'MSBuild with the C++ tools not found. Install the "Desktop development with C++" workload.' -ForegroundColor Red
    exit 1
}

foreach ($project in 'windows\provider\OmniUnlockProvider.vcxproj', 'windows\setup\OmniUnlockSetup.vcxproj', 'windows\tests\UnlockVerifyTest.vcxproj') {
    Write-Host "Building $project ..."
    & $msbuild (Join-Path $root $project) /nologo /verbosity:minimal /p:Configuration=Release /p:Platform=x64
    if ($LASTEXITCODE -ne 0) {
        Write-Host "Build failed: $project" -ForegroundColor Red
        exit $LASTEXITCODE
    }
}

Write-Host 'Running the request-check test ...'
& (Join-Path $root 'windows\bin\UnlockVerifyTest.exe')
if ($LASTEXITCODE -ne 0) {
    Write-Host 'The request-check test failed.' -ForegroundColor Red
    exit $LASTEXITCODE
}

Write-Host ''
Write-Host 'Built:' -ForegroundColor Green
Get-Item (Join-Path $root 'windows\bin\OmniUnlockProvider.dll'), (Join-Path $root 'tools\OmniUnlockSetup.exe') |
    Select-Object FullName, Length, LastWriteTime | Format-Table -AutoSize
