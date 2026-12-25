# Sets up everything needed to build and debug Ondi on Windows. Safe to run again at any time.
# Installs nothing without asking, and changes no system-wide settings.

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
Set-Location -LiteralPath $root
$logDir = Join-Path $root 'build-logs'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$log = Join-Path $logDir 'latest.txt'
Set-Content -LiteralPath $log -Value ("Ondi setup " + (Get-Date -Format s)) -Encoding UTF8

function Say([string]$text, [string]$color = 'Gray') {
    Write-Host $text -ForegroundColor $color
    Add-Content -LiteralPath $log -Value $text -Encoding UTF8
}
function Step([string]$text) { Say ''; Say "== $text" 'Cyan' }

function Find-Studio {
    $places = @(
        (Join-Path $env:ProgramFiles 'Android\Android Studio'),
        (Join-Path $env:LOCALAPPDATA 'Programs\Android Studio')
    )
    foreach ($p in $places) {
        if (Test-Path -LiteralPath (Join-Path $p 'bin\studio64.exe')) { return $p }
    }
    return $null
}

function Find-Sdk {
    $places = @($env:ANDROID_HOME, (Join-Path $env:LOCALAPPDATA 'Android\Sdk'))
    foreach ($p in $places) {
        if ($p -and (Test-Path -LiteralPath (Join-Path $p 'platform-tools\adb.exe'))) { return $p }
    }
    return $null
}

# Runs Gradle, showing output and saving it to the log. Returns the exit code.
function Invoke-Gradle([string[]]$tasks) {
    $line = '.\gradlew.bat --console=plain --stacktrace ' + ($tasks -join ' ') + ' 2>&1'
    Say "> $line"
    & cmd.exe /d /c $line | ForEach-Object {
        Write-Host $_
        Add-Content -LiteralPath $log -Value ([string]$_) -Encoding UTF8
    }
    return $LASTEXITCODE
}

try {
    Step 'Disk space'
    $free = [math]::Round((Get-PSDrive -Name $env:SystemDrive.TrimEnd(':')).Free / 1GB, 1)
    Say "$free GB free on $env:SystemDrive"
    if ($free -lt 15) { Say 'Android Studio, the SDK and build files need about 15 GB. Free some space first if you can.' 'Yellow' }

    Step 'Android Studio'
    $studio = Find-Studio
    if (-not $studio) {
        if (-not (Get-Command winget -ErrorAction SilentlyContinue)) {
            throw 'winget is not available. Install Android Studio from https://developer.android.com/studio, then run this again.'
        }
        Say 'Not installed. winget will download it now (over 1 GB). Windows may ask for permission.'
        & winget install --exact --id Google.AndroidStudio --source winget
        $studio = Find-Studio
        if (-not $studio) { throw 'Android Studio was not found after installing. If the installer is still open, finish it, then run this again.' }
    }
    Say "Found: $studio"
    $info = Join-Path $studio 'product-info.json'
    if (Test-Path -LiteralPath $info) {
        $json = Get-Content -LiteralPath $info -Raw | ConvertFrom-Json
        Say "Version: $($json.version) $($json.dataDirectoryName)"
        if ($json.dataDirectoryName -match '(\d{4})\.(\d+)\.(\d+)') {
            if ([version]$Matches[0] -lt [version]'2026.2.2') {
                Say 'This project needs Android Studio 2026.2.2 or newer. Use Help > Check for Updates.' 'Yellow'
            }
        }
    }

    Step 'Android SDK'
    $sdk = Find-Sdk
    if (-not $sdk) {
        Say 'Opening Android Studio for its first-run setup.' 'Yellow'
        Say 'Choose Standard, read and accept the licences, and let it finish downloading.' 'Yellow'
        Start-Process -FilePath (Join-Path $studio 'bin\studio64.exe')
        while (-not $sdk) {
            $answer = Read-Host 'Press Enter here when the download has finished, or type Q to stop'
            if ($answer -eq 'q') { throw 'Stopped before the SDK was ready. Run this again to continue.' }
            $sdk = Find-Sdk
            if (-not $sdk) { Say 'No SDK found yet.' 'Yellow' }
        }
    }
    Say "Found: $sdk"
    if (-not (Test-Path -LiteralPath (Join-Path $sdk 'licenses\android-sdk-license'))) {
        Say 'SDK licence not accepted yet. If the build stops on licences: Android Studio > SDK Manager > SDK Platforms > Android 17 > Apply.' 'Yellow'
    }

    Step 'Project settings'
    $java = Join-Path $studio 'jbr'
    if (-not (Test-Path -LiteralPath (Join-Path $java 'bin\java.exe'))) { throw "Android Studio's bundled Java was not found at $java" }
    $env:JAVA_HOME = $java
    $env:ANDROID_HOME = $sdk
    # Only for this window; nothing is written to your system environment.
    # .properties files need backslashes and the drive colon escaped.
    $escaped = $sdk.Replace('\', '\\').Replace(':', '\:')
    [IO.File]::WriteAllText((Join-Path $root 'local.properties'), "sdk.dir=$escaped`n", (New-Object Text.UTF8Encoding($false)))
    Say 'Wrote local.properties'

    Step 'Core tests'
    $code = Invoke-Gradle @(':domain:test')
    if ($code -ne 0) { throw "Core tests failed (exit $code)" }

    Step 'App build (the first one is slow because it downloads the libraries)'
    $code = Invoke-Gradle @(':app:assembleDebug')
    if ($code -ne 0) { throw "App build failed (exit $code)" }

    Step 'Translation and database tests'
    $code = Invoke-Gradle @(':app:testDebugUnitTest', ':data:testDebugUnitTest')
    if ($code -ne 0) { Say "These tests failed (exit $code). The app itself did build." 'Yellow' }

    Step 'Phone'
    $adb = Join-Path $sdk 'platform-tools\adb.exe'
    $devices = @(& $adb devices | Where-Object { $_ -match '\tdevice$' })
    if ($devices.Count -eq 0) {
        Say 'No phone ready. Turn on USB debugging, plug it in, tap Allow, then press Run in Android Studio.'
    } else {
        # The count only: serial numbers stay out of the log.
        Say "$($devices.Count) device(s) ready. Press Run or Debug in Android Studio."
    }

    Say ''
    Say 'RESULT: OK' 'Green'
    Say 'APK: app\build\outputs\apk\debug\app-debug.apk'
    Say 'In Android Studio choose Open and pick this folder.'
    Say 'For the small version of the app: Build > Select Build Variant > app: release, then Run.'
} catch {
    Say ''
    Say "RESULT: FAILED - $($_.Exception.Message)" 'Red'
    Say 'Full log: build-logs\latest.txt'
}
