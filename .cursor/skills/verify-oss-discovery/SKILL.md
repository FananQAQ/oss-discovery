---
name: verify-oss-discovery
description: "Drive and verify the 开源发现 Android app (package com.lion.ossdiscovery) on a connected device or emulator through adb — build and install the debug APK, reset app state, launch, inspect the UI hierarchy, tap controls, and capture screenshot + XML evidence. Use when verifying user-facing UI behavior of this repo's Android app on device."
---

# Verify 开源发现

Use this skill to prove real on-device behavior of the Android app in this repository. The helper wraps adb; it does not replace the feature recipes under `features/`.

## Launch

1. Build the debug APK (from the repo root, PowerShell):
   - `$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.5'`
   - `$env:Path="$env:JAVA_HOME\bin;C:\Program Files\Git\cmd;C:\Program Files\GitHub CLI;$env:Path"`
   - `$env:GRADLE_OPTS='-Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7890 -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7890 -Dorg.gradle.internal.http.connectionTimeout=60000 -Dorg.gradle.internal.http.socketTimeout=60000'`
   - `$env:JAVA_TOOL_OPTIONS='-Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7890 -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7890'`
   - `.\gradlew.bat --no-daemon --console=plain assembleDebug`
   (`local.properties` must point to the SDK; on this machine: `C:\Users\lion\AppData\Local\Android\Sdk`.)
2. Install: `adb -s <serial> install -r app\build\outputs\apk\debug\app-debug.apk`
3. Launch from an empty data dir:
   `powershell -NoProfile -ExecutionPolicy Bypass -File .cursor/skills/verify-oss-discovery/scripts/verify-oss-discovery.ps1 launch -Fresh`
   Ready means the helper exits 0 after seeing `开源发现`, `精选`, and `immich-app/` in the UI hierarchy (the card splits owner and repo into two text nodes). `-Fresh` deletes app-private DataStore + Room DB with `run-as` (debug builds only), so the bundled `assets/seeds/seed.json` + `curated.json` repopulate the list. After the seed list appears the app refreshes the current category from GitHub in the background.
4. Teardown: `... stop` (force-stop + device scratch cleanup; evidence is kept).

One device at a time: set `ANDROID_SERIAL` when several devices are attached, and do not run two verification sessions concurrently on the same device. `-Fresh` wipes app data; never use it on a device whose app data matters.

## Doctor

Run this first whenever anything looks off:

`powershell -NoProfile -ExecutionPolicy Bypass -File .cursor/skills/verify-oss-discovery/scripts/verify-oss-discovery.ps1 doctor`

Read-only. It checks adb + device authorization, the installed package and version, debug/run-as reset availability, and whether `adb shell input` injection works. On the current Xiaomi/HyperOS phone tap injection is blocked (`SecurityException ... INJECT_EVENTS`) until Developer options → USB debugging (Security settings) is enabled; launch/dump/screenshot still work through the helper, tap steps cannot. Never present a blocked tap as verified.

## Drive

Helper (from repo root): `.cursor/skills/verify-oss-discovery/scripts/verify-oss-discovery.ps1`. Invoke with `powershell -NoProfile -ExecutionPolicy Bypass -File <helper> <command>`.

- `launch [-Fresh]` — force-stop, start `.MainActivity`, wait until Discover is ready, print visible texts.
- `dump` — print `text=[...]` and `desc=[...]` with bounds from uiautomator.
- `tap -Text "<text>"` or `tap -Description "<content-desc>"` — find the node and tap its center using `adb shell input tap`. Stable handles are the Chinese labels and content descriptions listed in the feature files.
- `swipe -X1 <x> -Y1 <y> -X2 <x> -Y2 <y> -DurationMs <ms>` — swipe; use for the horizontal category row, listing down, or pull-to-refresh.
- `type -Content "<ascii>"` — type ASCII text into a focused field (spaces sent as `%s`).
- `snapshot -Name <label>` — save screenshot + UI XML to `verification/evidence/<timestamp>-<label>.png|.xml` and print visible texts.
- `reset` — force-stop and delete DataStore + Room DB (debug build).
- `stop` — force-stop and remove device scratch.

Matching is substring-based. `tap` requires input injection (see Doctor).

Environment: PowerShell; adb is resolved from `%ADB%`, `%ANDROID_SDK_ROOT%`, `%ANDROID_HOME%`, `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`, then PATH. On this machine the SDK is `C:\Users\lion\AppData\Local\Android\Sdk`.

## Evidence

- Save proof under `verification/evidence/` using `snapshot`; filenames include the timestamp and feature label. Keep both the screenshot (action result) and UI XML (assertable text/state).
- Exercise the real user path (launch from empty data / tap real controls); record before/after for mutating actions (e.g. hint visible → tap `关闭提示` → hint absent) and prove side effects (relaunch keeps the hint hidden; `-Fresh` brings it back).
- Record the feature ID and entry point used. Report an unreachable path with the attempted command and unmet precondition (for example tap blocked by `INJECT_EVENTS`).
- Do not use `run-as` / database edits as a substitute for a user action unless the feature is specifically about reset/state restoration.

## Cleanup

Run `... stop`. It force-stops `com.lion.ossdiscovery` and removes `/data/local/tmp/oss-ui.xml` and `/data/local/tmp/oss-screen.png`; it never deletes `verification/evidence/`. After cleanup, confirm the named evidence files still exist.

## Helpers

- `.cursor/skills/verify-oss-discovery/scripts/verify-oss-discovery.ps1` (PowerShell 5.1+).
- Feature recipes: `features/README.md`.
