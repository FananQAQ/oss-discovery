# Custom projects

The 收藏 page lets the user add their own GitHub repositories with a one-line intro, tags, and a personal note; entries are stored locally and can be edited, deleted, or opened on GitHub.

## Sub-features

- `custom-empty` — a fresh 收藏 page shows the empty state `还没有自定义项目` and `添加第一个项目`.
- `custom-add` — tapping 添加 opens `添加项目`; saving `owner/repo` or a GitHub URL creates a card and persists it across relaunches.
- `custom-validate` — an invalid repository input keeps the dialog open with an error message.
- `custom-edit` — 编辑 opens `编辑项目` prefilled; saving updates the card.
- `custom-delete` — 删除 opens the `删除这个项目？` confirmation; confirming removes the card.
- `custom-open` — 打开仓库 opens the repository's GitHub URL in the system browser.

## How to get to it (user POV)

- Open 开源发现, tap the 收藏 tab, then tap 添加 (or 添加第一个项目 in the empty state).
- Enter the repository, optional intro, tags, and note, then tap 保存.
- On a card, tap 编辑 to change it, 删除 to remove it, or 打开仓库 to view it on GitHub.

## Driving it with verify-oss-discovery

Preconditions:

- `doctor` reports `Doctor: PASS` and `Tap drive: OK` (adding and editing need taps and text input).
- Start from `launch -Fresh`, then `tap -Description "收藏"`.

- **Empty state.** After `launch -Fresh` and opening 收藏, run `snapshot -Name favorites-empty`. The dump contains `收藏`, `自定义项目 · 标签与笔记`, `还没有自定义项目`, and `添加第一个项目`.
- **Open the editor.** Run `tap -Text "添加第一个项目"`. The dump contains `添加项目`, `支持 GitHub 仓库链接或 owner/repo`, `仓库`, `一句话简介（可选）`, `标签（可选，用逗号或空格分隔）`, `我的笔记（可选）`, `保存`, and `取消`.
- **Add a project.** Tap the `仓库` field (`tap -Text "例如 immich-app/immich"` or the field's center), then `type -Content "immich-app/immich"`. Optionally fill tags (`tap -Text "例如 自托管 相册"` then `type -Content "selfhosted,photos"`) and note. Run `tap -Text "保存"`. The dump now contains `immich-app/immich` and `selfhosted`, and no longer contains `还没有自定义项目`.
- **Persistence.** Run `stop` then `launch`, open 收藏, and verify `immich-app/immich` is still listed.
- **Edit.** Run `tap -Text "编辑"` on the card; the dump contains `编辑项目` and the prefilled values. Change the note, tap `保存`, and verify the updated note appears.
- **Delete.** Run `tap -Text "删除"`, then in `删除这个项目？` run `tap -Text "删除"`. The dump returns to `还没有自定义项目`.
- **Proof.** Capture `snapshot -Name favorites-list` after adding, and `snapshot -Name favorites-empty` after deleting.
- **Cleanup.** Run `stop`; `launch -Fresh` resets the list for the next run.

## Gotchas

- `type -Content` uses Android `input text`, which supports ASCII only; spaces are sent as `%s`. For Chinese tags or notes, have the user type them manually.
- Taps and text input fail with `SecurityException ... INJECT_EVENTS` on Xiaomi/HyperOS unless Developer options → USB debugging (Security settings) is enabled; record the blocked command.
- The repository field accepts `owner/repo`, `https://github.com/owner/repo`, and `github.com/owner/repo`; invalid input shows `请输入有效的仓库，例如 owner/repo 或 GitHub 链接`.
- Tags accept commas (Chinese or English), 顿号, spaces, semicolons, or new lines; `#` prefixes are stripped and duplicates removed.
- Data is stored in Room table `custom_projects` inside `databases/oss-discovery.db`; `launch -Fresh` deletes it.
