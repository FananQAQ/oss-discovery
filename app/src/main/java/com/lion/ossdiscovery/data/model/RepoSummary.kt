package com.lion.ossdiscovery.data.model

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
)
