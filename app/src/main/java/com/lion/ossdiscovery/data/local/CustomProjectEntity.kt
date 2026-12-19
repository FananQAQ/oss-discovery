package com.lion.ossdiscovery.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.lion.ossdiscovery.data.model.CustomProject

@Entity(tableName = "custom_projects")
data class CustomProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fullName: String,
    val htmlUrl: String,
    val description: String?,
    val tags: List<String>,
    val note: String,
    val createdAt: Long,
    val updatedAt: Long,
)

fun CustomProjectEntity.toModel(): CustomProject = CustomProject(
    id = id,
    fullName = fullName,
    htmlUrl = htmlUrl,
    description = description,
    tags = tags,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun CustomProject.toEntity(): CustomProjectEntity = CustomProjectEntity(
    id = id,
    fullName = fullName,
    htmlUrl = htmlUrl,
    description = description,
    tags = tags,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
