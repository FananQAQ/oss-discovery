# 开源发现（OpenSource Discovery）设计共识

> 本文件记录 grilling 阶段用户确认的全部设计决定，作为实现与后续迭代的依据。

## 产品定位
- 应用名：**开源发现**；包名：`com.lion.ossdiscovery`
- Android 原生：Kotlin + Jetpack Compose，minSdk 26，简体中文界面，Material 3
- 目标用户：普通中文用户，主路径是发现值得用、能装到手机上的开源项目；库类项目次级浏览
- 视觉风格：**A · 纸白清透**（白底卡片、蓝色强调 #2563eb、圆角 18、柔和阴影、清晰层级）；渐变头部与分类选中态、Hero 横幅、TOP 1 精选卡，边缘到边缘全屏（edge-to-edge）

## 信息架构
- 底部 3 个 tab：发现（顶部搜索入口 → 独立搜索页）、收藏、设置
- 发现页 6 个固定分类：精选（curated）、热门走红、AI、Android、开发工具、全部
- 启动时刷新当前可见主题，支持下拉刷新，显示“更新于 HH:mm”
- 搜索 + 分面筛选：语言、topic、许可证、最近更新、含 release 资产（有/无）；不做“是否可安装 app”判定
- 详情页：元数据、规则摘要、评分说明（公式版本与各项得分）、风险标记、release 资产与下载方式/安装步骤/校验值和风险提示、README 原文与中文摘要切换、收藏按钮、可选“生成 AI 摘要/翻译”按钮
- 下载安装：跳转系统浏览器到 GitHub Release 页面，不申请安装权限、不内嵌下载

## 评分与数据
- 评分公式（固定可解释 + 风险标记）：
  `score = 0.35·归一化 log10(1+stars) + 0.35·时间衰减(0.5^(距上次 push 天数/90)) + 0.15·README 完整度 + 0.10·许可证明确度 + 0.05·描述/topics 完整度`
- 风险标记：archived、长期无更新、无许可证、star/仓库年龄异常高、fork/star 极低；可安装性不计分
- 无自家服务器，客户端直连 GitHub API
- 构建时打包约 600 条列表级元数据种子快照（精选/热门走红/AI/Android/开发工具各 120 条，去重后 600 条，不含 README）到 `assets/seed.json`；curated 集合与分类查询配置到 `assets/curated.json`
- 生成脚本用只读 PAT 在开发机构建前拉取 GitHub 数据并写入仓库；构建 APK 不需要 token
- 缓存 TTL：列表元数据 6 小时、README 24 小时、收藏不过期；ETag 条件请求
- README：REST `GET /repos/{owner}/{repo}/readme`（raw 媒体类型）；失败降级展示仓库描述
- 匿名不强制 PAT；按配额串行节流；触限提示“填 PAT 提升额度或稍后重试”
- 收藏：纯本地 Room，不登录、不同步 GitHub stars
- 自定义项目：本地添加任意 GitHub 仓库（owner/repo 或仓库链接），支持自定义简介、标签（逗号/顿号/空格分隔）与笔记，可编辑、删除、打开仓库链接

## 架构、AI 与隐私
- 单模块 MVVM：Compose + Navigation + Hilt + Room + Retrofit/OkHttp + kotlinx.serialization + Paging 3 + Coil + DataStore
- LLM：OpenAI-compatible chat completions，预设 DeepSeek/OpenAI，可自定义 base URL 与模型名；key 存 Keystore/EncryptedSharedPreferences；仅用户主动点击时发送 README；结果按 README commit sha + 目标语言缓存；标注机器生成
- 隐私：不集成任何分析/崩溃上报 SDK，不收集设备标识；崩溃日志仅本地、可导出
- 合规：界面与 README 注明数据来自 GitHub API、与 GitHub 无隶属关系

## 构建与交付
- 本机命令行安装 Android SDK（cmdline-tools、platform-tools、platform、build-tools），Gradle wrapper 构建，adb 真机安装
- 固定签名密钥：debug 用 debug keystore；release keystore 本地保存不入库；versionCode 递增；`adb install -r` 覆盖保留数据
- 交付节奏：先出可体验 debug APK（核心闭环），再迭代补分面筛选、可选 PAT、LLM 摘要、release 签名到 v1
- 自适应图标：渐变蓝底 + 白色放大镜/星光（`res/mipmap-anydpi-v26/ic_launcher*.xml`）
