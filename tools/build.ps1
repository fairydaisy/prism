# Build the debug + release APKs.
# NOTE: the project path contains non-ASCII characters; AGP only warns when
# android.overridePathCheck=true is set in gradle.properties, and the build works.
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File tools\build.ps1 [gradleTasks...]
param([string[]]$Tasks = @("assembleDebug", "assembleRelease"))

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$tc = Join-Path $root 'toolchain'

$env:JAVA_HOME = Join-Path $tc 'jdk17'
$env:ANDROID_HOME = Join-Path $tc 'android-sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_USER_HOME = Join-Path $tc '.android'
$env:GRADLE_USER_HOME = Join-Path $root '.gradle'
$tmpDir = Join-Path $root 'tmp'
if (-not (Test-Path $tmpDir)) { New-Item -ItemType Directory -Path $tmpDir | Out-Null }
$env:TEMP = $tmpDir
$env:TMP = $tmpDir
$env:GRADLE_OPTS = "-Djava.io.tmpdir=$tmpDir"
$env:PATH = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:PATH"

Set-Location (Join-Path $root 'app')
& (Join-Path $tc 'gradle-8.9\bin\gradle.bat') @Tasks --no-daemon --console=plain
$code = $LASTEXITCODE

function Copy-Apk([string[]]$candidates, [string]$destPath) {
    foreach ($src in $candidates) {
        if (Test-Path $src) {
            Copy-Item $src $destPath -Force
            Write-Host ("copied -> {0}  ({1:N1} MB)" -f $destPath, ((Get-Item $destPath).Length / 1MB))
            return
        }
    }
}

# 构建成功后且包含 assemble 任务时再同步产物到 dist
if ($code -eq 0 -and ($Tasks -match '^assemble')) {
    $dist = Join-Path $root 'dist'
    if (-not (Test-Path $dist)) { New-Item -ItemType Directory -Path $dist | Out-Null }
    $ver = (Select-String -Path (Join-Path $root 'app\app\build.gradle.kts') -Pattern 'versionName\s*=\s*"([^"]+)"').Matches[0].Groups[1].Value

    $dbgDir = Join-Path $root 'app\app\build\outputs\apk\debug'
    Copy-Apk @((Join-Path $dbgDir 'app-universal-debug.apk'), (Join-Path $dbgDir 'app-debug.apk')) (Join-Path $dist ("jarvis-pocket-{0}-debug.apk" -f $ver))
    Copy-Apk @((Join-Path $dbgDir 'app-arm64-v8a-debug.apk')) (Join-Path $dist ("jarvis-pocket-{0}-arm64-debug.apk" -f $ver))

    $relDir = Join-Path $root 'app\app\build\outputs\apk\release'
    Copy-Apk @((Join-Path $relDir 'app-arm64-v8a-release.apk')) (Join-Path $dist ("jarvis-pocket-{0}-arm64-release.apk" -f $ver))
    Copy-Apk @((Join-Path $relDir 'app-universal-release.apk'), (Join-Path $relDir 'app-release.apk')) (Join-Path $dist ("jarvis-pocket-{0}-release.apk" -f $ver))
}
exit $code
