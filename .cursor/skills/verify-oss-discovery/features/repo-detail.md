# Repo detail

Tapping a project card in 发现 opens a detail page for that repository with its GitHub metadata (stars, forks, language, topics, license, last update), a Chinese purpose summary (edited curated one-liner for curated projects, rule-generated summary plus the English original for others), the quality score with rule version and per-component values, risk notices when flags exist, and a 复制项目链接 action that writes the GitHub URL to the clipboard with on-screen feedback instead of opening the system share sheet.

## Sub-features

- `detail-open` — tapping any project card on 发现 navigates to 项目详情 for that repo and hides the bottom navigation bar.
- `detail-metadata` — the header shows full name, stars, forks, language, topics, license, and last update date.
- `detail-summary` — curated repos show the human-confirmed Chinese summary; non-curated repos show a rule-generated Chinese summary and the original GitHub description.
- `detail-score` — the score card shows total score, rule version, all five weighted component values, and the formula note.
- `detail-risk` — risk notices are shown for flagged repos (`已归档`, `长期无更新`, `无明确许可证`, `星标增长异常`, `Fork 比例偏低`) and the card is hidden when there are no flags.
- `detail-copy` — tapping 复制项目链接 copies the repo's `htmlUrl` to the clipboard and shows the snackbar `项目链接已复制`; no system share sheet opens.
- `detail-back` — the top-left back control returns to the previous 发现 screen.
- `detail-readme-open` — the README is collapsed by default on an unopened detail page; tapping the `README 原文` card loads it in-page, and the summary never displays remote images (image syntax degrades to `[图片：...]` / `[图片已省略]`).
- `detail-readme-cache` — README content is cached for 24 hours; reopening within the cache window shows it without a second request, and after 24h the app revalidates with `If-None-Match` / ETag.
- `detail-readme-switch` — in README mode, the `中文摘要` pill returns to the summary and the `README 原文` pill switches back; loaded README content stays available without refetching.
- `detail-readme-fallback` — if README loading fails (offline, quota, or not found), a Chinese hint and `仓库描述（降级显示）` with the repository description (or the rule summary fallback) plus `重试加载 README` are shown instead.
- `detail-readme-links` — Markdown links in the README are clickable and open in the system browser; remote images are not requested.
- `detail-release` — the detail page shows a Release & download guide card: Android assets (APK/AAB/APKS/XAPK) with sizes, download method, numbered install steps, the explicit `校验值：GitHub Release 未提供校验值或校验文件...` notice, and download/install risk guidance; non-Android assets are counted but never expanded; `打开 GitHub Release 页面` opens the release page in the system browser (no in-app download) and the app requests no install permission.
- `detail-release-degrade` — releases with no Android assets show `该 Release 未提供 Android 安装包...` and the release-page button; repos with no release show `该项目暂无 Release 记录...` plus the releases-page link.

## How to get to it (user POV)

- On 发现, tap any project card (the highlighted TOP 1 card or any ranked card below it).
- In the detail page, tapping 在 GitHub 查看 opens the repository in the system browser; the top-left back arrow returns to the feed.

## Driving it with verify-oss-discovery

Preconditions:

- `doctor` reports `Doctor: PASS` with `Tap drive: OK` (card, 在 GitHub 查看, and back are tap-driven).
- Start from `launch -Fresh` so 发现 shows the seeded 精选 list.

