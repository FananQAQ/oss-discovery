package com.lion.ossdiscovery.data.repository

import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.local.CustomProjectDao
import com.lion.ossdiscovery.data.local.toEntity
import com.lion.ossdiscovery.data.local.toModel
import com.lion.ossdiscovery.data.model.CustomProject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface CustomProjectRepository {
    val projects: Flow<List<CustomProject>>
    suspend fun addProject(fullName: String, htmlUrl: String, description: String?, tags: List<String>, note: String)
    suspend fun updateProject(project: CustomProject)
    suspend fun deleteProject(project: CustomProject)
}

class DefaultCustomProjectRepository(
    private val dao: CustomProjectDao,
    private val timeProvider: TimeProvider,
) : CustomProjectRepository {
    override val projects: Flow<List<CustomProject>> =
        dao.observeAll().map { entities -> entities.map { it.toModel() } }

    override suspend fun addProject(
        fullName: String,
        htmlUrl: String,
        description: String?,
        tags: List<String>,
        note: String,
    ) {
        val now = timeProvider.nowMillis()
        dao.insert(
            CustomProject(
                fullName = fullName,
                htmlUrl = htmlUrl,
                description = description,
                tags = tags,
                note = note,
                createdAt = now,
                updatedAt = now,
            ).toEntity(),
        )
    }

    override suspend fun updateProject(project: CustomProject) {
        dao.update(project.copy(updatedAt = timeProvider.nowMillis()).toEntity())
    }

    override suspend fun deleteProject(project: CustomProject) {
        dao.delete(project.toEntity())
    }
}
