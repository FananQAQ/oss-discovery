package com.lion.ossdiscovery.ui.discover

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.local.AppDatabase
import com.lion.ossdiscovery.data.model.RepoCategory
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.remote.GithubApi
import com.lion.ossdiscovery.data.remote.GithubRepoDto
import com.lion.ossdiscovery.data.remote.GithubSearchResponseDto
import com.lion.ossdiscovery.data.repository.DataStoreUserPreferencesRepository
import com.lion.ossdiscovery.data.repository.DefaultRepoRepository
import com.lion.ossdiscovery.data.repository.RepoRepository
import com.lion.ossdiscovery.data.repository.UserPreferencesRepository
import com.lion.ossdiscovery.data.seed.AssetSeedDataSource
import com.lion.ossdiscovery.data.seed.SeedDataSource
import com.lion.ossdiscovery.testing.MainDispatcherRule
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiscoverViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var json: Json
    private lateinit var repoRepository: RepoRepository
    private lateinit var preferencesRepository: UserPreferencesRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        json = Json { ignoreUnknownKeys = true }
        repoRepository = DefaultRepoRepository(
            repoDao = database.repoDao(),
            githubCacheDao = database.githubCacheDao(),
            seedDataSource = AssetSeedDataSource(context, json),
            githubApi = OfflineGithubApi,
            timeProvider = FixedTimeProvider,
            json = json,
            searchRequestIntervalMillis = 0L,
        )
        val preferencesFile = File(
            context.cacheDir,
            "test_preferences_${UUID.randomUUID()}.preferences_pb",
        )
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(mainDispatcherRule.testDispatcher + SupervisorJob()),
            produceFile = { preferencesFile },
        )
        preferencesRepository = DataStoreUserPreferencesRepository(dataStore)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `launch loads six categories and curated projects with Chinese descriptions`() = runTest {
        val viewModel = DiscoverViewModel(repoRepository, preferencesRepository)

        val state = viewModel.uiState.first { !it.isLoading }

        assertEquals(
            listOf("curated", "hot", "ai", "android", "devtools", "all"),
            state.categories.map { it.id },
        )
        assertEquals(
            listOf("精选", "热门走红", "AI", "Android", "开发工具", "全部"),
            state.categories.map { it.label },
        )
        assertEquals("curated", state.selectedCategoryId)
        assertEquals("精选", state.selectedCategory?.label)
        assertTrue(state.hintVisible)
        assertNull(state.errorMessage)
        assertEquals(120, state.projects.size)
        assertTrue(state.projects.all { it.category == "curated" })
        assertTrue(state.projects.all { !it.descriptionZh.isNullOrBlank() })
        assertTrue(state.projects.all { it.description != null })

        val first = state.projects.first()
        assertEquals("immich-app/immich", first.fullName)
        assertTrue(first.descriptionZh.orEmpty().contains("照片"))
        assertNotNull(first.score)
        assertEquals("1.0.0", first.score?.version)
        assertEquals(5, first.score?.components?.size)
        assertTrue(first.releaseSummary?.hasRelease == true)
        assertTrue((first.releaseSummary?.androidAssetCount ?: 0) > 0)
        assertTrue(first.readmeSignals?.hasReadme == true)
    }

    @Test
    fun `launch seeds all repositories into the local database`() = runTest {
        DiscoverViewModel(repoRepository, preferencesRepository)
            .uiState.first { !it.isLoading }

        val stored = database.repoDao().getAll()

        assertEquals(600, stored.size)
        assertEquals(600, stored.map { it.fullName }.toSet().size)
        assertEquals((0 until 600).toList(), stored.map { it.position })
        assertEquals(120, stored.count { it.category == "curated" })
        assertEquals(120, stored.count { it.category == "hot" })
        assertEquals(120, stored.count { it.category == "ai" })
        assertEquals(120, stored.count { it.category == "android" })
        assertEquals(120, stored.count { it.category == "devtools" })
        assertEquals(0, stored.count { it.category == "all" })
        assertEquals("immich-app/immich", stored.first().fullName)
        assertEquals(0, stored.first().position)
    }

    @Test
    fun `switching categories shows balanced disjoint lists and deduplicated all`() = runTest {
        val viewModel = DiscoverViewModel(repoRepository, preferencesRepository)
        val initial = viewModel.uiState.first { !it.isLoading }
        val curatedNames = initial.projects.map { it.fullName }.toSet()
        assertEquals(120, curatedNames.size)
        val seen = curatedNames.toMutableSet()

        for (categoryId in listOf("hot", "ai", "android", "devtools")) {
            viewModel.selectCategory(categoryId)
            val state = viewModel.uiState.first {
                !it.isLoading && it.selectedCategoryId == categoryId
            }
            assertNull(state.errorMessage)
            assertEquals(120, state.projects.size)
            assertTrue(state.projects.all { it.category == categoryId })
            assertTrue(state.projects.all { it.descriptionZh == null })
            assertTrue(state.projects.none { it.fullName in seen })
            seen += state.projects.map { it.fullName }
        }
        assertEquals(600, seen.size)

        viewModel.selectCategory("all")
        val allState = viewModel.uiState.first {
            !it.isLoading && it.selectedCategoryId == "all"
        }
        assertEquals(600, allState.projects.size)
        assertEquals(600, allState.projects.map { it.fullName }.toSet().size)
        assertEquals(seen, allState.projects.map { it.fullName }.toSet())
        assertEquals(
            curatedNames,
            allState.projects.filter { it.descriptionZh != null }.map { it.fullName }.toSet(),
        )
        assertEquals("immich-app/immich", allState.projects.first().fullName)

        viewModel.selectCategory("curated")
        val backToCurated = viewModel.uiState.first {
            !it.isLoading && it.selectedCategoryId == "curated"
        }
        assertEquals(120, backToCurated.projects.size)
        assertEquals(curatedNames, backToCurated.projects.map { it.fullName }.toSet())
    }

    @Test
    fun `dismissing the hint persists and hides it on the next launch`() = runTest {
        val firstViewModel = DiscoverViewModel(repoRepository, preferencesRepository)
        firstViewModel.uiState.first { !it.isLoading }
        assertTrue(firstViewModel.uiState.value.hintVisible)

        firstViewModel.dismissHint()
        assertTrue(preferencesRepository.hintDismissed.first { it })

        val secondViewModel = DiscoverViewModel(repoRepository, preferencesRepository)
        val state = secondViewModel.uiState.first { !it.isLoading && !it.hintVisible }
        assertFalse(state.hintVisible)
        assertEquals("curated", state.selectedCategoryId)
        assertEquals(120, state.projects.size)
    }

    @Test
    fun `project loading failure surfaces an error message`() = runTest {
        val categories = repoRepository.getCategories()
        val failingSeedSource = object : SeedDataSource {
            override suspend fun loadCategories(): List<RepoCategory> = categories
            override suspend fun loadSeedRepos(): List<RepoSummary> =
                throw IllegalStateException("seed unavailable")
        }
        val failingRepository = DefaultRepoRepository(
            repoDao = database.repoDao(),
            githubCacheDao = database.githubCacheDao(),
            seedDataSource = failingSeedSource,
            githubApi = OfflineGithubApi,
            timeProvider = FixedTimeProvider,
            json = json,
            searchRequestIntervalMillis = 0L,
        )
        val viewModel = DiscoverViewModel(failingRepository, preferencesRepository)

        val state = viewModel.uiState.first { !it.isLoading && it.errorMessage != null }

        assertEquals("加载项目失败，请稍后重试", state.errorMessage)
        assertEquals("curated", state.selectedCategoryId)
        assertEquals(6, state.categories.size)
        assertTrue(state.projects.isEmpty())
    }

    @Test
    fun `category loading failure surfaces an error message`() = runTest {
        val failingSeedSource = object : SeedDataSource {
            override suspend fun loadCategories(): List<RepoCategory> =
                throw IllegalStateException("categories unavailable")
            override suspend fun loadSeedRepos(): List<RepoSummary> = emptyList()
        }
        val failingRepository = DefaultRepoRepository(
            repoDao = database.repoDao(),
            githubCacheDao = database.githubCacheDao(),
            seedDataSource = failingSeedSource,
            githubApi = OfflineGithubApi,
            timeProvider = FixedTimeProvider,
            json = json,
            searchRequestIntervalMillis = 0L,
        )
        val viewModel = DiscoverViewModel(failingRepository, preferencesRepository)

        val state = viewModel.uiState.first { !it.isLoading && it.errorMessage != null }

        assertEquals("加载分类失败，请稍后重试", state.errorMessage)
        assertTrue(state.categories.isEmpty())
        assertTrue(state.projects.isEmpty())
    }

    private object FixedTimeProvider : TimeProvider {
        override fun nowMillis(): Long = 1_700_000_000_000L
    }

    private object OfflineGithubApi : GithubApi {
        override suspend fun getRepository(owner: String, repo: String): GithubRepoDto =
            throw IOException("offline")

        override suspend fun searchRepositories(
            query: String,
            sort: String,
            order: String,
            perPage: Int,
            page: Int,
            ifNoneMatch: String?,
        ): Response<GithubSearchResponseDto> = throw IOException("offline")

        override suspend fun getReadme(
            owner: String,
            repo: String,
            accept: String,
            ifNoneMatch: String?,
        ): Response<ResponseBody> = throw IOException("offline")
    }
}
