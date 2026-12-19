package com.lion.ossdiscovery.ui.detail

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.lion.ossdiscovery.core.clipboard.LinkClipboard
import com.lion.ossdiscovery.data.model.AndroidAsset
import com.lion.ossdiscovery.data.model.CategoryRefreshResult
import com.lion.ossdiscovery.data.model.ReadmeFailure
import com.lion.ossdiscovery.data.model.ReadmeResult
import com.lion.ossdiscovery.data.model.ReleaseSummary
import com.lion.ossdiscovery.data.model.RepoCategory
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.repository.RepoRepository
import com.lion.ossdiscovery.data.seed.AssetSeedDataSource
import com.lion.ossdiscovery.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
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
class RepoDetailReleaseViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var seedRepos: Map<String, RepoSummary>

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val json = Json { ignoreUnknownKeys = true }
        seedRepos = runBlocking {
            AssetSeedDataSource(context, json).loadSeedRepos()
        }.associateBy { it.fullName }
    }

    private fun detailViewModel(fullName: String, repo: RepoSummary? = null): RepoDetailViewModel {
        val repos = if (repo != null) {
            seedRepos + (repo.fullName to repo)
        } else {
            seedRepos
        }
        return RepoDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("fullName" to fullName)),
            repoRepository = FakeDetailRepository(repos),
            linkClipboard = NoOpLinkClipboard,
        )
    }

    @Test
    fun `seed repo with android release exposes assets guidance and missing checksum notice`() = runTest {
        val state = detailViewModel("immich-app/immich").uiState.first { !it.isLoading }
        val release = state.release

        assertEquals(ReleaseAvailability.ANDROID_ASSETS, release.availability)
        assertEquals("v4.0.0", release.tagName)
        assertEquals("2026-12-18", release.publishedAtLabel)
        assertEquals(
            "https://github.com/immich-app/immich/releases/tag/v4.0.0",
            release.releaseUrl,
        )
        assertEquals(4, release.androidAssets.size)
        assertTrue(release.androidAssets.any { it.name == "app-release.apk" })
        assertTrue(release.androidAssets.any { it.name == "app-arm64-v8a-release.apk" })
        assertTrue(release.androidAssets.all { !it.sizeLabel.isNullOrBlank() })
        assertEquals(6, release.otherAssetCount)
        assertTrue(release.downloadMethod.contains("系统浏览器"))
        assertTrue(release.downloadMethod.contains("应用内不下载"))
        assertEquals(4, release.installSteps.size)
        assertTrue(release.checksumNotice.contains("未提供校验值"))
        assertTrue(release.riskNotice.contains("不申请安装权限"))
        assertNull(release.message)
    }

    @Test
    fun `mixed assets filter out non-android files`() = runTest {
        val repo = baseRepo(
            fullName = "sample/mixed",
            release = ReleaseSummary(
                hasRelease = true,
                tagName = "v1.2.0",
                publishedAt = "2026-03-04T05:06:07Z",
                assetCount = 4,
                androidAssetCount = 2,
                androidAssets = listOf(
                    AndroidAsset("app-universal.apk", 1024L),
                    AndroidAsset("app-release.aab", 2048L),
                    AndroidAsset("checksums.txt", 10L),
                    AndroidAsset("source.tar.gz", 4_000_000L),
                ),
                otherAssetCount = 2,
            ),
        )
        val state = detailViewModel("sample/mixed", repo).uiState.first { !it.isLoading }
        val release = state.release

        assertEquals(ReleaseAvailability.ANDROID_ASSETS, release.availability)
        assertEquals(
            listOf("app-universal.apk", "app-release.aab"),
            release.androidAssets.map { it.name },
        )
        assertEquals("1.0 KB", release.androidAssets[0].sizeLabel)
        assertEquals("2.0 KB", release.androidAssets[1].sizeLabel)
        assertEquals(2, release.otherAssetCount)
        assertEquals("https://github.com/sample/mixed/releases/tag/v1.2.0", release.releaseUrl)
        assertTrue(release.checksumNotice.contains("未提供校验值"))
    }

    @Test
    fun `release with only non android assets degrades with explicit message and page link`() = runTest {
        val repo = baseRepo(
            fullName = "sample/desktop",
            release = ReleaseSummary(
                hasRelease = true,
                tagName = "v1.0.0",
                publishedAt = "2026-01-02T03:04:05Z",
                assetCount = 2,
                androidAssetCount = 0,
                androidAssets = listOf(
                    AndroidAsset("source.zip", 100L),
                    AndroidAsset("notes.txt", 20L),
                ),
                otherAssetCount = 2,
            ),
        )
        val release = detailViewModel("sample/desktop", repo).uiState.first { !it.isLoading }.release

        assertEquals(ReleaseAvailability.NO_ANDROID_ASSETS, release.availability)
        assertTrue(release.androidAssets.isEmpty())
        assertEquals("v1.0.0", release.tagName)
        assertEquals("2026-01-02", release.publishedAtLabel)
        assertEquals(2, release.otherAssetCount)
        assertEquals(RELEASE_NO_ANDROID_MESSAGE, release.message)
        assertEquals("https://github.com/sample/desktop/releases/tag/v1.0.0", release.releaseUrl)
        assertTrue(release.checksumNotice.contains("未提供校验值"))
        assertTrue(release.riskNotice.isNotBlank())
    }

    @Test
    fun `repo without release shows explicit degraded state and releases link`() = runTest {
        val release = detailViewModel("zotero/zotero").uiState.first { !it.isLoading }.release

        assertEquals(ReleaseAvailability.NO_RELEASE, release.availability)
        assertTrue(release.androidAssets.isEmpty())
        assertNull(release.tagName)
        assertEquals(RELEASE_NO_RELEASE_MESSAGE, release.message)
        assertEquals("https://github.com/zotero/zotero/releases", release.releaseUrl)
    }

    @Test
    fun `seed release without assets degrades as no android assets`() = runTest {
        val release = detailViewModel("AntennaPod/AntennaPod")
            .uiState.first { !it.isLoading }.release

        assertEquals(ReleaseAvailability.NO_ANDROID_ASSETS, release.availability)
        assertEquals("3.13.0", release.tagName)
        assertEquals(RELEASE_NO_ANDROID_MESSAGE, release.message)
        assertEquals(
            "https://github.com/AntennaPod/AntennaPod/releases/tag/3.13.0",
            release.releaseUrl,
        )
    }

    @Test
    fun `release url encodes tag and falls back to latest without tag`() {
        assertEquals(
            "https://github.com/o/r/releases/tag/v1%20beta",
            releasePageUrl("https://github.com/o/r/", "v1 beta", true),
        )
        assertEquals(
            "https://github.com/o/r/releases/latest",
            releasePageUrl("https://github.com/o/r", null, true),
        )
        assertEquals(
            "https://github.com/o/r/releases",
            releasePageUrl("https://github.com/o/r", null, false),
        )
    }

    @Test
    fun `asset size formats bytes kilobytes megabytes and gigabytes`() {
        assertEquals("420 B", formatAssetSize(420L))
        assertEquals("1.5 KB", formatAssetSize(1536L))
        assertEquals("2.0 MB", formatAssetSize(1024L * 1024L * 2))
        assertEquals("1.00 GB", formatAssetSize(1024L * 1024L * 1024L))
        assertNull(formatAssetSize(0L))
        assertNotNull(formatAssetSize(1L))
    }

    private fun baseRepo(fullName: String, release: ReleaseSummary?): RepoSummary {
        val parts = fullName.split("/")
        return RepoSummary(
            fullName = fullName,
            name = parts.last(),
            owner = parts.first(),
            description = "Sample repo",
            stars = 100,
            language = "Kotlin",
            topics = emptyList(),
            license = "MIT",
            pushedAt = "2026-12-19T00:00:00Z",
            htmlUrl = "https://github.com/$fullName",
            releaseSummary = release,
        )
    }

    private class FakeDetailRepository(
        private val repos: Map<String, RepoSummary>,
    ) : RepoRepository {
        override suspend fun getCategories(): List<RepoCategory> = emptyList()
        override suspend fun getReposByCategory(categoryId: String): List<RepoSummary> = emptyList()
        override suspend fun getRepo(fullName: String): RepoSummary? = repos[fullName]
        override suspend fun getReadme(fullName: String, force: Boolean): ReadmeResult =
            ReadmeResult.Failed(ReadmeFailure.OFFLINE)
        override suspend fun getLastRefreshedAt(categoryId: String): Long? = null
        override suspend fun refreshCategory(categoryId: String, force: Boolean): CategoryRefreshResult =
            CategoryRefreshResult.Cached
    }

    private object NoOpLinkClipboard : LinkClipboard {
        override fun copy(label: String, text: String) = Unit
    }
}
