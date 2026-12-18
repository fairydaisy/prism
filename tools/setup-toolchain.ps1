# 解压工具链并安装 Android SDK 组件（幂等，可重复运行）
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$root = Split-Path -Parent $PSScriptRoot
$dl = Join-Path $root 'toolchain\_downloads'
$tc = Join-Path $root 'toolchain'

function Unzip($zip, $dest) {
    New-Item -ItemType Directory -Force -Path $dest | Out-Null
    [System.IO.Compression.ZipFile]::ExtractToDirectory($zip, $dest)
}

# ---------- 1. JDK 17 ----------
if (-not (Test-Path "$tc\jdk17\bin\javac.exe")) {
    Write-Host "[1/4] 解压 JDK ..."
    $tmp = "$tc\_jdk_tmp"
    if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
    Unzip "$dl\jdk17.zip" $tmp
    $inner = Get-ChildItem $tmp -Directory | Where-Object { Test-Path "$($_.FullName)\bin\javac.exe" } | Select-Object -First 1
    if (-not $inner) { throw "JDK 解压后找不到 javac" }
    if (Test-Path "$tc\jdk17") { Remove-Item -Recurse -Force "$tc\jdk17" }
    Move-Item $inner.FullName "$tc\jdk17"
    Remove-Item -Recurse -Force $tmp
}
$env:JAVA_HOME = "$tc\jdk17"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
Write-Host ("JDK: " + (& "$env:JAVA_HOME\bin\javac.exe" -version 2>&1))

# ---------- 2. Android cmdline-tools ----------
$sdk = "$tc\android-sdk"
$sdkmanager = "$sdk\cmdline-tools\latest\bin\sdkmanager.bat"
if (-not (Test-Path $sdkmanager)) {
    Write-Host "[2/4] 解压 cmdline-tools ..."
    $tmp = "$tc\_cmd_tmp"
    if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
    Unzip "$dl\cmdline-tools.zip" $tmp
    New-Item -ItemType Directory -Force -Path "$sdk\cmdline-tools" | Out-Null
    if (Test-Path "$sdk\cmdline-tools\latest") { Remove-Item -Recurse -Force "$sdk\cmdline-tools\latest" }
    Move-Item "$tmp\cmdline-tools" "$sdk\cmdline-tools\latest"
    Remove-Item -Recurse -Force $tmp
}

# ---------- 3. Gradle ----------
if (-not (Test-Path "$tc\gradle-8.9\bin\gradle.bat")) {
    Write-Host "[3/4] 解压 Gradle ..."
    Unzip "$dl\gradle-8.9-bin.zip" $tc
}

# ---------- 4. SDK 组件 ----------
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
# 沙箱只允许写工作区：把 sdkmanager 的缓存/配置也从 %USERPROFILE%\.android 挪进来
$env:ANDROID_USER_HOME = Join-Path $tc '.android'
$env:ANDROID_SDK_HOME = Join-Path $tc '.android'
New-Item -ItemType Directory -Force -Path $env:ANDROID_USER_HOME | Out-Null
$need = @("platforms\android-35", "build-tools\35.0.0", "platform-tools")
$installed = @($need | Where-Object { Test-Path (Join-Path $sdk $_) })
if ($installed.Count -lt $need.Count) {
    Write-Host "[4/4] 安装 SDK 组件（约 200MB，耐心等）..."
    $yes = ("y`n" * 40)
    $yes | & $sdkmanager --sdk_root=$sdk --licenses 2>&1 | Select-Object -Last 3
    & $sdkmanager --sdk_root=$sdk "platform-tools" "platforms;android-35" "build-tools;35.0.0" 2>&1 | Select-Object -Last 15
}

Write-Host "`n=== 完成 ==="
Write-Host "JAVA_HOME    = $env:JAVA_HOME"
Write-Host "ANDROID_HOME = $env:ANDROID_HOME"
Write-Host "GRADLE       = $tc\gradle-8.9\bin\gradle.bat"
