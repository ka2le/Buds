param([Parameter(Mandatory=$true)][string]$DeviceId)
$ErrorActionPreference = 'Stop'
$adb = 'C:/Users/kallek/AppData/Local/Android/Sdk/platform-tools/adb.exe'
$apk = Join-Path $PSScriptRoot 'dist/Podcasts.apk'
if (-not (Test-Path $apk)) { throw 'Run ./build.ps1 first.' }
& $adb -s $DeviceId get-state
if ($LASTEXITCODE -ne 0) { throw "Android device '$DeviceId' is not available." }
& $adb -s $DeviceId install -r $apk
if ($LASTEXITCODE -ne 0) { throw 'Installation failed.' }
& $adb -s $DeviceId shell am start -n dev.kalle.podcasts/.MainActivity
