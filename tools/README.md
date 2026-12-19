# 种子与精选数据管道

开发期工具，用于生成随 APK 打包的离线种子数据与精选清单。APK 构建本身**不需要** GitHub token。

## 数据流

```
tools/curated_projects.json       人工维护的～60 条精选项目 + 中文一句话说明
tools/seed_pipeline.json          评分规则、风险规则、分类与查询配置、热门走红规则
        │
        │  python tools/generate_seeds.py
        ▼
app/src/main/assets/seeds/seed.json      ~300 条种子项目（列表级元数据 + Release 摘要 + 评分 + 风险标记）
app/src/main/assets/seeds/curated.json   精选中文说明 + 分类查询配置
        │
        │  python tools/validate_seeds.py
        ▼
schema/数量/去重/分类覆盖/评分一致性校验
```

## 配置说明

- `tools/seed_pipeline.json`
  - `scoring`：固定可解释评分公式与权重（`score = 0.35·stars + 0.35·freshness + 0.15·readme + 0.10·license + 0.05·metadata`），版本号写入每条种子。
  - `riskRule`：`archived`、长期无更新（>180 天）、无许可证、star/仓库年龄异常、fork/star 比例过低。
  - `hotRule`：「热门走红」近似规则（近 30 天有推送、非归档、stars ≥ 1000）。阈值经真实数据校准后固化在配置中。
  - `categories`：6 个固定分类。精选为手工列表；热门走红为规则查询；AI / Android / 开发工具为 GitHub topic 搜索查询（按 star 排序取候选）；全部为合并去重。
  - `perCategoryCount`：每个分类 60 条，5 个表面分类去重共约 300 条。
- `tools/curated_projects.json`：人工精选项目清单，每条包含 `fullName`、中文一句话 `descriptionZh`、`confirmed: true`。

## 生成

前置条件：Python 3.10+；一个**只读** GitHub token（能读公开仓库即可）。脚本按以下顺序取 token：`--token` → 环境变量 `GITHUB_TOKEN` / `GH_TOKEN` → `gh auth token`（已登录 `gh` 时）。

```powershell
# 本机访问 GitHub 需经代理时：
$env:HTTPS_PROXY = 'http://127.0.0.1:7890'
$env:HTTP_PROXY  = 'http://127.0.0.1:7890'

$py = 'C:\Users\lion\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe'
# 或任意 Python 3.10+；Linux/macOS 上用 python3
& $py tools/generate_seeds.py
```

生成结果：

- `app/src/main/assets/seeds/seed.json`
- `app/src/main/assets/seeds/curated.json`

脚本行为要点：

1. 精选 60 条按人工顺序固定，先占位，去重优先级最高。
2. 「热门走红」按配置规则查询、过滤归档/fork，按统一评分取 60 条。
3. AI / Android / 开发工具各自执行 `queries`，对候选去重并按评分取 60 条；分类之间互不重叠。
4. 对 300 个仓库并发拉取详情（只读公开 API）：
   - `/repos/{owner}/{repo}` 用于列表元数据；
   - `/repos/{owner}/{repo}/readme`（raw）仅用于计算 README 完整度信号（长度、标题数、是否含代码或链接），**不保存 README 正文**；
   - `/repos/{owner}/{repo}/releases/latest` 仅保存 Release 摘要（tag、发布时间、资产总数、Android `.apk` 资产列表与下载链接，最多前 5 个 apk），没有 Release 时字段为空。
5. 计算评分（含规则版本）与风险标记；非精选分类按最终评分降序排列。
6. 输出稳定 schema 的 JSON，提交进仓库。

> 注意：脚本要求所有查询的候选足够用（每分类至少 60 条且不被已选集合耗尽），否则报错退出并提示调整查询/阈值。当前查询阈值见 `seed_pipeline.json`。
>
> 热门走红规则是公开 API 可复现的近似规则（GitHub 没有公开 Trending API），不是历史趋势数据。校准实验可参考 issue #1 的测试决定（用真实样本对照评分与阈值）。

## 校验

```powershell
& $py tools/validate_seeds.py
```

校验内容：

- schema 版本、时间戳与评分规则版本一致；
- 6 个分类齐全且数量正确（精选/热门走红/AI/Android/开发工具各 60，全部 300）；
- 分类互不重叠、全部 = 五个表面分类合并、无重复 fullName；
- 每条种子含列表元数据、README 信号（无正文）、Release 摘要、评分与规则版本、风险标记；
- 评分总分与加权分量一致、各分量在 `[0,1]`；
- 精选 60 条均有确认的中文 `descriptionZh`，非精选无 `descriptionZh`；
- 热门走红成员满足固化规则（非归档、stars ≥ 阈值、近 30 天推送）；
- 分类配置包含 AI/Android/开发工具的查询列表与「全部」的来源。

任何错误都会以非零退出码结束并列出问题，可接入 CI。

## 修改规则或精选列表后

1. 修改 `tools/seed_pipeline.json`（必要时改评分规则版本号、热门走红阈值、查询）和/或 `tools/curated_projects.json`；
2. 重新运行生成脚本；
3. 运行校验脚本；
4. 提交 `seed.json`、`curated.json` 以及脚本/配置改动；
5. App 端测试（`DiscoverViewModelTest` 等）使用真实打包种子文件验证 6 分类与 60+300 数据约束；若数量/结构变化，同步更新测试断言与验证技能功能地图。
