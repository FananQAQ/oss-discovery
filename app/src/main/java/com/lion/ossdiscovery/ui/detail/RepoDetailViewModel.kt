package com.lion.ossdiscovery.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lion.ossdiscovery.core.clipboard.LinkClipboard
import com.lion.ossdiscovery.data.model.ReadmeFailure
import com.lion.ossdiscovery.data.model.ReadmeResult
import com.lion.ossdiscovery.data.model.RepoScore
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.repository.RepoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class ScoreItemUi(
    val key: String,
    val label: String,
    val weightLabel: String,
    val value: Double,
)

data class RiskNoticeUi(
    val code: String,
    val title: String,
    val detail: String,
)

enum class DetailContentMode {
    SUMMARY,
    README,
}

data class ReadmeLinkUi(
    val label: String,
    val url: String,
)

data class RepoDetailUiState(
    val isLoading: Boolean = true,
    val repo: RepoSummary? = null,
    val chineseSummary: String = "",
    val isCuratedSummary: Boolean = false,
    val scoreVersion: String? = null,
    val scoreTotal: Double? = null,
    val scoreItems: List<ScoreItemUi> = emptyList(),
    val riskNotices: List<RiskNoticeUi> = emptyList(),
    val copyFeedback: String? = null,
    val errorMessage: String? = null,
    val contentMode: DetailContentMode = DetailContentMode.SUMMARY,
    val isReadmeLoading: Boolean = false,
    val readmeMarkdown: String? = null,
    val readmeLoadedAtMillis: Long? = null,
    val readmeFromCache: Boolean = false,
    val readmeLinks: List<ReadmeLinkUi> = emptyList(),
    val readmeErrorMessage: String? = null,
)

internal const val DETAIL_LOAD_ERROR = "加载项目详情失败，请稍后重试"
internal const val DETAIL_NOT_FOUND = "未找到该项目"
internal const val COPY_FEEDBACK = "项目链接已复制"
internal const val README_OFFLINE_ERROR = "网络不可用，README 加载失败，已显示仓库描述，请稍后重试"
internal const val README_RATE_LIMIT_ERROR =
    "GitHub 请求配额已触限，当前显示仓库描述。可在设置填写 PAT 提升额度或稍后重试"
internal const val README_NOT_FOUND_ERROR = "该项目没有找到 README，已显示仓库描述"
internal const val README_API_ERROR = "README 加载失败，当前显示仓库描述，请稍后重试"

internal val README_IMAGE_REGEX = Regex("""!\[([^\]]*)\]\([^)]*\)""")
internal val README_HTML_IMAGE_REGEX = Regex("""(?is)<img\b[^>]*>""")
internal val README_LINK_REGEX = Regex("""\[([^\]\n]+)\]\((https?://[^)\s]+)\)""")

internal fun sanitizeReadmeMarkdown(markdown: String): String {
    val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n')
    val withoutMarkdownImages = README_IMAGE_REGEX.replace(normalized) { match ->
        val alt = match.groupValues[1].trim()
        if (alt.isNotEmpty()) "[图片：$alt]" else "[图片已省略]"
    }
    return README_HTML_IMAGE_REGEX.replace(withoutMarkdownImages, "[图片已省略]")
}

internal fun extractReadmeLinks(markdown: String): List<ReadmeLinkUi> =
    README_LINK_REGEX.findAll(markdown).map { match ->
        ReadmeLinkUi(
            label = match.groupValues[1].trim(),
            url = match.groupValues[2].trim(),
        )
    }.toList()

internal fun readmeFailureMessage(failure: ReadmeFailure): String = when (failure) {
    ReadmeFailure.OFFLINE -> README_OFFLINE_ERROR
    ReadmeFailure.RATE_LIMITED -> README_RATE_LIMIT_ERROR
    ReadmeFailure.NOT_FOUND -> README_NOT_FOUND_ERROR
    ReadmeFailure.API_ERROR -> README_API_ERROR
}

internal data class ScoreComponentSpec(
    val key: String,
    val label: String,
    val weightLabel: String,
)

internal val SCORE_COMPONENT_SPECS = listOf(
    ScoreComponentSpec("stars", "星标热度", "35%"),
    ScoreComponentSpec("freshness", "更新活跃度", "35%"),
    ScoreComponentSpec("readme", "README 完整度", "15%"),
    ScoreComponentSpec("license", "许可证明确度", "10%"),
    ScoreComponentSpec("metadata", "描述与主题完整度", "5%"),
)

private val RISK_INFO: Map<String, Pair<String, String>> = linkedMapOf(
    "archived" to ("已归档" to "维护者已将仓库标记为归档，可能不再更新"),
    "stale_180d" to ("长期无更新" to "超过 180 天没有新的代码推送"),
    "no_license" to ("无明确许可证" to "未声明标准许可证，使用或分发前请确认授权条款"),
    "star_age_anomaly" to ("星标增长异常" to "仓库创建不足 180 天但 stars 已超过 5000，热度可能异常"),
    "low_fork_ratio" to ("Fork 比例偏低" to "stars 超过 1000 但 fork/star 比例低于 2%"),
)

