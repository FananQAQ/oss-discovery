package com.lion.ossdiscovery.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.local.AppDatabase
import com.lion.ossdiscovery.data.model.CategoryConfig
import com.lion.ossdiscovery.data.model.CategoryRefreshResult
import com.lion.ossdiscovery.data.model.HotRule
import com.lion.ossdiscovery.data.model.RefreshFailure
import com.lion.ossdiscovery.data.model.RepoCategory
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.remote.GithubApi
import com.lion.ossdiscovery.data.remote.GithubApiFactory
import com.lion.ossdiscovery.data.remote.GithubRepoDto
import com.lion.ossdiscovery.data.remote.GithubSearchResponseDto
import com.lion.ossdiscovery.data.seed.SeedDataSource
import java.io.IOException
import java.time.Instant
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.ResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RefreshRepositoryTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var server: MockWebServer
    private lateinit var clock: MutableTimeProvider
    private val json = Json { ignoreUnknownKeys = true }
    private val baseTime: Long = Instant.parse("2024-06-02T00:00:00Z").toEpochMilli()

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
    }

    @After
    fun tearDown() {
        server.shutdown()
        database.close()
    }

    @Test
    fun `curated refresh stores curated order and descriptions and records timestamp`() = runTest {
        server.enqueue(
            MockResponse()
                .setBody(searchResponse("acme/two", "acme/one"))
                .setHeader("ETag", "\"etag-1\""),
        )
        val repository = repository()

        val result = repository.refreshCategory("curated")

        assertEquals(CategoryRefreshResult.Updated(baseTime), result)
        val repos = repository.getReposByCategory("curated")
        assertEquals(listOf("acme/one", "acme/two"), repos.map { it.fullName })
        assertEquals(listOf("第一个", "第二个"), repos.map { it.descriptionZh })
        assertEquals(baseTime, repository.getLastRefreshedAt("curated"))
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("stars", request.requestUrl?.queryParameter("sort"))
        val query = request.requestUrl?.queryParameter("q").orEmpty()
        assertTrue(query.contains("repo:acme/one"))
        assertTrue(query.contains("repo:acme/two"))
    }

    @Test
    fun `fresh category is served from cache without a new request`() = runTest {
        server.enqueue(MockResponse().setBody(searchResponse("acme/one", "acme/two")))
        val repository = repository()
        repository.refreshCategory("curated")

        val second = repository.refreshCategory("curated")

        assertEquals(CategoryRefreshResult.Cached, second)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `stale refresh sends If-None-Match and reuses cached results on 304`() = runTest {
        server.enqueue(
            MockResponse()
                .setBody(searchResponse("acme/one", "acme/two"))
                .setHeader("ETag", "\"etag-1\""),
        )
        server.enqueue(MockResponse().setResponseCode(304))
        val repository = repository()
        repository.refreshCategory("curated")
        val staleNow = baseTime + DefaultRepoRepository.DEFAULT_CACHE_TTL_MILLIS + 1_000L
        clock.nowMillis = staleNow

        val second = repository.refreshCategory("curated")

        assertEquals(CategoryRefreshResult.Updated(staleNow), second)
        assertEquals(2, server.requestCount)
        val first = server.takeRequest(1, TimeUnit.SECONDS)!!
        val secondRequest = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals(null, first.getHeader("If-None-Match"))
        assertEquals("\"etag-1\"", secondRequest.getHeader("If-None-Match"))
        assertEquals(
            listOf("acme/one", "acme/two"),
            repository.getReposByCategory("curated").map { it.fullName },
        )
        assertEquals(staleNow, repository.getLastRefreshedAt("curated"))
    }

    @Test
    fun `forced refresh bypasses fresh cache and replaces cached repos`() = runTest {
        server.enqueue(MockResponse().setBody(searchResponse("acme/one")))
        server.enqueue(MockResponse().setBody(searchResponse("acme/two")))
        val repository = repository()
        repository.refreshCategory("curated")

        val refreshed = repository.refreshCategory("curated", force = true)

        assertTrue(refreshed is CategoryRefreshResult.Updated)
        assertEquals(2, server.requestCount)
        assertEquals(
            listOf("acme/two"),
            repository.getReposByCategory("curated").map { it.fullName },
        )
    }

    @Test
    fun `offline failure keeps cached repos and returns OFFLINE`() = runTest {
        server.enqueue(MockResponse().setBody(searchResponse("acme/one")))
        val online = repository()
        online.refreshCategory("curated")
        val offlineRepository = repository(OfflineGithubApi)

        val result = offlineRepository.refreshCategory("curated", force = true)

        assertEquals(CategoryRefreshResult.Failed(RefreshFailure.OFFLINE), result)
        assertEquals(
            listOf("acme/one"),
            offlineRepository.getReposByCategory("curated").map { it.fullName },
        )
    }

    @Test
    fun `rate limited response maps to RATE_LIMITED failure`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setHeader("X-RateLimit-Remaining", "0")
                .setBody("""{"message":"API rate limit exceeded"}"""),
        )
        val repository = repository()

        val result = repository.refreshCategory("curated")

        assertEquals(CategoryRefreshResult.Failed(RefreshFailure.RATE_LIMITED), result)
    }

    private fun repository(
        api: GithubApi = GithubApiFactory.create(server.url("/").toString(), json),
    ): DefaultRepoRepository = DefaultRepoRepository(
        repoDao = database.repoDao(),
        githubCacheDao = database.githubCacheDao(),
        seedDataSource = seedDataSource,
        githubApi = api,
        timeProvider = clock,
        json = json,
        searchRequestIntervalMillis = 0L,
    )

    private val seedDataSource = object : SeedDataSource {
        override suspend fun loadCategories(): List<RepoCategory> = listOf(
            RepoCategory("curated", "精选", "curated", "编辑精选"),
            RepoCategory("hot", "热门走红", "hot", "热门"),
            RepoCategory("ai", "AI", "ai", "AI"),
            RepoCategory("all", "全部", "all", "全部"),
        )

        override suspend fun loadSeedRepos(): List<RepoSummary> = emptyList()

        override suspend fun loadCategoryConfig(): CategoryConfig = CategoryConfig(
            order = listOf("curated", "hot", "ai", "all"),
            perCategoryCount = 2,
            curatedFullNames = listOf("acme/one", "acme/two"),
            curatedDescriptions = mapOf("acme/one" to "第一个", "acme/two" to "第二个"),
            queries = mapOf("ai" to listOf("topic:ai"), "all" to emptyList()),
            sources = mapOf("all" to listOf("curated", "ai")),
            hotRule = HotRule(pushedWithinDays = 30, minStars = 1000),
        )
    }

    private fun searchResponse(vararg fullNames: String): String =
        """{"total_count":${fullNames.size},"incomplete_results":false,"items":[${fullNames.joinToString(",") { repoJson(it) }}]}"""

    private fun repoJson(fullName: String): String {
        val owner = fullName.substringBefore("/")
        val name = fullName.substringAfter("/")
        return """
            {
              "full_name": "$fullName",
              "name": "$name",
              "owner": {"login": "$owner"},
              "description": "desc $fullName",
              "stargazers_count": 1500,
              "forks_count": 100,
              "created_at": "2023-01-01T00:00:00Z",
              "language": "Kotlin",
              "topics": ["android"],
              "license": {"spdx_id": "MIT", "name": "MIT License"},
              "pushed_at": "2024-06-01T00:00:00Z",
              "html_url": "https://github.com/$fullName",
              "archived": false,
              "fork": false
            }
        """.trimIndent()
    }

    private class MutableTimeProvider(var nowMillis: Long) : TimeProvider {
        override fun nowMillis(): Long = nowMillis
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
