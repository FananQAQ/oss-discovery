package com.lion.ossdiscovery.data.repository

import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.local.RepoDao
import com.lion.ossdiscovery.data.local.toEntity
import com.lion.ossdiscovery.data.local.toSummary
import com.lion.ossdiscovery.data.model.RepoCategory
import com.lion.ossdiscovery.data.model.RepoCategoryIds
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.remote.GithubApi
import com.lion.ossdiscovery.data.seed.SeedDataSource

interface RepoRepository {
    suspend fun getCategories(): List<RepoCategory>
    suspend fun getReposByCategory(categoryId: String): List<RepoSummary>
}

class DefaultRepoRepository(
    private val repoDao: RepoDao,
    private val seedDataSource: SeedDataSource,
    @Suppress("unused")
    private val githubApi: GithubApi,
    private val timeProvider: TimeProvider,
) : RepoRepository {
    private var seeded = false

    override suspend fun getCategories(): List<RepoCategory> = seedDataSource.loadCategories()

    override suspend fun getReposByCategory(categoryId: String): List<RepoSummary> {
        ensureSeeded()
        val entities = if (categoryId == RepoCategoryIds.ALL) {
            repoDao.getAll()
        } else {
            repoDao.getByCategory(categoryId)
        }
        return entities.map { it.toSummary() }
    }

    private suspend fun ensureSeeded() {
        if (seeded) return
        val seeds = seedDataSource.loadSeedRepos()
        val now = timeProvider.nowMillis()
        repoDao.upsertAll(
            seeds.mapIndexed { index, repo ->
                repo.toEntity(position = index, fetchedAt = now)
            },
        )
        seeded = true
    }
}