internal fun buildRiskNotices(flags: List<String>): List<RiskNoticeUi> {
    val seen = HashSet<String>()
    return flags.mapNotNull { code ->
        if (!seen.add(code)) return@mapNotNull null
        val (title, detail) = RISK_INFO[code] ?: ("其他风险" to "风险标记：$code")
        RiskNoticeUi(code = code, title = title, detail = detail)
    }
}

internal fun buildScoreItems(score: RepoScore?): List<ScoreItemUi> {
    if (score == null) return emptyList()
    return SCORE_COMPONENT_SPECS.map { spec ->
        ScoreItemUi(
            key = spec.key,
            label = spec.label,
            weightLabel = spec.weightLabel,
            value = score.components[spec.key] ?: 0.0,
        )
    }
}

internal fun formatDetailDate(value: String?): String? {
    if (value.isNullOrBlank()) return null
    return runCatching {
        DateTimeFormatter.ISO_LOCAL_DATE.format(Instant.parse(value).atOffset(ZoneOffset.UTC))
    }.getOrNull()
}

internal fun buildRuleSummary(repo: RepoSummary): String {
    val languagePart = repo.language
        ?.takeIf { it.isNotBlank() }
        ?.let { "使用 $it 开发" }
        ?: "多语言开发"
    val topics = repo.topics
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(4)
    val topicPart = if (topics.isNotEmpty()) "，主题涉及 ${topics.joinToString("、")}" else ""
    val licensePart = when {
        !repo.license.isNullOrBlank() -> "，采用 ${repo.license} 许可证"
        !repo.licenseName.isNullOrBlank() -> "，许可证为 ${repo.licenseName}"
        else -> "，未声明明确的许可证"
    }
    val pushedPart = formatDetailDate(repo.pushedAt)
        ?.let { "，最近更新于 $it" }
        ?: "，近期更新信息未知"
    val archivedPart = if (repo.archived) "（仓库已归档）" else ""
    return "${languagePart}的开源项目${topicPart}${licensePart}${pushedPart}${archivedPart}。"
}

@HiltViewModel
class RepoDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repoRepository: RepoRepository,
    private val linkClipboard: LinkClipboard,
) : ViewModel() {

    private val fullName: String = savedStateHandle.get<String>("fullName").orEmpty()

    private val _uiState = MutableStateFlow(RepoDetailUiState())
    val uiState: StateFlow<RepoDetailUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun retry() {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val repo = repoRepository.getRepo(fullName)
                if (repo == null) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            repo = null,
                            errorMessage = DETAIL_NOT_FOUND,
                        )
                    }
                    return@launch
                }
                val curated = repo.descriptionZh?.takeIf { it.isNotBlank() }
                val score = repo.score
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        repo = repo,
                        chineseSummary = curated ?: buildRuleSummary(repo),
                        isCuratedSummary = curated != null,
                        scoreVersion = score?.version,
                        scoreTotal = score?.total,
                        scoreItems = buildScoreItems(score),
                        riskNotices = buildRiskNotices(repo.riskFlags),
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = DETAIL_LOAD_ERROR)
                }
            }
        }
    }

    fun copyLink() {
        val repo = _uiState.value.repo ?: return
        linkClipboard.copy(label = "开源发现项目链接", text = repo.htmlUrl)
        _uiState.update { it.copy(copyFeedback = COPY_FEEDBACK) }
    }

    fun consumeCopyFeedback() {
        _uiState.update { it.copy(copyFeedback = null) }
    }

    fun showSummary() {
        _uiState.update { it.copy(contentMode = DetailContentMode.SUMMARY) }
    }

    fun showReadme() {
        val state = _uiState.value
        _uiState.update { it.copy(contentMode = DetailContentMode.README) }
        if (
            state.readmeMarkdown == null &&
            !state.isReadmeLoading &&
            state.readmeErrorMessage == null
        ) {
            loadReadme(force = false)
        }
    }

    fun retryReadme() {
        loadReadme(force = true)
    }

    private fun loadReadme(force: Boolean) {
        val repo = _uiState.value.repo ?: return
        if (_uiState.value.isReadmeLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isReadmeLoading = true, readmeErrorMessage = null) }
            when (val result = repoRepository.getReadme(repo.fullName, force)) {
                is ReadmeResult.Content -> {
                    val sanitized = sanitizeReadmeMarkdown(result.markdown)
                    _uiState.update {
                        it.copy(
                            isReadmeLoading = false,
                            readmeMarkdown = sanitized,
                            readmeLoadedAtMillis = result.fetchedAt,
                            readmeFromCache = result.fromCache,
                            readmeLinks = extractReadmeLinks(sanitized),
                            readmeErrorMessage = null,
                        )
                    }
                }

                is ReadmeResult.Failed -> {
                    _uiState.update {
                        it.copy(
                            isReadmeLoading = false,
                            readmeMarkdown = null,
                            readmeLoadedAtMillis = null,
                            readmeFromCache = false,
                            readmeLinks = emptyList(),
                            readmeErrorMessage = readmeFailureMessage(result.failure),
                        )
                    }
                }
            }
        }
    }
}
