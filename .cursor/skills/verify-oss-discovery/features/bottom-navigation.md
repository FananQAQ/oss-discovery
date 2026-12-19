# Bottom navigation

The app's bottom bar has three tabs — 发现, 收藏, 设置 — and selecting each tab shows its page: the Discover feed or the current Favorites/Settings placeholders.

## Sub-features

- `nav-tabs` — 发现 / 收藏 / 设置 are visible at the bottom and 发现 is selected on launch.
- `nav-favorites` — tapping 收藏 opens the Favorites placeholder page.
- `nav-settings` — tapping 设置 opens the Settings placeholder page.
- `nav-discover` — tapping 发现 returns to the Discover feed.

## How to get to it (user POV)

- The bottom bar is visible on every destination; tap the label/icon for the page you want.

## Driving it with verify-oss-discovery

Preconditions:

- `doctor` reports `Doctor: PASS` and `Tap drive: OK`.
- Start from `launch -Fresh` (Discover ready, seed cards visible).

- **Open Favorites.** Choose the 收藏 tab. Run `tap -Description "收藏"`. Then `snapshot -Name favorites`. The dump contains `收藏` and `收藏功能将在后续版本接入，届时可以从详情页收藏项目。`; the Discover card `immich-app/immich` is absent.
- **Open Settings.** Choose the 设置 tab. Run `tap -Description "设置"`. Then `snapshot -Name settings`. The dump contains `设置` and `设置功能将在后续版本接入（GitHub Token、AI 摘要配置、缓存管理与关于）。`.
- **Return to Discover.** Choose the 发现 tab. Run `tap -Description "发现"`. The dump again contains `开源发现`, `精选`, and `immich-app/immich`.
- **Proof.** Keep the per-tab snapshots in `verification/evidence/`; each shows the destination's text and the selected bottom bar.
- **Cleanup.** Run `stop`. Evidence under `verification/evidence/` remains.

## Gotchas

- Tap the icon's `content-desc` (`-Description "收藏"`, `"设置"`, `"发现"`) — it is the stable handle; plain text nodes are inside the clickable item and their center still works when injection is available.
- On the current Xiaomi/HyperOS device `adb shell input tap` fails with `SecurityException ... INJECT_EVENTS` unless Developer options → USB debugging (Security settings) is enabled. Without it, do not mark tab switching verified; record the blocked command and ask for the setting or a manual tap.
- Favorites and Settings are placeholders in the walking skeleton; replace these selectors/expected strings when their real features replace the placeholder screens.
