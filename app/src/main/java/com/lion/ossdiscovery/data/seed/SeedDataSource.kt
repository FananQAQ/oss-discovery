package com.lion.ossdiscovery.data.seed

import android.content.Context
import com.lion.ossdiscovery.data.model.AndroidAsset
import com.lion.ossdiscovery.data.model.CategoryConfig
import com.lion.ossdiscovery.data.model.HotRule
import com.lion.ossdiscovery.data.model.ReadmeSignals
import com.lion.ossdiscovery.data.model.ReleaseSummary
import com.lion.ossdiscovery.data.model.RepoCategory
import com.lion.ossdiscovery.data.model.RepoScore
import com.lion.ossdiscovery.data.model.RepoSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

interface SeedDataSource {
    suspend fun loadCategories(): List<RepoCategory>
    suspend fun loadSeedRepos(): List<RepoSummary>
    suspend fun loadCategoryConfig(): CategoryConfig = CategoryConfig()
}

class AssetSeedDataSource(
    private val context: Context,
    private val json: Json,
) : SeedDataSource {
    override suspend fun loadCategories(): List<RepoCategory> = withContext(Dispatchers.IO) {
        readCurated().categoryConfig.categories.map { dto ->
            RepoCategory(
                id = dto.id,
                label = dto.label,
                kind = dto.kind,
                description = dto.description,
            )
        }
    }

    override suspend fun loadSeedRepos(): List<RepoSummary> = withContext(Dispatchers.IO) {
        val seedFile = json.decodeFromString<SeedFileDto>(readAsset(SEED_ASSET))
        val curatedZh = readCurated().curated.associate { it.fullName to it.descriptionZh }
        seedFile.repos.map { dto -> dto.toSummary(curatedZh[dto.fullName] ?: dto.descriptionZh) }
    }

    override suspend fun loadCategoryConfig(): CategoryConfig = withContext(Dispatchers.IO) {
        val curatedFile = readCurated()
        val config = curatedFile.categoryConfig
        CategoryConfig(
            order = config.order,
            perCategoryCount = config.perCategoryCount,
            curatedFullNames = curatedFile.curated
                .filter { it.confirmed }
                .map { it.fullName },
            curatedDescriptions = curatedFile.curated.associate { it.fullName to it.descriptionZh },
            queries = config.categories.associate { it.id to it.queries },
            sources = config.categories.associate { it.id to it.sources },
            hotRule = config.hotRule?.let {
                HotRule(
                    pushedWithinDays = it.pushedWithinDays,
                    minStars = it.minStars,
                    excludeArchived = it.excludeArchived,
                )
            } ?: HotRule(),
        )
    }

    private fun readCurated(): CuratedFileDto =
        json.decodeFromString(readAsset(CURATED_ASSET))

    private fun readAsset(path: String): String =
        context.assets.open(path).bufferedReader().use { it.readText() }

    private companion object {
        const val SEED_ASSET = "seeds/seed.json"
        const val CURATED_ASSET = "seeds/curated.json"
    }
}

@Serializable
private data class SeedFileDto(
    val schemaVersion: Int = 1,
    val generatedAt: String? = null,
    val repos: List<SeedRepoDto> = emptyList(),
)

@Serializable
private data class SeedRepoDto(
    val fullName: String,
    val name: String,
    val owner: String,
    val description: String? = null,
    val descriptionZh: String? = null,
    val stars: Int = 0,
    val forks: Int = 0,
    val language: String? = null,
    val topics: List<String> = emptyList(),
    val license: String? = null,
    val licenseName: String? = null,
    val pushedAt: String? = null,
    val createdAt: String? = null,
    val htmlUrl: String,
    val archived: Boolean = false,
    val category: String = "all",
    val release: ReleaseSummaryDto? = null,
    val readmeSignals: ReadmeSignalsDto? = null,
    val score: RepoScoreDto? = null,
    val riskFlags: List<String> = emptyList(),
)

@Serializable
private data class AndroidAssetDto(
    val name: String,
    val size: Long = 0,
    val downloadUrl: String? = null,
)

@Serializable
private data class ReleaseSummaryDto(
    val hasRelease: Boolean = false,
    val tagName: String? = null,
    val publishedAt: String? = null,
    val assetCount: Int = 0,
    val androidAssetCount: Int = 0,
    val androidAssets: List<AndroidAssetDto> = emptyList(),
    val otherAssetCount: Int = 0,
)

@Serializable
private data class ReadmeSignalsDto(
    val hasReadme: Boolean = false,
    val lengthChars: Int = 0,
    val headings: Int = 0,
    val hasCodeOrLink: Boolean = false,
)

@Serializable
private data class RepoScoreDto(
    val total: Double = 0.0,
    val version: String = "",
    val components: Map<String, Double> = emptyMap(),
)

@Serializable
private data class CuratedFileDto(
    val curated: List<CuratedItemDto> = emptyList(),
    val categoryConfig: CategoryConfigDto = CategoryConfigDto(),
)

@Serializable
private data class CuratedItemDto(
    val fullName: String,
    val descriptionZh: String = "",
    val confirmed: Boolean = false,
)

@Serializable
private data class CategoryConfigDto(
    val order: List<String> = emptyList(),
    val perCategoryCount: Int = 120,
    val categories: List<CategoryDto> = emptyList(),
    val hotRule: HotRuleDto? = null,
)

@Serializable
private data class HotRuleDto(
    val pushedWithinDays: Int = 30,
    val minStars: Int = 1000,
    val excludeArchived: Boolean = true,
)

@Serializable
private data class CategoryDto(
    val id: String,
    val label: String,
    val kind: String = "",
    val description: String = "",
    val queries: List<String> = emptyList(),
    val sources: List<String> = emptyList(),
)

private fun SeedRepoDto.toSummary(descriptionZh: String?): RepoSummary = RepoSummary(
    fullName = fullName,
    name = name,
    owner = owner,
    description = description,
    descriptionZh = descriptionZh,
    stars = stars,
    language = language,
    topics = topics,
    license = license,
    pushedAt = pushedAt,
    htmlUrl = htmlUrl,
    forks = forks,
    licenseName = licenseName,
    createdAt = createdAt,
    archived = archived,
    category = category,
    score = score?.let {
        RepoScore(total = it.total, version = it.version, components = it.components)
    },
    riskFlags = riskFlags,
    releaseSummary = release?.let {
        ReleaseSummary(
            hasRelease = it.hasRelease,
            tagName = it.tagName,
            publishedAt = it.publishedAt,
            assetCount = it.assetCount,
            androidAssetCount = it.androidAssetCount,
            androidAssets = it.androidAssets.map { asset ->
                AndroidAsset(name = asset.name, size = asset.size, downloadUrl = asset.downloadUrl)
            },
            otherAssetCount = it.otherAssetCount,
        )
    },
    readmeSignals = readmeSignals?.let {
        ReadmeSignals(
            hasReadme = it.hasReadme,
            lengthChars = it.lengthChars,
            headings = it.headings,
            hasCodeOrLink = it.hasCodeOrLink,
        )
    },
)
