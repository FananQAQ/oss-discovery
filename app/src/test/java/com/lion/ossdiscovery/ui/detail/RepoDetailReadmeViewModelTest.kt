package com.lion.ossdiscovery.ui.detail

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lion.ossdiscovery.core.clipboard.LinkClipboard
import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.local.AppDatabase
import com.lion.ossdiscovery.data.remote.GithubApi
import com.lion.ossdiscovery.data.remote.GithubApiFactory
import com.lion.ossdiscovery.data.repository.DefaultRepoRepository
import com.lion.ossdiscovery.data.repository.RepoRepository
import com.lion.ossdiscovery.data.seed.AssetSeedDataSource
import com.lion.ossdiscovery.testing.MainDispatcherRule
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class RepoDetailReadmeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var server: MockWebServer
    private lateinit var clock: MutableTimeProvider
    private lateinit var repository: RepoRepository
    private lateinit var linkClipboard: FakeLinkClipboard
    private val json = Json { ignoreUnknownKeys = true }
    private val baseTime = 1_700_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        server = MockWebServer()
        server.start()
        clock = MutableTimeProvider(baseTime)
        linkClipboard = FakeLinkClipboard()
        val api = GithubApiFactory.create(server.url("/").toString(), json)
        repository = buildRepository(api)
    }

    @After
    fun tearDown() {
        server.shutdown()
        database.close()
    }

    private fun buildRepository(api: GithubApi): RepoRepository = DefaultRepoRepository(
        repoDao = database.repoDao(),
        githubCacheDao = database.githubCacheDao(),
        seedDataSource = AssetSeedDataSource(context, json),
        githubApi = api,
        timeProvider = clock,
        json = json,
        searchRequestIntervalMillis = 0L,
    )

    private fun viewModel(fullName: String = "immich-app/immich"): RepoDetailViewModel =
        RepoDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("fullName" to fullName)),
            repoRepository = repository,
            linkClipboard = linkClipboard,
        )

    @Test
    fun `readme is collapsed by default and loads lazily without token`() = runTest {
        val body = "# Immich\n\nA [docs](https://immich.app/docs) link.\n\n" +
            "![cover](https://example.com/cover.png)"
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("ETag", "\"readme-1\"")
                .setHeader("Content-Type", "text/plain; charset=utf-8")
                .setBody(body),
        )
        val viewModel = viewModel()

        val initial = viewModel.uiState.first { !it.isLoading }
        assertEquals(DetailContentMode.SUMMARY, initial.contentMode)
        assertNull(initial.readmeMarkdown)
        assertEquals(0, server.requestCount)

        viewModel.showReadme()
        val state = viewModel.uiState.first {
            it.contentMode == DetailContentMode.README &&
                !it.isReadmeLoading &&
                it.readmeMarkdown != null
        }

        assertTrue(state.readmeMarkdown!!.contains("# Immich"))
        assertTrue(state.readmeMarkdown!!.contains("[图片：cover]"))
        assertFalse(state.readmeMarkdown!!.contains("https://example.com/cover.png"))
        assertEquals(listOf(ReadmeLinkUi("docs", "https://immich.app/docs")), state.readmeLinks)
        assertFalse(state.readmeFromCache)
        assertEquals(1, server.requestCount)

        val request = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/repos/immich-app/immich/readme", request.path)
        assertTrue(request.getHeader("Accept")!!.contains("raw", ignoreCase = true))
        assertNull(request.getHeader("Authorization"))
    }

    @Test
    fun `readme cached for 24 hours then revalidated with etag`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("ETag", "\"readme-1\"")
                .setBody("v1 readme"),
        )
        val firstViewModel = viewModel()
        firstViewModel.uiState.first { !it.isLoading }
        firstViewModel.showReadme()
        val first = firstViewModel.uiState.first {
            it.readmeMarkdown != null && !it.isReadmeLoading
        }
        assertEquals("v1 readme", first.readmeMarkdown)
        assertEquals(1, server.requestCount)

        val secondViewModel = viewModel()
        secondViewModel.uiState.first { !it.isLoading }
        secondViewModel.showReadme()
        val cached = secondViewModel.uiState.first {
            it.readmeMarkdown != null && !it.isReadmeLoading
        }
        assertEquals("v1 readme", cached.readmeMarkdown)
        assertTrue(cached.readmeFromCache)
        assertEquals(1, server.requestCount)

        clock.nowMillis = baseTime + DefaultRepoRepository.DEFAULT_README_CACHE_TTL_MILLIS + 1_000L
        server.enqueue(MockResponse().setResponseCode(304))
        val thirdViewModel = viewModel()
        thirdViewModel.uiState.first { !it.isLoading }
        thirdViewModel.showReadme()
        val revalidated = thirdViewModel.uiState.first {
            it.readmeMarkdown != null && !it.isReadmeLoading
        }
        assertEquals("v1 readme", revalidated.readmeMarkdown)
        assertTrue(revalidated.readmeFromCache)
        assertEquals(2, server.requestCount)

        val firstRequest = server.takeRequest(2, TimeUnit.SECONDS)!!
        val secondRequest = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertNull(firstRequest.getHeader("If-None-Match"))
        assertEquals("\"readme-1\"", secondRequest.getHeader("If-None-Match"))
    }

    @Test
    fun `offline readme failure degrades to repo description with actionable hint`() = runTest {
        val realApi = GithubApiFactory.create(server.url("/").toString(), json)
        val offlineApi = object : GithubApi by realApi {
            override suspend fun getReadme(
                owner: String,
                repo: String,
                accept: String,
                ifNoneMatch: String?,
            ): Response<ResponseBody> = throw IOException("offline")
        }
        repository = buildRepository(offlineApi)
        val viewModel = viewModel()
        viewModel.uiState.first { !it.isLoading }

        viewModel.showReadme()
        val state = viewModel.uiState.first {
            it.contentMode == DetailContentMode.README &&
                it.readmeErrorMessage != null &&
                !it.isReadmeLoading
        }

        assertNull(state.readmeMarkdown)
        assertEquals(README_OFFLINE_ERROR, state.readmeErrorMessage)
        assertTrue(state.readmeErrorMessage!!.contains("仓库描述"))
        assertTrue(requireNotNull(state.repo).description!!.isNotBlank())
    }

    @Test
    fun `rate limited readme shows actionable quota hint`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "120"),
        )
        val viewModel = viewModel()
        viewModel.uiState.first { !it.isLoading }

        viewModel.showReadme()
        val state = viewModel.uiState.first {
            it.readmeErrorMessage != null && !it.isReadmeLoading
        }

        assertEquals(README_RATE_LIMIT_ERROR, state.readmeErrorMessage)
        assertTrue(state.readmeErrorMessage!!.contains("PAT"))
        assertNull(state.readmeMarkdown)
    }

    @Test
    fun `missing readme shows not found hint`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        val viewModel = viewModel()
        viewModel.uiState.first { !it.isLoading }

        viewModel.showReadme()
        val state = viewModel.uiState.first {
            it.readmeErrorMessage != null && !it.isReadmeLoading
        }

        assertEquals(README_NOT_FOUND_ERROR, state.readmeErrorMessage)
        assertNull(state.readmeMarkdown)
    }

    @Test
    fun `switching between summary and readme keeps loaded content without refetch`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("hello readme"))
        val viewModel = viewModel()
        viewModel.uiState.first { !it.isLoading }
        viewModel.showReadme()
        viewModel.uiState.first { it.readmeMarkdown != null && !it.isReadmeLoading }

        viewModel.showSummary()
        val summaryState = viewModel.uiState.value
        assertEquals(DetailContentMode.SUMMARY, summaryState.contentMode)
        assertEquals("hello readme", summaryState.readmeMarkdown)

        viewModel.showReadme()
        val readmeState = viewModel.uiState.first {
            it.contentMode == DetailContentMode.README
        }
        assertEquals("hello readme", readmeState.readmeMarkdown)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `readme parser strips image urls and exposes only markdown links`() {
        val markdown = "![alt](https://example.com/pic.png) and [Docs](https://example.com/docs)"
        val sanitized = sanitizeReadmeMarkdown(markdown)

        assertEquals("[图片：alt] and [Docs](https://example.com/docs)", sanitized)
        assertFalse(sanitized.contains("https://example.com/pic.png"))
        assertEquals(
            listOf(ReadmeLinkUi("Docs", "https://example.com/docs")),
            extractReadmeLinks(sanitized),
        )
    }

    private class FakeLinkClipboard : LinkClipboard {
        override fun copy(label: String, text: String) = Unit
    }

    private class MutableTimeProvider(var nowMillis: Long) : TimeProvider {
        override fun nowMillis(): Long = nowMillis
    }
}
