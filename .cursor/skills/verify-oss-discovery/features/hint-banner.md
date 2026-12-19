# Hint banner

On first launch the 发现 page shows one dismissible hint banner explaining that bundled offline seed data is displayed and data comes from the GitHub API. Closing it hides the banner for later launches.

## Sub-features

- `hint-visible` — a pristine launch shows the hint banner with its text and close control.
- `hint-dismiss` — choosing the close control hides the banner.
- `hint-persist` — the hidden state survives a normal relaunch.
- `hint-reset` — `launch -Fresh` restores the first-launch state, so the banner appears again.

## How to get to it (user POV)

- Open 开源发现; the banner sits below the category row on 发现.
- Tap the X control on the right side of the banner.

## Driving it with verify-oss-discovery

Preconditions:

- `doctor` reports `Doctor: PASS` and `Tap drive: OK` (tap injection is required for the dismiss step).
- Start fresh so the banner is visible.

- **Visible hint.** Start from a fresh data dir. Run `launch -Fresh`. The dump contains `当前展示随应用打包的离线种子数据，离线也可按分类浏览。数据来自 GitHub API，与 GitHub 无隶属关系。` and `desc=[关闭提示]`.
- **Dismiss.** Close the banner. Run `tap -Description "关闭提示"`. Take a proof snapshot: `snapshot -Name hint-dismissed`. The hint text and `关闭提示` are absent from the dump; seed cards remain.
- **Persistence.** Relaunch without resetting data. Run `stop` then `launch`. The dump still has no hint text or `关闭提示`; cards are present.
- **Reset.** Start fresh again. Run `launch -Fresh`. The hint text and `关闭提示` are visible again.
- **Cleanup.** Run `stop`. Evidence under `verification/evidence/` remains.

## Gotchas

- On the current Xiaomi/HyperOS device `adb shell input tap` fails with `SecurityException: ... INJECT_EVENTS` unless Developer options → USB debugging (Security settings) is enabled. If blocked, record the failed `tap` command and precondition; the launch/observe steps can still prove the visible hint, and the user can tap manually for the dismiss step.
- Do not edit the DataStore file with `run-as` as a substitute for dismissing; that does not exercise the user path. `reset` is only for restoring first-launch state.
- The hint is stored under DataStore file `files/datastore/user_preferences.preferences_pb`; `launch -Fresh` deletes it together with the Room DB.
