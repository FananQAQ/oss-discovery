package com.lion.ossdiscovery.data.repository

import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.local.RepoDao
import com.lion.ossdiscovery.data.local.toEntity
import com.lion.ossdiscovery.data.local.toSummary
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.remote.GithubApi
import com.lion.ossdiscovery.data.seed.SeedDataSource

interface RepoRepository {
    suspend fun getFeaturedRepos(): List<RepoSummary>
}

class DefaultRepoRepository(
    private val repoDao: RepoDao,
    private val seedDataSource: SeedDataSource,
    @Suppress("unused")
    private val githubApi: GithubApi,
    private val timeProvider: TimeProvider,
) : RepoRepository {
    override suspend fun getFeaturedRepos(): List<RepoSummary> {
        if (repoDao.count() == 0) {
            val seeds = seedDataSource.loadSampleSeeds()
            val now = timeProvider.nowMillis()
            repoDao.upsertAll(
                seeds.mapIndexed { index, repo ->
                    repo.toEntity(position = index, fetchedAt = now)
                },
            )
        }
        return repoDao.getAll().map { it.toSummary() }
    }
}
