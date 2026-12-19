package com.lion.ossdiscovery.data.model

import kotlinx.serialization.Serializable

@Serializable
data class AndroidAsset(
    val name: String,
    val size: Long = 0,
    val downloadUrl: String? = null,
)

@Serializable
data class ReleaseSummary(
    val hasRelease: Boolean = false,
    val tagName: String? = null,
    val publishedAt: String? = null,
    val assetCount: Int = 0,
    val androidAssetCount: Int = 0,
    val androidAssets: List<AndroidAsset> = emptyList(),
    val otherAssetCount: Int = 0,
)

@Serializable
data class ReadmeSignals(
    val hasReadme: Boolean = false,
    val lengthChars: Int = 0,
    val headings: Int = 0,
    val hasCodeOrLink: Boolean = false,
)

@Serializable
data class RepoScore(
    val total: Double,
    val version: String,
    val components: Map<String, Double> = emptyMap(),
)

data class RepoSummary(
    val fullName: String,
    val name: String,
    val owner: String,
    val description: String?,
    val stars: Int,
    val language: String?,
    val topics: List<String>,
    val license: String?,
    val pushedAt: String?,
    val htmlUrl: String,
    val descriptionZh: String? = null,
    val forks: Int = 0,
    val licenseName: String? = null,
    val createdAt: String? = null,
    val archived: Boolean = false,
    val category: String = "all",
    val score: RepoScore? = null,
    val riskFlags: List<String> = emptyList(),
    val releaseSummary: ReleaseSummary? = null,
    val readmeSignals: ReadmeSignals? = null,
)
