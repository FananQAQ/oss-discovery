# Discover feed

The app opens on 发现, defaults to the 精选 category, and shows six offline categories with a gradient hero banner and project cards from bundled seed data (project name, GitHub description, Chinese intro for curated repos, star count, language, and license), plus the GitHub data-source notice. After the cached list appears it refreshes the current category from GitHub in the background, shows `更新于 HH:mm` on success, supports pull-to-refresh, and falls back to cached/seed data with a Chinese notice when the network fails or the anonymous GitHub quota is hit.

## Sub-features

- `feed-launch` — launching the app lands on 发现 / 精选 without an onboarding dialog.
- `feed-categories` — the category row shows 精选, 热门走红, AI, Android, 开发工具, 全部; switching categories swaps the list offline.
- `feed-refresh` — launching refreshes the current category and shows `更新于 HH:mm`; pulling the list down refreshes it again.
- `feed-fallback` — offline or failed refreshes keep showing cached/seed projects with a Chinese notice; quota errors show a rate-limit notice.
- `feed-cards` — the list shows the category's bundled repositories; the first card is highlighted with a TOP 1 badge and 在 GitHub 查看; tapping a card opens 项目详情 (see `repo-detail.md`).
- `feed-notice` — the page shows the GitHub data-source notice at the end of the list.

## How to get to it (user POV)

- Open 开源发现 from the launcher (or run the helper's `launch`).
- The feed is the app's start destination, so every cold launch returns here.
- Choose a category pill under the header to switch lists.

## Driving it with verify-oss-discovery

Preconditions:

- `doctor` reports `Doctor: PASS` (`Tap drive: OK` is needed for category switching).
- A fresh state is desired: `launch -Fresh` deletes DataStore + Room DB before starting, so the bundled seed list must repopulate.

- **Launch.** Start the app from a fresh data dir. Run `launch -Fresh`. The helper prints `Ready: Discover shows 开源发现 / 精选 / seed cards.`; the dump includes `开源发现`, `发现值得装进手机的开源好项目`, `精选`, `热门走红`, `AI`, `Android`; the horizontal category row shows four pills at a time, so scroll it left first (`swipe -X1 950 -Y1 410 -X2 150 -Y2 410 -DurationMs 300`) before reading `开发工具` and `全部`.
- **Refresh.** After a fresh launch the first screen paints from seed data and then refreshes 精选 in the background (the curated query is two pages, so the throttle can make this take ~6–12 s). Wait, then run `dump` and expect either `更新于 HH:mm` in the list header or a refresh notice (`网络不可用，当前展示缓存数据，下拉可重试`, `GitHub 请求配额已触限，填 PAT 提升额度或稍后重试`, or `刷新失败，当前展示缓存数据，下拉可重试`). Note that a successful refresh can reorder or replace seed rows.
- **Categories.** Switch to hot. Run `tap -Text "热门走红"`. The dump now starts with `morluto/rea` and the hero banner shows `热门走红`. Switch to AI: `tap -Text "AI"` shows `docling-project/docling`; Android: `tap -Text "Android"` shows `appwrite/appwrite`; 开发工具: after the horizontal category swipe run `tap -Text "开发工具"` and check `tw93/Pake`. Switch to 全部: `tap -Text "全部"` shows the combined 600-repo list starting with `immich-app/immich`. Swipe the category row right (`swipe -X1 150 -Y1 410 -X2 950 -Y2 410 -DurationMs 300`) to return to 精选.
- **Cards.** Read the first card in the default 精选 dump. Its owner and repo are two separate text nodes: `immich-app/` then `immich`. The Chinese intro reads `高性能自托管照片和视频管理方案，可替代云端相册。`, GitHub description `High performance self-hosted photo and video management solution.`, with `12.2万`, `TypeScript`, `AGPL-3.0`, `TOP 1`, and `在 GitHub 查看`. The category count shows `120`. Tapping a card opens 项目详情 (see `repo-detail.md`) instead of leaving for the browser.
- **Data-source notice.** Scroll to the end of the list (or inspect the dump after the cards). The text `数据来自 GitHub API，与 GitHub 无隶属关系` is present.
- **Proof.** Capture the populated feed. Run `snapshot -Name discover-feed`. Evidence goes to `verification/evidence/<timestamp>-discover-feed.png` and `.xml`; both show the app title and seed cards.
- **Cleanup.** Run `stop`. The evidence files under `verification/evidence/` remain.

## Gotchas

- `-Fresh` only works on a debug build (`run-as` is required); otherwise the helper fails with a clear reset error — reinstall the debug APK.
- The first card splits owner and repo into two text nodes (`immich-app/` and `immich`); wait for `immich-app/` as the helper's launch check does, not the joined `immich-app/immich`.
- Wait for the ready text; a cold start briefly shows `正在加载项目…` before the seed cards appear.
- The category row is a horizontal lazy row: `开发工具` and `全部` are off-screen at 1080px width until swiped left, so `tap -Text "开发工具"` needs the swipe first.
- `launch` without `-Fresh` preserves the hint-dismissed state and existing Room data; use `-Fresh` when the recipe requires the pristine first-launch state.
- The list is scrollable; `dump` returns only currently rendered nodes on some devices, so scroll before asserting items below the fold.
- On Xiaomi/HyperOS, `tap` fails with `SecurityException ... INJECT_EVENTS` unless Developer options → USB debugging (Security settings) is enabled; record the blocked tap instead of reporting success.
- First card of each category comes from the local DB seed order; after a live refresh the ordering can change.
- Tap-based category switching and pull-to-refresh both need input injection (`tap` / `swipe`); on a device where `Tap drive: BLOCKED`, only the initial launch refresh can be verified. `launch -Fresh` triggers it without any tap.
- The refresh only runs for the current category; after switching categories the selected category uses its 6-hour TTL cache and refreshes only when stale. There is no proxy setting inside the app, so the device needs direct network access to `api.github.com`.
