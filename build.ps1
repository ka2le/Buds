param([switch]$SkipTests)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if (-not $env:JAVA_HOME) { $env:JAVA_HOME = 'E:/Codex/BedtimePlayer/.tools/jdk/jdk-21.0.12.1+1' }
    if (-not $env:GRADLE_USER_HOME -and (Test-Path 'E:/Codex/BedtimePlayer/.tools/gradle-home')) { $env:GRADLE_USER_HOME = 'E:/Codex/BedtimePlayer/.tools/gradle-home' }
    if (-not (Test-Path '.signing/debug.keystore')) {
        New-Item -ItemType Directory -Force '.signing' | Out-Null
        & "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -keystore .signing/debug.keystore -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Podcasts Development,O=Kalle,C=HU'
        if ($LASTEXITCODE -ne 0) { throw 'Could not create development signing key.' }
    }
    [string[]]$tasks = if ($SkipTests) { @('assembleDebug', 'assembleRelease') } else { @('testDebugUnitTest', 'assembleDebug', 'assembleRelease') }
    & ./gradlew.bat --no-daemon --max-workers=2 '-Djava.net.preferIPv4Stack=true' @tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Android build failed.' }
    New-Item -ItemType Directory -Force dist | Out-Null
    Copy-Item app/build/outputs/apk/release/app-release.apk dist/Podcasts.apk -Force
    Write-Host "APK: $PSScriptRoot/dist/Podcasts.apk"
} finally { Pop-Location }

