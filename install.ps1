param([Parameter(Mandatory=$true)][string]$DeviceId)
$ErrorActionPreference = 'Stop'
$adbCommand = Get-Command adb -ErrorAction SilentlyContinue
$sdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } elseif ($env:LOCALAPPDATA) { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
$adb = if ($adbCommand) { $adbCommand.Source } elseif ($sdkRoot) { Join-Path $sdkRoot 'platform-tools/adb' }
if (-not $adb -or (-not (Test-Path $adb) -and -not (Test-Path "$adb.exe"))) { throw 'Add adb to PATH or set ANDROID_HOME to your Android SDK.' }
$apk = Join-Path $PSScriptRoot 'dist/Buds.apk'
if (-not (Test-Path $apk)) { throw 'Run ./build.ps1 first.' }
& $adb -s $DeviceId get-state
if ($LASTEXITCODE -ne 0) { throw "Android device '$DeviceId' is not available." }
& $adb -s $DeviceId install -r $apk
if ($LASTEXITCODE -ne 0) { throw 'Installation failed.' }
& $adb -s $DeviceId shell am start -n dev.kalle.podcasts/.MainActivity
