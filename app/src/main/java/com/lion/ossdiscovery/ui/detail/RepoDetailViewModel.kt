package com.lion.ossdiscovery.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lion.ossdiscovery.core.clipboard.LinkClipboard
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
)

internal const val DETAIL_LOAD_ERROR = "加载项目详情失败，请稍后重试"
internal const val DETAIL_NOT_FOUND = "未找到该项目"
internal const val COPY_FEEDBACK = "项目链接已复制"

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
}
