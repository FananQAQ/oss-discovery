# Discover feed

The app opens on 发现, defaults to the 精选 category, and shows six offline categories with a gradient hero banner and project cards from bundled seed data (project name, GitHub description, Chinese intro for curated repos, star count, language, and license), plus the GitHub data-source notice.

## Sub-features

- `feed-launch` — launching the app lands on 发现 / 精选 without an onboarding dialog.
- `feed-categories` — the category row shows 精选, 热门走红, AI, Android, 开发工具, 全部; switching categories swaps the list offline.
- `feed-cards` — the list shows the category's bundled repositories; the first card is highlighted with a TOP 1 badge and 在 GitHub 查看.
- `feed-notice` — the page shows the GitHub data-source notice at the end of the list.

## How to get to it (user POV)

- Open 开源发现 from the launcher (or run the helper's `launch`).
- The feed is the app's start destination, so every cold launch returns here.
- Choose a category pill under the header to switch lists.

## Driving it with verify-oss-discovery

Preconditions:

- `doctor` reports `Doctor: PASS` (`Tap drive: OK` is needed for category switching).
- A fresh state is desired: `launch -Fresh` deletes DataStore + Room DB before starting, so the bundled seed list must repopulate.

- **Launch.** Start the app from a fresh data dir. Run `launch -Fresh`. The helper prints `Ready: Discover shows 开源发现 / 精选 / seed cards.`; the dump includes `开源发现`, `发现值得装进手机的开源好项目`, `精选`, `热门走红`, `AI`, `Android`, `开发工具`, `全部`.
- **Categories.** Switch to hot. Run `tap -Text "热门走红"`. The dump now starts with `morluto/rea` and the hero banner shows `热门走红`. Switch to AI: `tap -Text "AI"` shows `docling-project/docling`; Android: `tap -Text "Android"` shows `appwrite/appwrite`; 开发工具: `tap -Text "开发工具"` shows `tw93/Pake`. Switch to 全部: `tap -Text "全部"` shows the combined 600-repo list starting with `immich-app/immich`.
- **Cards.** Read the first card in the default 精选 dump. It starts with `immich-app/immich`, Chinese intro `高性能自托管照片和视频管理方案，可替代云端相册。`, GitHub description `High performance self-hosted photo and video management solution.`, stars `12.2万`, `TypeScript`, `AGPL-3.0`, `TOP 1`, and `在 GitHub 查看`. The category count shows `120`.
- **Data-source notice.** Scroll to the end of the list (or inspect the dump after the cards). The text `数据来自 GitHub API，与 GitHub 无隶属关系` is present.
- **Proof.** Capture the populated feed. Run `snapshot -Name discover-feed`. Evidence goes to `verification/evidence/<timestamp>-discover-feed.png` and `.xml`; both show the app title and seed cards.
- **Cleanup.** Run `stop`. The evidence files under `verification/evidence/` remain.

## Gotchas

- `-Fresh` only works on a debug build (`run-as` is required); otherwise the helper fails with a clear reset error — reinstall the debug APK.
- Wait for the ready text; a cold start briefly shows `正在加载项目…` before the seed cards appear.
- `launch` without `-Fresh` preserves the hint-dismissed state and existing Room data; use `-Fresh` when the recipe requires the pristine first-launch state.
- The list is scrollable; `dump` returns only currently rendered nodes on some devices, so scroll before asserting items below the fold.
- On Xiaomi/HyperOS, `tap` fails with `SecurityException ... INJECT_EVENTS` unless Developer options → USB debugging (Security settings) is enabled; record the blocked tap instead of reporting success.
- First card of each category comes from the local DB seed order; after a live refresh the ordering can change.
