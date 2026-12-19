package com.lion.ossdiscovery.ui.discover

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lion.ossdiscovery.data.local.AppDatabase
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.remote.GithubApiFactory
import com.lion.ossdiscovery.data.repository.DataStoreUserPreferencesRepository
import com.lion.ossdiscovery.data.repository.DefaultRepoRepository
import com.lion.ossdiscovery.data.repository.RepoRepository
import com.lion.ossdiscovery.data.repository.UserPreferencesRepository
import com.lion.ossdiscovery.data.seed.AssetSeedDataSource
import com.lion.ossdiscovery.data.seed.SeedDataSource
import com.lion.ossdiscovery.testing.MainDispatcherRule
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiscoverViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: AppDatabase
    private lateinit var repoRepository: RepoRepository
    private lateinit var preferencesRepository: UserPreferencesRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        val json = Json { ignoreUnknownKeys = true }
        repoRepository = DefaultRepoRepository(
            repoDao = database.repoDao(),
            seedDataSource = AssetSeedDataSource(context, json),
            githubApi = GithubApiFactory.create("https://api.github.com/", json),
            timeProvider = FixedTimeProvider,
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
    fun `launch loads featured sample projects and shows the hint`() = runTest {
        val viewModel = DiscoverViewModel(repoRepository, preferencesRepository)

        val state = viewModel.uiState.first { !it.isLoading }

        assertEquals("精选", state.selectedCategory)
        assertTrue(state.hintVisible)
        assertNull(state.errorMessage)
        assertEquals(6, state.projects.size)
        assertTrue(state.projects.any { it.fullName == "immich-app/immich" })
        assertTrue(state.projects.all { it.description != null })
    }

    @Test
    fun `launch seeds sample repositories into the local database`() = runTest {
        DiscoverViewModel(repoRepository, preferencesRepository)
            .uiState.first { !it.isLoading }

        val stored = database.repoDao().getAll()

        assertEquals(6, stored.size)
        assertEquals("immich-app/immich", stored.first().fullName)
        assertEquals(0, stored.first().position)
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
        assertEquals(6, state.projects.size)
    }

    @Test
    fun `seed loading failure surfaces an error message`() = runTest {
        val failingSeedSource = object : SeedDataSource {
            override suspend fun loadSampleSeeds(): List<RepoSummary> =
                throw IllegalStateException("seed unavailable")
        }
        val failingRepository = DefaultRepoRepository(
            repoDao = database.repoDao(),
            seedDataSource = failingSeedSource,
            githubApi = GithubApiFactory.create(
                "https://api.github.com/",
                Json { ignoreUnknownKeys = true },
            ),
            timeProvider = FixedTimeProvider,
        )
        val viewModel = DiscoverViewModel(failingRepository, preferencesRepository)

        val state = viewModel.uiState.first { !it.isLoading && it.errorMessage != null }

        assertNotNull(state.errorMessage)
        assertEquals("加载精选项目失败，请稍后重试", state.errorMessage)
        assertTrue(state.projects.isEmpty())
    }

    private object FixedTimeProvider : TimeProvider {
        override fun nowMillis(): Long = 1_700_000_000_000L
    }
}
