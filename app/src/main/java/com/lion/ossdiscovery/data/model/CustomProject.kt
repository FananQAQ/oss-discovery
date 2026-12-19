package com.lion.ossdiscovery.data.model

data class CustomProject(
    val id: Long = 0,
    val fullName: String,
    val htmlUrl: String,
    val description: String? = null,
    val tags: List<String> = emptyList(),
    val note: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)
