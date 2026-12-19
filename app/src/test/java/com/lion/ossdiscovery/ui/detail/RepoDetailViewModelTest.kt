package com.lion.ossdiscovery.ui.detail

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lion.ossdiscovery.core.clipboard.LinkClipboard
import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.local.AppDatabase
import com.lion.ossdiscovery.data.model.CategoryRefreshResult
import com.lion.ossdiscovery.data.model.ReadmeFailure
import com.lion.ossdiscovery.data.model.ReadmeResult
import com.lion.ossdiscovery.data.model.RepoCategory
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.remote.GithubApi
import com.lion.ossdiscovery.data.remote.GithubRepoDto
import com.lion.ossdiscovery.data.remote.GithubSearchResponseDto
import com.lion.ossdiscovery.data.repository.DefaultRepoRepository
import com.lion.ossdiscovery.data.repository.RepoRepository
import com.lion.ossdiscovery.data.seed.AssetSeedDataSource
import com.lion.ossdiscovery.testing.MainDispatcherRule
import java.io.IOException
import java.util.concurrent.Executor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody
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
class RepoDetailViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var repoRepository: RepoRepository
    private lateinit var linkClipboard: FakeLinkClipboard

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        val json = Json { ignoreUnknownKeys = true }
        repoRepository = DefaultRepoRepository(
            repoDao = database.repoDao(),
            githubCacheDao = database.githubCacheDao(),
            seedDataSource = AssetSeedDataSource(context, json),
            githubApi = OfflineGithubApi,
            timeProvider = FixedTimeProvider,
            json = json,
            searchRequestIntervalMillis = 0L,
        )
        linkClipboard = FakeLinkClipboard()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun detailViewModel(
        fullName: String,
        repository: RepoRepository = repoRepository,
    ): RepoDetailViewModel = RepoDetailViewModel(
        savedStateHandle = SavedStateHandle(mapOf("fullName" to fullName)),
        repoRepository = repository,
        linkClipboard = linkClipboard,
    )

    @Test
    fun `curated repo shows curated Chinese summary and complete metadata`() = runTest {
        val viewModel = detailViewModel("immich-app/immich")

        val state = viewModel.uiState.first { !it.isLoading }
        val repo = requireNotNull(state.repo)

        assertNull(state.errorMessage)
        assertTrue(state.isCuratedSummary)
        assertEquals(repo.descriptionZh, state.chineseSummary)
        assertTrue(state.chineseSummary.contains("照片"))
        assertEquals("High performance self-hosted photo and video management solution.", repo.description)
        assertEquals("TypeScript", repo.language)
        assertEquals("AGPL-3.0", repo.license)
        assertEquals("https://github.com/immich-app/immich", repo.htmlUrl)
        assertTrue(repo.topics.isNotEmpty())
        assertTrue(repo.stars > 0)
        assertTrue(repo.forks > 0)
        assertEquals("2026-12-19", formatDetailDate(repo.pushedAt))
    }

    @Test
    fun `non-curated repo uses rule summary and keeps English original description`() = runTest {
        val viewModel = detailViewModel("docling-project/docling")

        val state = viewModel.uiState.first { !it.isLoading }
        val repo = requireNotNull(state.repo)

        assertFalse(state.isCuratedSummary)
        assertEquals(buildRuleSummary(repo), state.chineseSummary)
        assertTrue(state.chineseSummary.contains("使用 Python 开发"))
        assertTrue(state.chineseSummary.contains("主题涉及"))
        assertTrue(state.chineseSummary.contains("MIT"))
        assertTrue(state.chineseSummary.contains("2026-12-19"))
        assertEquals("Get your documents ready for gen AI", repo.description)
        assertNull(repo.descriptionZh)
    }

    @Test
    fun `score shows version total and every weighted component`() = runTest {
        val viewModel = detailViewModel("immich-app/immich")

        val state = viewModel.uiState.first { !it.isLoading }

        assertEquals("1.0.0", state.scoreVersion)
        assertEquals(0.9999, requireNotNull(state.scoreTotal), 0.0001)
        assertEquals(
            listOf("stars", "freshness", "readme", "license", "metadata"),
            state.scoreItems.map { it.key },
        )
        assertEquals(
            listOf("星标热度", "更新活跃度", "README 完整度", "许可证明确度", "描述与主题完整度"),
            state.scoreItems.map { it.label },
        )
        assertEquals(
            listOf("35%", "35%", "15%", "10%", "5%"),
            state.scoreItems.map { it.weightLabel },
        )
        assertEquals(1.0, state.scoreItems.first { it.key == "stars" }.value, 0.0001)
        assertEquals(1.0, state.scoreItems.first { it.key == "readme" }.value, 0.0001)
    }

    @Test
    fun `risk notices show for flagged repo and stay hidden for clean repo`() = runTest {
        val flaggedState = detailViewModel("organicmaps/organicmaps")
            .uiState.first { !it.isLoading }
        assertEquals(listOf("no_license"), flaggedState.riskNotices.map { it.code })
        assertEquals("无明确许可证", flaggedState.riskNotices.single().title)

        val cleanState = detailViewModel("immich-app/immich")
            .uiState.first { !it.isLoading }
        assertTrue(cleanState.riskNotices.isEmpty())
    }

    @Test
    fun `risk flags map to visible notices in rule order and deduplicate`() {
        val notices = buildRiskNotices(
            listOf(
                "archived",
                "stale_180d",
                "no_license",
                "star_age_anomaly",
                "low_fork_ratio",
                "archived",
                "unknown_flag",
            ),
        )

        assertEquals(
            listOf(
                "archived",
                "stale_180d",
                "no_license",
                "star_age_anomaly",
                "low_fork_ratio",
                "unknown_flag",
            ),
            notices.map { it.code },
        )
        assertEquals("已归档", notices[0].title)
        assertEquals("长期无更新", notices[1].title)
        assertEquals("无明确许可证", notices[2].title)
        assertEquals("星标增长异常", notices[3].title)
        assertEquals("Fork 比例偏低", notices[4].title)
        assertEquals("其他风险", notices[5].title)
        assertTrue(buildRiskNotices(emptyList()).isEmpty())
    }

    @Test
    fun `copy link writes html url to clipboard and exposes feedback`() = runTest {
        val viewModel = detailViewModel("immich-app/immich")
        viewModel.uiState.first { !it.isLoading }

        viewModel.copyLink()

        assertEquals(1, linkClipboard.calls)
        assertEquals("开源发现项目链接", linkClipboard.lastLabel)
        assertEquals("https://github.com/immich-app/immich", linkClipboard.lastText)
        assertEquals("项目链接已复制", viewModel.uiState.value.copyFeedback)

        viewModel.consumeCopyFeedback()
        assertNull(viewModel.uiState.value.copyFeedback)
    }

    @Test
    fun `missing repo surfaces not found error`() = runTest {
        val state = detailViewModel("does-not-exist/nope")
            .uiState.first { !it.isLoading }

        assertNull(state.repo)
        assertEquals("未找到该项目", state.errorMessage)
        assertTrue(state.riskNotices.isEmpty())
    }

    @Test
    fun `repository failure surfaces load error and retry recovers`() = runTest {
        val failingRepository = object : RepoRepository {
            override suspend fun getCategories(): List<RepoCategory> = emptyList()
            override suspend fun getReposByCategory(categoryId: String): List<RepoSummary> = emptyList()
            override suspend fun getRepo(fullName: String): RepoSummary? =
                throw IllegalStateException("boom")
            override suspend fun getReadme(fullName: String, force: Boolean): ReadmeResult =
                ReadmeResult.Failed(ReadmeFailure.OFFLINE)
            override suspend fun getLastRefreshedAt(categoryId: String): Long? = null
            override suspend fun refreshCategory(categoryId: String, force: Boolean): CategoryRefreshResult =
                CategoryRefreshResult.Cached
        }
        val viewModel = detailViewModel("immich-app/immich", failingRepository)
        val state = viewModel.uiState.first { !it.isLoading }

        assertNull(state.repo)
        assertEquals("加载项目详情失败，请稍后重试", state.errorMessage)
        assertEquals(0, linkClipboard.calls)
    }

    private class FakeLinkClipboard : LinkClipboard {
        var calls = 0
        var lastLabel: String? = null
        var lastText: String? = null

        override fun copy(label: String, text: String) {
            calls += 1
            lastLabel = label
            lastText = text
        }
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
