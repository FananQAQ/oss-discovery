# 开源发现 verification map

This directory is the maintained source for verifying the user-facing behavior of 开源发现 (package `com.lion.ossdiscovery`). Read this index before driving the app, then use the matching feature file as the recipe.

## Baseline preconditions

- A single authorized Android device is connected (`adb devices -l` shows `device`), unlocked, with a debuggable build of 开源发现 installed (`app\build\outputs\apk\debug\app-debug.apk`). Set `ANDROID_SERIAL` if multiple devices are attached.
- The helper is `.cursor/skills/verify-oss-discovery/scripts/verify-oss-discovery.ps1`; invoke it with `powershell -NoProfile -ExecutionPolicy Bypass -File <helper> <command>`.
- `doctor` reports `Doctor: PASS` and shows the expected version. Prefer a fresh state via `launch -Fresh`, which deletes app-private DataStore + Room DB so the bundled seed data repopulates on launch.
- App data lives on the device, not in a disposable directory: never share or concurrently drive the same device, and do not use `-Fresh` where existing app data matters.
- Evidence is written under `verification/evidence/` and survives `stop` cleanup.

## Driving conventions

- Start every recipe from `launch -Fresh` unless its preconditions say otherwise.
- Prefer stable handles — visible Chinese labels and `content-desc` values (`关闭提示`, `收藏`, `设置`, `发现`, `添加`, `编辑`, `删除`, `保存`, `取消`) — over screen coordinates. Use the helper's `dump` command to inspect current nodes.
- Use `swipe -X1 <x> -Y1 <y> -X2 <x> -Y2 <y> -DurationMs <ms>` for scrolling lists or the horizontal category row when a target is off-screen; `dump` returns only currently rendered nodes, and the discover card splits owner and repo into two text nodes (`immich-app/` and `immich`).
- For text fields, `tap` the field first, then use `type -Content "<ascii>"` (Android `input text` supports ASCII only; spaces are sent as `%s`). Chinese text can be entered manually by the user.
- Treat every command as literal; keep quoted labels unchanged.
- On Xiaomi/HyperOS, `adb shell input tap` fails with `SecurityException ... INJECT_EVENTS` until Developer options → USB debugging (Security settings) is enabled. Check `doctor` before tap-based recipes; record a blocked tap with its exact error instead of reporting success. Launch, dump, and snapshot recipes work without tap injection.
- Restore state after mutation or start the next recipe with `launch -Fresh`. Do not remove proof artifacts during cleanup.

## Proof and skip reporting

- Capture the user action and the resulting state, not only the final screen.
- UI proof = UI XML (`text=[...]`, `desc=[...]`) plus a screenshot that shows the app identity (e.g. `开源发现`).
- Record the feature ID and entry point used with every artifact.
- Report an unreachable path with the attempted command and the unmet precondition.
- Do not report a skipped entry point as verified through a different path.

## Feature entry contract

Each feature file starts with an H1 title and one paragraph describing the user-visible behavior. It then uses exactly four H2 sections in this order:

1. `Sub-features` — short IDs with one line per behavior.
2. `How to get to it (user POV)` — every user entry point.
3. `Driving it with verify-oss-discovery` — `Preconditions:` then labeled bullets pairing each user action with an exact command and observable result.
4. `Gotchas` — traps that can waste or invalidate a run.

Keep implementation details out of the map; name only user paths, stable handles, required state, commands, and observable proof.

## Features

- [Discover feed](./discover-feed.md) covers launching into 发现 / 精选, the six offline categories, bundled seed cards with the hero banner, automatic/pull refresh with `更新于 HH:mm`, offline/quota fallback notices, and the data-source notice.
- [Hint banner](./hint-banner.md) covers the first-launch hint banner, its close action, persistence, and reset.
- [Bottom navigation](./bottom-navigation.md) covers switching between 发现 / 收藏 / 设置 and what each page shows.
- [Custom projects](./custom-projects.md) covers adding, editing, tagging, noting, and deleting your own projects in 收藏.
- [Repo detail](./repo-detail.md) covers opening a project from 发现, metadata, curated/rule summaries, score breakdown, risk notices, copying the GitHub link, in-page README reading with 24h cache, summary/README switching, failure fallback, and the Release / download guide (Android asset filtering, non-Android/no-release degradation, checksum and risk notices, browser hand-off).
