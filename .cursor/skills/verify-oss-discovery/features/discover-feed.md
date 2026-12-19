# Discover feed

The app opens on 发现, defaults to the 精选 category, and lists project cards from bundled sample data (project name and GitHub description plus star count, language, and license) with a data-source notice.

## Sub-features

- `feed-launch` — launching the app lands on 发现 / 精选 without an onboarding dialog.
- `feed-cards` — the list shows the bundled sample repositories with name, GitHub description, stars, language, and license.
- `feed-notice` — the page shows the 内置样本 label and the GitHub data-source notice.

## How to get to it (user POV)

- Open 开源发现 from the launcher (or run the helper's `launch`).
- The feed is the app's start destination, so every cold launch returns here.

## Driving it with verify-oss-discovery

Preconditions:

- `doctor` reports `Doctor: PASS`.
- A fresh state is desired: `launch -Fresh` deletes DataStore + Room DB before starting, so the bundled seed list must repopulate.

- **Launch.** Start the app from a fresh data dir. Run `launch -Fresh`. The helper prints `Ready: Discover shows 开源发现 / 精选 / seed cards.` and the visible text list includes `开源发现`, `精选`, `内置样本`.
- **Cards.** Read the first card in the dump. The list starts with `immich-app/immich` followed by `High performance self-hosted photo and video management solution.`, `62,400`, `TypeScript`, `AGPL-3.0`. The six bundled repos are immich-app/immich, organicmaps/organicmaps, JunkFood02/Seal, Kunzisoft/KeePassDX, ollama/ollama, and microsoft/vscode.
- **Data-source notice.** Scroll to the end of the list (or inspect the dump after the cards). The text `数据来自 GitHub API，与 GitHub 无隶属关系。` is present.
- **Proof.** Capture the populated feed. Run `snapshot -Name discover-feed`. Evidence goes to `verification/evidence/<timestamp>-discover-feed.png` and `.xml`; both show the app title and seed cards.
- **Cleanup.** Run `stop`. The evidence files under `verification/evidence/` remain.

## Gotchas

- `-Fresh` only works on a debug build (`run-as` is required); otherwise the helper fails with a clear reset error — reinstall the debug APK.
- Wait for the ready text; a cold start briefly shows a loading indicator before the seed cards appear.
- `launch` without `-Fresh` preserves the hint-dismissed state and existing Room data; use `-Fresh` when the recipe requires the pristine first-launch state.
- The list is scrollable; `dump` returns only currently rendered nodes on some devices, so scroll before asserting items below the fold.
