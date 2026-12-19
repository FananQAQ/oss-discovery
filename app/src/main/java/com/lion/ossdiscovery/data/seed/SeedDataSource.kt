package com.lion.ossdiscovery.data.seed

import android.content.Context
import com.lion.ossdiscovery.data.model.RepoSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

interface SeedDataSource {
    suspend fun loadSampleSeeds(): List<RepoSummary>
}

class AssetSeedDataSource(
    private val context: Context,
    private val json: Json,
) : SeedDataSource {
    override suspend fun loadSampleSeeds(): List<RepoSummary> = withContext(Dispatchers.IO) {
        val text = context.assets.open(SAMPLE_SEED_ASSET).bufferedReader().use { it.readText() }
        json.decodeFromString<SeedFileDto>(text).repos.map { it.toSummary() }
    }

    private companion object {
        const val SAMPLE_SEED_ASSET = "seeds/sample_seeds.json"
    }
}

@Serializable
private data class SeedFileDto(
    val version: String,
    val repos: List<SeedRepoDto>,
)

@Serializable
private data class SeedRepoDto(
    @SerialName("full_name") val fullName: String,
    val name: String,
    val owner: String,
    val description: String? = null,
    val stars: Int = 0,
    val language: String? = null,
    val topics: List<String> = emptyList(),
    val license: String? = null,
    @SerialName("pushed_at") val pushedAt: String? = null,
    @SerialName("html_url") val htmlUrl: String,
)

private fun SeedRepoDto.toSummary(): RepoSummary = RepoSummary(
    fullName = fullName,
    name = name,
    owner = owner,
    description = description,
    stars = stars,
    language = language,
    topics = topics,
    license = license,
    pushedAt = pushedAt,
    htmlUrl = htmlUrl,
)
