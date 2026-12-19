package com.lion.ossdiscovery.ui.discover

import com.lion.ossdiscovery.data.model.CategoryRefreshResult
import com.lion.ossdiscovery.data.model.ReadmeResult
import com.lion.ossdiscovery.data.model.RefreshFailure
import com.lion.ossdiscovery.data.model.RepoCategory
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.repository.RepoRepository
import com.lion.ossdiscovery.data.repository.UserPreferencesRepository
import com.lion.ossdiscovery.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DiscoverRefreshViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `launch loads cached projects then auto refreshes and updates projects and time`() = runTest {
        val repository = FakeRepoRepository()
        val viewModel = DiscoverViewModel(repository, FakePreferencesRepository())

        val state = viewModel.uiState.first {
            !it.isRefreshing && it.projects.firstOrNull()?.fullName == "new/repo"
        }

        assertEquals(listOf(RefreshCall("curated", false)), repository.refreshCalls)
        assertEquals(1234L, state.lastUpdatedAtMillis)
        assertEquals("new/repo", state.projects.first().fullName)
        assertNull(state.refreshMessage)
    }

    @Test
    fun `offline refresh keeps cached projects and shows offline notice`() = runTest {
        val repository = FakeRepoRepository()
        repository.refreshResult = CategoryRefreshResult.Failed(RefreshFailure.OFFLINE)
        val viewModel = DiscoverViewModel(repository, FakePreferencesRepository())

        val state = viewModel.uiState.first { !it.isRefreshing && it.refreshMessage != null }

        assertEquals(DiscoverViewModel.OFFLINE_NOTICE, state.refreshMessage)
        assertEquals("seed/repo", state.projects.first().fullName)
        assertNull(state.errorMessage)
        assertFalse(state.isRefreshing)
    }

    @Test
    fun `rate limited refresh shows rate limit notice`() = runTest {
        val repository = FakeRepoRepository()
        repository.refreshResult = CategoryRefreshResult.Failed(RefreshFailure.RATE_LIMITED)
        val viewModel = DiscoverViewModel(repository, FakePreferencesRepository())

        val state = viewModel.uiState.first { !it.isRefreshing && it.refreshMessage != null }

        assertEquals(DiscoverViewModel.RATE_LIMIT_NOTICE, state.refreshMessage)
        assertEquals("seed/repo", state.projects.first().fullName)
    }

    @Test
    fun `pull to refresh requests forced refresh and reloads projects`() = runTest {
        val repository = FakeRepoRepository()
        val viewModel = DiscoverViewModel(repository, FakePreferencesRepository())
        viewModel.uiState.first {
            !it.isRefreshing && it.projects.firstOrNull()?.fullName == "new/repo"
        }
        repository.refreshCalls.clear()
        repository.refreshedRepos = listOf(repo("forced/repo"))
        repository.updatedAt = 5678L

        viewModel.refresh()

        val state = viewModel.uiState.first {
            !it.isRefreshing && it.projects.firstOrNull()?.fullName == "forced/repo"
        }
        assertEquals(listOf(RefreshCall("curated", true)), repository.refreshCalls)
        assertEquals(5678L, state.lastUpdatedAtMillis)
        assertEquals("forced/repo", state.projects.first().fullName)
    }

    private data class RefreshCall(val categoryId: String, val force: Boolean)

    private class FakeRepoRepository : RepoRepository {
        val refreshCalls = mutableListOf<RefreshCall>()
        var refreshResult: CategoryRefreshResult =
            CategoryRefreshResult.Updated(updatedAtMillis = 1234L)
        var refreshedRepos: List<RepoSummary> = listOf(repo("new/repo"))
        var updatedAt: Long = 1234L
        private var refreshed = false

        override suspend fun getCategories(): List<RepoCategory> = listOf(
            RepoCategory("curated", "精选", "curated", "编辑精选"),
            RepoCategory("ai", "AI", "ai", "AI"),
        )

        override suspend fun getReposByCategory(categoryId: String): List<RepoSummary> =
            if (refreshed && categoryId == "curated") {
                refreshedRepos
            } else {
                listOf(repo("seed/repo")).filter { it.category == categoryId }
            }

        override suspend fun getRepo(fullName: String): RepoSummary? =
            (if (refreshed) refreshedRepos else listOf(repo("seed/repo")))
                .firstOrNull { it.fullName == fullName }

        override suspend fun getLastRefreshedAt(categoryId: String): Long? =
            if (refreshed && categoryId == "curated") updatedAt else null

        override suspend fun refreshCategory(
            categoryId: String,
            force: Boolean,
        ): CategoryRefreshResult {
            refreshCalls += RefreshCall(categoryId, force)
            if (refreshResult is CategoryRefreshResult.Updated) {
                refreshed = true
            }
            return refreshResult
        }

        override suspend fun getReadme(fullName: String, force: Boolean): ReadmeResult =
            ReadmeResult.Failed(com.lion.ossdiscovery.data.model.ReadmeFailure.OFFLINE)
    }

    private class FakePreferencesRepository : UserPreferencesRepository {
        private val dismissed = MutableStateFlow(false)
        override val hintDismissed: Flow<Boolean> = dismissed
        override suspend fun setHintDismissed(dismissed: Boolean) {
            this.dismissed.value = dismissed
        }
    }

    private companion object {
        fun repo(fullName: String, category: String = "curated"): RepoSummary = RepoSummary(
            fullName = fullName,
            name = fullName.substringAfter("/"),
            owner = fullName.substringBefore("/"),
            description = "desc",
            stars = 1000,
            language = "Kotlin",
            topics = listOf("android"),
            license = "MIT",
            pushedAt = "2024-06-01T00:00:00Z",
            htmlUrl = "https://github.com/$fullName",
            category = category,
        )
    }
}
