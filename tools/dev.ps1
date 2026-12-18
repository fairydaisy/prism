# Jarvis Pocket - real device debug helper
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\dev.ps1 devices
#   ... dev.ps1 install    install newest APK and launch
#   ... dev.ps1 log        clear logcat then stream app logs (Ctrl+C to stop)
#   ... dev.ps1 crash      dump last crash buffer
#   ... dev.ps1 shot       screenshot to dist\shot.png
#   ... dev.ps1 restart    force-stop + relaunch
#   ... dev.ps1 clear      wipe app data (removes saved API key!)
#   ... dev.ps1 wifi -ip 192.168.1.20   wireless debug (same LAN, first run over USB)

param(
    [ValidateSet("devices", "install", "log", "crash", "shot", "restart", "clear", "wifi", "uninstall")]
    [string]$cmd = "install",
    [string]$ip = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$adb = Join-Path $root "toolchain\android-sdk\platform-tools\adb.exe"
$pkg = "com.jarvis.pocket"
$activity = "$pkg/.ui.MainActivity"

if (-not (Test-Path $adb)) { throw "adb not found: $adb" }

function Get-Online {
    $lines = & $adb devices | Select-Object -Skip 1
    return @($lines | Where-Object { $_ -match "device$" })
}

function Require-Device {
    $d = Get-Online
    if ($d.Count -eq 0) {
        Write-Host "No device online. Check:" -ForegroundColor Yellow
        Write-Host "  1) USB cable in data mode (not 'charge only')"
        Write-Host "  2) Settings > Developer options > USB debugging ON"
        Write-Host "  3) Accept the 'Allow USB debugging?' popup on the phone"
        Write-Host "  4) Windows driver: install the vendor USB driver if 'adb devices' stays empty"
        exit 1
    }
}

switch ($cmd) {
    "devices" {
        & $adb devices -l
    }
    "install" {
        Require-Device
        $apk = Get-ChildItem (Join-Path $root "dist\*.apk") | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if (-not $apk) { throw "no apk in dist\, run tools\build.ps1 first" }
        Write-Host ("installing " + $apk.Name + " ...")
        & $adb install -r $apk.FullName
        & $adb shell am start -n $activity
    }
    "restart" {
        Require-Device
        & $adb shell am force-stop $pkg
        Start-Sleep -Milliseconds 500
        & $adb shell am start -n $activity
    }
    "log" {
        Require-Device
        & $adb logcat -c
        Write-Host "streaming logs, tag=Jarvis. Ctrl+C to stop." -ForegroundColor Cyan
        & $adb logcat -v time "Jarvis:V" "AndroidRuntime:E" "*:S"
    }
    "crash" {
        Require-Device
        & $adb logcat -b crash -d -t 200
    }
    "shot" {
        Require-Device
        $out = Join-Path $root "dist\shot.png"
        & $adb exec-out screencap -p > $out
        Write-Host "saved: $out"
    }
    "clear" {
        Require-Device
        Write-Host "wiping app data (saved API key will be lost)" -ForegroundColor Yellow
        & $adb shell pm clear $pkg
    }
    "uninstall" {
        Require-Device
        & $adb uninstall $pkg
    }
    "wifi" {
        Require-Device
        if (-not $ip) { throw "add -ip <phone-lan-ip>, e.g. -ip 192.168.1.20" }
        & $adb tcpip 5555
        Start-Sleep -Seconds 1
        & $adb connect "${ip}:5555"
        Write-Host "now unplug USB; run: $adb devices" -ForegroundColor Green
    }
}
