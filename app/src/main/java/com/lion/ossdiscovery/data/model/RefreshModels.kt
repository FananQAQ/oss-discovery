package com.lion.ossdiscovery.data.model

data class HotRule(
    val pushedWithinDays: Int = 30,
    val minStars: Int = 1000,
    val excludeArchived: Boolean = true,
)

data class CategoryConfig(
    val order: List<String> = emptyList(),
    val perCategoryCount: Int = 120,
    val curatedFullNames: List<String> = emptyList(),
    val curatedDescriptions: Map<String, String> = emptyMap(),
    val queries: Map<String, List<String>> = emptyMap(),
    val sources: Map<String, List<String>> = emptyMap(),
    val hotRule: HotRule = HotRule(),
)

sealed interface CategoryRefreshResult {
    data class Updated(val updatedAtMillis: Long) : CategoryRefreshResult
    data object Cached : CategoryRefreshResult
    data class Failed(val failure: RefreshFailure) : CategoryRefreshResult
}

enum class RefreshFailure {
    OFFLINE,
    RATE_LIMITED,
    API_ERROR,
}

enum class ReadmeFailure {
    OFFLINE,
    RATE_LIMITED,
    NOT_FOUND,
    API_ERROR,
}

sealed interface ReadmeResult {
    data class Content(
        val markdown: String,
        val fetchedAt: Long,
        val fromCache: Boolean,
    ) : ReadmeResult

    data class Failed(val failure: ReadmeFailure) : ReadmeResult
}
