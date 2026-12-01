param([switch]$SkipTests)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if (-not $env:JAVA_HOME) {
        $javaCommand = Get-Command java -ErrorAction SilentlyContinue
        if ($javaCommand) { $env:JAVA_HOME = Split-Path (Split-Path $javaCommand.Source) }
        elseif (Test-Path 'E:/Codex/BedtimePlayer/.tools/jdk/jdk-21.0.12.1+1') { $env:JAVA_HOME = 'E:/Codex/BedtimePlayer/.tools/jdk/jdk-21.0.12.1+1' }
        else { throw 'Set JAVA_HOME to a JDK 17 or newer, or add its bin directory to PATH.' }
    }
    if (-not $env:GRADLE_USER_HOME -and (Test-Path 'E:/Codex/BedtimePlayer/.tools/gradle-home')) { $env:GRADLE_USER_HOME = 'E:/Codex/BedtimePlayer/.tools/gradle-home' }
    if (-not (Test-Path '.signing/debug.keystore')) {
        New-Item -ItemType Directory -Force '.signing' | Out-Null
        & "$env:JAVA_HOME/bin/keytool" -genkeypair -keystore .signing/debug.keystore -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Buds Development'
        if ($LASTEXITCODE -ne 0) { throw 'Could not create development signing key.' }
    }
    [string[]]$tasks = if ($SkipTests) { @('assembleDebug', 'assembleRelease') } else { @('testDebugUnitTest', 'assembleDebug', 'assembleRelease') }
    & ./gradlew.bat --no-daemon --max-workers=2 '-Djava.net.preferIPv4Stack=true' @tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Android build failed.' }
    New-Item -ItemType Directory -Force dist | Out-Null
    Copy-Item app/build/outputs/apk/release/app-release.apk dist/Buds.apk -Force
    Write-Host "APK: $PSScriptRoot/dist/Buds.apk"
} finally { Pop-Location }

