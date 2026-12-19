package com.lion.ossdiscovery.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.lion.ossdiscovery.data.model.ReadmeSignals
import com.lion.ossdiscovery.data.model.ReleaseSummary
import com.lion.ossdiscovery.data.model.RepoScore
import com.lion.ossdiscovery.data.model.RepoSummary
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val entityJson = Json { ignoreUnknownKeys = true }

@Entity(tableName = "repos")
data class RepoEntity(
    @PrimaryKey val fullName: String,
    val name: String,
    val owner: String,
    val description: String?,
    val descriptionZh: String?,
    val stars: Int,
    val forks: Int,
    val language: String?,
    val topics: List<String>,
    val license: String?,
    val licenseName: String?,
    val pushedAt: String?,
    val createdAt: String?,
    val htmlUrl: String,
    val archived: Boolean,
    val category: String,
    val scoreTotal: Double?,
    val scoreVersion: String?,
    val scoreComponentsJson: String?,
    val riskFlags: List<String>,
    val releaseJson: String?,
    val readmeSignalsJson: String?,
    val position: Int,
    val fetchedAt: Long,
)

fun RepoSummary.toEntity(position: Int, fetchedAt: Long): RepoEntity = RepoEntity(
    fullName = fullName,
    name = name,
    owner = owner,
    description = description,
    descriptionZh = descriptionZh,
    stars = stars,
    forks = forks,
    language = language,
    topics = topics,
    license = license,
    licenseName = licenseName,
    pushedAt = pushedAt,
    createdAt = createdAt,
    htmlUrl = htmlUrl,
    archived = archived,
    category = category,
    scoreTotal = score?.total,
    scoreVersion = score?.version,
    scoreComponentsJson = score?.let { entityJson.encodeToString(it.components) },
    riskFlags = riskFlags,
    releaseJson = releaseSummary?.let { entityJson.encodeToString(it) },
    readmeSignalsJson = readmeSignals?.let { entityJson.encodeToString(it) },
    position = position,
    fetchedAt = fetchedAt,
)

fun RepoEntity.toSummary(): RepoSummary = RepoSummary(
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
    score = scoreVersion?.let { version ->
        RepoScore(
            total = scoreTotal ?: 0.0,
            version = version,
            components = scoreComponentsJson?.let { value ->
                runCatching { entityJson.decodeFromString<Map<String, Double>>(value) }.getOrNull()
            }.orEmpty(),
        )
    },
    riskFlags = riskFlags,
    releaseSummary = releaseJson?.let { value ->
        runCatching { entityJson.decodeFromString<ReleaseSummary>(value) }.getOrNull()
    },
    readmeSignals = readmeSignalsJson?.let { value ->
        runCatching { entityJson.decodeFromString<ReadmeSignals>(value) }.getOrNull()
    },
)
