$ErrorActionPreference = 'Stop'
$root = 'E:/Codex/Podcast app/verification/web-parity'
$sdk = 'C:/Users/kallek/AppData/Local/Android/Sdk'
$lease = $null
$emulator = $null
try {
    try { $lease = [IO.File]::Open('E:/Codex/App UI Reference/.emulator-capture.lock', 'OpenOrCreate', 'ReadWrite', 'None') }
    catch [IO.IOException] { Write-Output 'CAPTURE_BUSY'; exit 75 }
    $env:ANDROID_AVD_HOME = "$root/avd"
    $env:ANDROID_USER_HOME = "$root/android-user"
    New-Item -ItemType Directory -Force $env:ANDROID_USER_HOME | Out-Null
    $stop = [Threading.EventWaitHandle]::new($false, [Threading.EventResetMode]::ManualReset, 'Local\BudsWebParityCaptureStop')
    $emulator = Start-Process "$sdk/emulator/emulator.exe" -ArgumentList '-avd BudsWebParity -port 5586 -no-window -no-audio -no-snapshot -gpu swiftshader -memory 2048 -cores 2 -no-boot-anim' -WindowStyle Hidden -PassThru -RedirectStandardOutput "$root/emulator.log" -RedirectStandardError "$root/emulator-error.log"
    Write-Output "CAPTURE_LEASE_ACQUIRED emulator-5586 PID=$($emulator.Id)"
    $stop.WaitOne(3600000) | Out-Null
} finally {
    if ($emulator) {
        & "$sdk/platform-tools/adb.exe" -s emulator-5586 emu kill
        if (!$emulator.WaitForExit(20000)) { Stop-Process -Id $emulator.Id -ErrorAction SilentlyContinue }
    }
    if ($lease) { $lease.Dispose(); Write-Output 'CAPTURE_LEASE_RELEASED' }
}