- **Open detail.** Run `tap -Text "immich"` (the first card's repo node; the card splits `immich-app/` and `immich`). The dump includes `项目详情`, `immich-app/immich`, `作用简介`, `编辑精选 · 人工确认说明`, `质量评分`, `评分规则版本 1.0.0`, and `复制项目链接`; the bottom navigation labels `发现 / 收藏 / 设置` are gone.
- **Curated summary.** Expect `高性能自托管照片和视频管理方案，可替代云端相册。`, `GitHub 原文`, `High performance self-hosted photo and video management solution.`, `12.2万`, `TypeScript`, `AGPL-3.0`, and `TOP 1`-less header badges `编辑精选`.
- **Score.** Expect `星标热度`, `更新活跃度`, `README 完整度`, `许可证明确度`, `描述与主题完整度`, each with `权重 35% / 35% / 15% / 10% / 5%`, plus the formula text starting with `公式：0.35×星标热度`.
- **Risk.** From 发现 switch to curated `organicmaps/organicmaps` (scroll list or use a non-curated flagged repo), open its detail, and expect `风险提示` + `无明确许可证`. Opening `immich-app/immich` must not show a `风险提示` card.
- **Non-curated summary.** On 发现 tap `热门走红` (or `AI`), tap the first card (`rea` or `docling`), and expect `规则生成摘要`, a summary starting with `使用 <language> 开发`, and the English `GitHub 原文` description; there is no `编辑精选` badge.
- **Copy link.** On any detail page run `tap -Text "复制项目链接"`. No system share sheet appears; the UI shows `项目链接已复制` (snackbar). Confirm the clipboard via `adb shell cmd clipboard get` if supported, expecting the repo URL `https://github.com/<owner>/<repo>`.
- **README reading.** On a fresh detail page, expect `README 原文` and `展开` and no README body yet. Run `tap -Text "README 原文"` (or tap the collapsed README card); after loading expect the README tabs `中文摘要` / `README 原文`, the README text with any image shown as `[图片：...]` or `[图片已省略]`, and the note `仅显示文字，不加载远程图片；链接将用系统浏览器打开`. Reopen a second time within 24h and expect no new README request in logcat/dump state (cached); after 24h expect an ETag revalidation.
- **README switch.** In README mode run `tap -Text "中文摘要"` to return to the summary, then `tap -Text "README 原文"` again; the README text should still be present and no network refetch should occur.
- **README failure.** With the device offline (or by simulating a failed README request), open README and expect `README 加载失败，已显示仓库描述，请稍后重试` (or the quota/not-found variant), a `仓库描述（降级显示）` section with the repo description, and `重试加载 README`. After restoring connectivity, tap `重试加载 README` and expect the README to load.
- **Release & download guide.** On the curated detail page (`immich-app/immich`) expect `Release 与下载指引`, `Android 安装包 4`, `版本 v4.0.0`, `可下载的 Android 资产（4）`, `app-release.apk` / `app-arm64-v8a-release.apk` with sizes, `另有 6 个非 Android 资产`, download-method text, 4 numbered install steps, `校验值` + `GitHub Release 未提供校验值或校验文件`, risk text, and `打开 GitHub Release 页面`. Tap the button and expect the system browser (not an in-app downloader) to open `https://github.com/immich-app/immich/releases/tag/v4.0.0`. Check the app does not request install permission (`adb shell dumpsys package com.lion.ossdiscovery | Select-String INSTALL_PACKAGES` should not show `REQUEST_INSTALL_PACKAGES` / `INSTALL_PACKAGES` granted).
- **Release degrade.** Open `AntennaPod/AntennaPod` (release with no assets) and expect `无 Android 安装包` + `该 Release 未提供 Android 安装包...` + `打开 GitHub Release 页面`; open a repo with no release (e.g. `zotero/zotero`) and expect `暂无 Release` + `该项目暂无 Release 记录...`.
- **Proof.** Run `snapshot -Name repo-detail`. Evidence goes to `verification/evidence/<timestamp>-repo-detail.png` and `.xml`.
- **Cleanup.** Run `stop`; evidence remains.

## Gotchas

- Card titles are split into two text nodes (`owner/` and `repo`); tap the repo-name node or the card area, not the joined `owner/repo` text.
- After navigating to detail the bottom navigation bar is intentionally hidden; do not expect `发现 / 收藏 / 设置` nodes there.
- On Xiaomi/HyperOS tap injection is blocked (`INJECT_EVENTS`) unless Developer options → USB debugging (Security settings) is enabled; on such a device the detail page cannot be opened by the helper — record the blocked tap and fall back to ViewModel unit tests plus a user tap.
- Risk notice text comes from stored `riskFlags`; repos with an empty flag list intentionally render no `风险提示` section.
- `在 GitHub 查看` leaves the app for the browser; it is not the same as `复制项目链接`.
- The score card is informational only; do not treat a missing `score` (older/custom rows) as a failure — it shows `暂无评分`.
- README fetching works without a token; never send an `Authorization` header for README requests. Rate-limited README failures (HTTP 429 / exhausted 403) show the quota hint containing `PAT`.
- On a HyperOS device where tap injection is blocked, the README tap path cannot be driven with the helper; verify the loading/cache/failure/switch behavior via `RepoDetailReadmeViewModelTest` and ask the user to tap on-device.
- Release reading is also tap-driven on the device; HyperOS `INJECT_EVENTS` blocks automatic taps, so verify filtering/degrade/checksum logic via `RepoDetailReleaseViewModelTest` and have the user confirm the browser jump and absence of install-permission prompts manually.
- Never add an in-app download or `REQUEST_INSTALL_PACKAGES`; the 打开 GitHub Release 页面 button must hand off to the system browser and assets are informational rows only.
