---
name: android-device-verify
description: >-
  Runbook for installing, inspecting, screenshotting, and verifying 棱镜 Prism (Jarvis Pocket V2) APKs
  on a connected Android device via portable ADB under Windows PowerShell 5.1. Use this
  skill when deploying a build to a physical phone, capturing light/dark screenshots,
  dumping UI hierarchy, or checking logcat for crashes.
---

# Android Real-Device Verification (Windows PS 5.1 + Portable ADB)

## Prerequisites
- Always run ADB commands with `BypassSandbox: true` (USB daemon access) and set workspace temp dirs first:
  ```powershell
  $env:TEMP = 'c:\Users\86186\Desktop\deepseek工作区\贾维斯\tmp'
  $env:TMP = $env:TEMP
  $adb = 'c:\Users\86186\Desktop\deepseek工作区\贾维斯\toolchain\android-sdk\platform-tools\adb.exe'
  ```
- Confirm device connection: `& $adb devices`

## 1. Safe In-Place Install
- **Never uninstall or wipe app data** (preserves V1 `com.jarvis.pocket` and V2 `com.jarvis.pocket.v2` user keys/history).
- Install the **exact versioned** arm64 debug APK in-place (avoid `*` wildcard when multiple versions coexist in `dist\`):
  ```powershell
  & $adb install -r 'c:\Users\86186\Desktop\deepseek工作区\贾维斯\dist\jarvis-pocket-<versionName>-arm64-debug.apk'
  ```
- Optional one-time permission grant (enables auto-enabling Accessibility on app launch / Autopilot on vivo OriginOS):
  ```powershell
  & $adb shell pm grant com.jarvis.pocket.v2 android.permission.WRITE_SECURE_SETTINGS
  ```
- Do **not** launch non-exported services (such as `FloatingOrbService`) via `adb shell am startservice` (fails with `Requires permission not exported`). Launch `MainActivity` or toggle the orb inside the app UI instead.

## 2. Reliable Screenshot Capture (PS 5.1 Safe)
- **Never** pipe `adb exec-out screencap` in PowerShell 5.1 (corrupts PNG bytes).
- **Never** `adb pull` directly to `<Artifact Directory>` (fails with `No such file or directory`).
- Always stage through `/sdcard/` and workspace `tmp\`:
  ```powershell
  & $adb shell screencap -p /sdcard/v2_cap.png
  & $adb pull /sdcard/v2_cap.png 'c:\Users\86186\Desktop\deepseek工作区\贾维斯\tmp\v2_cap.png'
  & $adb shell rm /sdcard/v2_cap.png
  Copy-Item 'c:\Users\86186\Desktop\deepseek工作区\贾维斯\tmp\v2_cap.png' '<Artifact Directory>\v2_cap.png' -Force
  ```
- **Visual & privacy verification**: immediately inspect every captured PNG with `read_file` before referencing or embedding it. If the user switched to another app (e.g., WeChat), delete the PNG from both `tmp\` and `<Artifact Directory>` and wait for the user before retrying.
- **Foreground guard before multi-tap batches**: before sending chained `input tap`/`swipe` commands, verify `com.jarvis.pocket.v2` is still the focused app (e.g. `& $adb shell dumpsys window | Select-String 'mCurrentFocus'`) so taps are never sent into another app if the user switched away.

## 3. UI Hierarchy Inspection (PowerShell XML Gotcha)
- Check `mCurrentFocus` before running `uiautomator dump` as well as `screencap`. If a dump or screenshot captures the lock screen or private notifications (e.g., WeChat message previews), delete `tmp\window_dump.xml` and the PNG immediately.
- Dump and pull UI XML to `tmp\window_dump.xml`:
  ```powershell
  & $adb shell uiautomator dump /sdcard/window_dump.xml
  & $adb pull /sdcard/window_dump.xml 'c:\Users\86186\Desktop\deepseek工作区\贾维斯\tmp\window_dump.xml'
  ```
- In PowerShell, hyphenated XML attributes like `content-desc` **must** use `$node.GetAttribute('content-desc')` instead of property syntax.
- To verify `HorizontalPager` swipe tabs (Inbox / Studio) on 1080px-width phones, use:
  ```powershell
  & $adb shell input swipe 900 1000 180 1000 250   # swipe to next tab
  & $adb shell input swipe 180 1000 900 1000 250   # swipe back
  ```

## 4. Light / Dark Mode & Crash Verification
1. Switch to Dark Mode: `& $adb shell cmd uimode night yes`
2. Capture and visually verify key screens (confirm tab selection persists and contrast/truncation look clean).
3. **Always restore Light Mode when finished**: `& $adb shell cmd uimode night no`
4. Check for runtime crashes:
   ```powershell
   & $adb logcat -d -s AndroidRuntime:E
   ```
   Verify zero `AndroidRuntime:E` entries for `com.jarvis.pocket.v2`.
5. When diagnosing non-sensitive persisted preferences (e.g. `read_whitelist_json`), inspect only the single key via `& $adb shell "run-as com.jarvis.pocket.v2 grep <key> shared_prefs/jarvis_v2_prefs.xml"`; never dump the full prefs XML containing sealed API keys or cookies.
