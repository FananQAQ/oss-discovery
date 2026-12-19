package com.lion.ossdiscovery.data.model

data class RepoCategory(
    val id: String,
    val label: String,
    val kind: String = "",
    val description: String = "",
)

object RepoCategoryIds {
    const val CURATED = "curated"
    const val HOT = "hot"
    const val AI = "ai"
    const val ANDROID = "android"
    const val DEVTOOLS = "devtools"
    const val ALL = "all"
}
