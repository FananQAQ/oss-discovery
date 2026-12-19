package com.lion.ossdiscovery.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.lion.ossdiscovery.data.model.RepoSummary

@Entity(tableName = "repos")
data class RepoEntity(
    @PrimaryKey val fullName: String,
    val name: String,
    val owner: String,
    val description: String?,
    val stars: Int,
    val language: String?,
    val topics: List<String>,
    val license: String?,
    val pushedAt: String?,
    val htmlUrl: String,
    val position: Int,
    val fetchedAt: Long,
)

fun RepoSummary.toEntity(position: Int, fetchedAt: Long): RepoEntity = RepoEntity(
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
    position = position,
    fetchedAt = fetchedAt,
)

fun RepoEntity.toSummary(): RepoSummary = RepoSummary(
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
