package com.lion.ossdiscovery.data.repository

import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.local.CategoryRefreshStateEntity
import com.lion.ossdiscovery.data.local.GithubCacheDao
import com.lion.ossdiscovery.data.local.GithubSearchCacheEntity
import com.lion.ossdiscovery.data.local.RepoDao
import com.lion.ossdiscovery.data.local.ReadmeCacheEntity
import com.lion.ossdiscovery.data.local.toEntity
import com.lion.ossdiscovery.data.local.toSummary
import com.lion.ossdiscovery.data.model.CategoryConfig
import com.lion.ossdiscovery.data.model.CategoryRefreshResult
import com.lion.ossdiscovery.data.model.ReadmeSignals
import com.lion.ossdiscovery.data.model.ReadmeFailure
import com.lion.ossdiscovery.data.model.ReadmeResult
import com.lion.ossdiscovery.data.model.RefreshFailure
import com.lion.ossdiscovery.data.model.ReleaseSummary
import com.lion.ossdiscovery.data.model.RepoCategory
import com.lion.ossdiscovery.data.model.RepoCategoryIds
import com.lion.ossdiscovery.data.model.RepoScore
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.remote.GithubApi
import com.lion.ossdiscovery.data.remote.GithubRepoDto
import com.lion.ossdiscovery.data.seed.SeedDataSource
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import retrofit2.Response

interface RepoRepository {
    suspend fun getCategories(): List<RepoCategory>
    suspend fun getReposByCategory(categoryId: String): List<RepoSummary>
    suspend fun getRepo(fullName: String): RepoSummary?
    suspend fun getReadme(fullName: String, force: Boolean = false): ReadmeResult
    suspend fun getLastRefreshedAt(categoryId: String): Long?
    suspend fun refreshCategory(categoryId: String, force: Boolean = false): CategoryRefreshResult
}

class DefaultRepoRepository(
    private val repoDao: RepoDao,
    private val githubCacheDao: GithubCacheDao,
    private val seedDataSource: SeedDataSource,
    private val githubApi: GithubApi,
    private val timeProvider: TimeProvider,
    private val json: Json,
    private val searchRequestIntervalMillis: Long = DEFAULT_SEARCH_REQUEST_INTERVAL_MILLIS,
    private val cacheTtlMillis: Long = DEFAULT_CACHE_TTL_MILLIS,
    private val readmeCacheTtlMillis: Long = DEFAULT_README_CACHE_TTL_MILLIS,
) : RepoRepository {
    private var seeded = false
    private val refreshMutex = Mutex()
    private var lastSearchRequestNanos: Long = Long.MIN_VALUE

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

    override suspend fun getRepo(fullName: String): RepoSummary? {
        ensureSeeded()
        return repoDao.getByFullName(fullName)?.toSummary()
    }

    override suspend fun getReadme(fullName: String, force: Boolean): ReadmeResult {
        val owner = fullName.substringBefore("/", "")
        val repo = fullName.substringAfter("/", "")
        if (owner.isBlank() || repo.isBlank()) {
            return ReadmeResult.Failed(ReadmeFailure.NOT_FOUND)
        }
        val now = timeProvider.nowMillis()
        val cached = githubCacheDao.getReadmeCache(fullName)
        if (!force && cached != null && now - cached.fetchedAt in 0 until readmeCacheTtlMillis) {
            return ReadmeResult.Content(
                markdown = cached.markdown,
                fetchedAt = cached.fetchedAt,
                fromCache = true,
            )
        }
        return try {
            val response = githubApi.getReadme(
                owner = owner,
                repo = repo,
                ifNoneMatch = cached?.etag,
            )
            when {
                response.code() == 304 -> {
                    if (cached == null) {
                        ReadmeResult.Failed(ReadmeFailure.API_ERROR)
                    } else {
                        githubCacheDao.upsertReadmeCache(cached.copy(fetchedAt = now))
                        ReadmeResult.Content(
                            markdown = cached.markdown,
                            fetchedAt = now,
                            fromCache = true,
                        )
                    }
                }

                response.isSuccessful -> {
                    val markdown = response.body()?.string().orEmpty()
                    githubCacheDao.upsertReadmeCache(
                        ReadmeCacheEntity(
                            fullName = fullName,
                            etag = response.headers()["ETag"],
                            markdown = markdown,
                            fetchedAt = now,
                        ),
                    )
                    ReadmeResult.Content(
                        markdown = markdown,
                        fetchedAt = now,
                        fromCache = false,
                    )
                }

                response.code() == 404 -> ReadmeResult.Failed(ReadmeFailure.NOT_FOUND)
                else -> ReadmeResult.Failed(mapReadmeFailure(response))
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: IOException) {
            ReadmeResult.Failed(ReadmeFailure.OFFLINE)
        } catch (_: Exception) {
            ReadmeResult.Failed(ReadmeFailure.API_ERROR)
        }
    }

    override suspend fun getLastRefreshedAt(categoryId: String): Long? =
        if (categoryId == RepoCategoryIds.ALL) {
            githubCacheDao.getAllRefreshStates().maxOfOrNull { it.lastRefreshedAt }
        } else {
            githubCacheDao.getRefreshState(categoryId)?.lastRefreshedAt
        }

    override suspend fun refreshCategory(
        categoryId: String,
        force: Boolean,
    ): CategoryRefreshResult = refreshMutex.withLock {
        try {
            ensureSeeded()
            val config = seedDataSource.loadCategoryConfig()
            val now = timeProvider.nowMillis()
            if (categoryId == RepoCategoryIds.ALL) {
                val baseIds = config.sources[RepoCategoryIds.ALL].orEmpty()
                    .ifEmpty { config.order.filter { it != RepoCategoryIds.ALL } }
                    .ifEmpty { BASE_CATEGORIES }
                val targets = if (force) baseIds else baseIds.filter { !isFresh(it, now) }
                if (targets.isEmpty()) return@withLock CategoryRefreshResult.Cached
                for (target in targets) {
                    refreshSingleCategory(target, config, now)
                }
                CategoryRefreshResult.Updated(now)
            } else {
                if (!force && isFresh(categoryId, now)) {
                    return@withLock CategoryRefreshResult.Cached
                }
                refreshSingleCategory(categoryId, config, now)
                CategoryRefreshResult.Updated(now)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: IOException) {
            CategoryRefreshResult.Failed(RefreshFailure.OFFLINE)
        } catch (api: ApiFailure) {
            CategoryRefreshResult.Failed(api.failure)
        } catch (_: Exception) {
            CategoryRefreshResult.Failed(RefreshFailure.API_ERROR)
        }
    }

    private suspend fun isFresh(categoryId: String, now: Long): Boolean {
        val state = githubCacheDao.getRefreshState(categoryId) ?: return false
        val age = now - state.lastRefreshedAt
        return age in 0 until cacheTtlMillis
    }

    private suspend fun refreshSingleCategory(
        categoryId: String,
        config: CategoryConfig,
        now: Long,
    ) {
        val existingByLower = repoDao.getByCategory(categoryId)
            .associate { it.fullName.lowercase() to it.toSummary() }
        val curatedOrder = config.curatedFullNames
            .withIndex()
            .associate { it.value.lowercase() to it.index }
        val curatedDescriptionsLower = config.curatedDescriptions.entries
            .associate { it.key.lowercase() to it.value }
        val excluded = if (categoryId == RepoCategoryIds.CURATED) {
            emptySet()
        } else {
            repoDao.getAllOutsideCategory(categoryId).map { it.fullName.lowercase() }.toSet() + curatedOrder.keys
        }
        val cutoff = Instant.ofEpochMilli(now)
            .minus(config.hotRule.pushedWithinDays.toLong(), ChronoUnit.DAYS)

        val fetched = when (categoryId) {
            RepoCategoryIds.CURATED -> fetchCurated(config)
            RepoCategoryIds.HOT -> fetchHot(config, now)
            else -> fetchQueries(config.queries[categoryId].orEmpty())
        }
        if (fetched.isEmpty()) throw ApiFailure(RefreshFailure.API_ERROR)

        val candidates = LinkedHashMap<String, RepoSummary>()
        for (dto in fetched) {
            val fullName = dto.fullName.trim()
            if (fullName.isEmpty()) continue
            val key = fullName.lowercase()
            if (candidates.containsKey(key)) continue
            if (categoryId == RepoCategoryIds.CURATED) {
                if (key !in curatedOrder) continue
            } else {
                if (key in excluded) continue
                if (dto.archived || dto.fork) continue
                if (categoryId == RepoCategoryIds.HOT) {
                    if (dto.stars < config.hotRule.minStars) continue
                    val pushed = parseInstant(dto.pushedAt) ?: continue
                    if (pushed.isBefore(cutoff)) continue
                }
            }
            val previous = existingByLower[key]
            val descriptionZh = if (categoryId == RepoCategoryIds.CURATED) {
                config.curatedDescriptions[fullName] ?: curatedDescriptionsLower[key]
            } else {
                previous?.descriptionZh
            }
            candidates[key] = dto.toLiveSummary(
                categoryId = categoryId,
                descriptionZh = descriptionZh,
                readmeSignals = previous?.readmeSignals,
                releaseSummary = previous?.releaseSummary,
                now = now,
            )
        }

        val summaries = if (categoryId == RepoCategoryIds.CURATED) {
            candidates.values
                .sortedBy { curatedOrder[it.fullName.lowercase()] ?: Int.MAX_VALUE }
                .take(config.perCategoryCount)
        } else {
            candidates.values
                .sortedWith(
                    compareByDescending<RepoSummary> { it.score?.total ?: 0.0 }
                        .thenByDescending { it.stars }
                        .thenBy { it.fullName },
                )
                .take(config.perCategoryCount)
        }
        if (summaries.isEmpty()) throw ApiFailure(RefreshFailure.API_ERROR)

        val baseOrder = config.order.filter { it != RepoCategoryIds.ALL }
        val offset = baseOrder.indexOf(categoryId)
            .takeIf { it >= 0 }
            ?.times(config.perCategoryCount)
            ?: 0
        val entities = summaries.mapIndexed { index, summary ->
            summary.toEntity(position = offset + index, fetchedAt = now)
        }
        if (categoryId == RepoCategoryIds.CURATED) {
            repoDao.deleteFromOtherCategories(categoryId, summaries.map { it.fullName })
        }
        repoDao.replaceCategory(categoryId, entities)
        githubCacheDao.upsertRefreshState(CategoryRefreshStateEntity(categoryId, now))
    }

    private suspend fun fetchCurated(config: CategoryConfig): List<GithubRepoDto> {
        val names = config.curatedFullNames
        if (names.isEmpty()) return emptyList()
        val query = names.joinToString(" ") { "repo:$it" }
        val pages = ((names.size + SEARCH_PAGE_SIZE - 1) / SEARCH_PAGE_SIZE).coerceAtLeast(1)
        val result = mutableListOf<GithubRepoDto>()
        for (page in 1..pages) {
            val items = search(query, page)
            result += items
            if (items.size < SEARCH_PAGE_SIZE) break
        }
        return result
    }

    private suspend fun fetchHot(config: CategoryConfig, now: Long): List<GithubRepoDto> {
        val rule = config.hotRule
        val cutoffDate = Instant.ofEpochMilli(now)
            .minus(rule.pushedWithinDays.toLong(), ChronoUnit.DAYS)
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
            .toString()
        val query = "stars:>=${rule.minStars} pushed:>=$cutoffDate"
        val result = mutableListOf<GithubRepoDto>()
        for (page in 1..HOT_SEARCH_PAGES) {
            val items = search(query, page)
            result += items
            if (items.size < SEARCH_PAGE_SIZE) break
        }
        return result
    }

    private suspend fun fetchQueries(queries: List<String>): List<GithubRepoDto> {
        if (queries.isEmpty()) return emptyList()
        val result = mutableListOf<GithubRepoDto>()
        for (query in queries) {
            result += search(query, page = 1)
        }
        return result
    }

    private suspend fun search(query: String, page: Int): List<GithubRepoDto> {
        val cacheKey = "$query|page=$page"
        val cached = githubCacheDao.getSearchCache(cacheKey)
        throttle()
        val response = githubApi.searchRepositories(
            query = query,
            page = page,
            perPage = SEARCH_PAGE_SIZE,
            ifNoneMatch = cached?.etag,
        )
        return when {
            response.code() == 304 -> {
                cached?.let { entry ->
                    runCatching { json.decodeFromString<List<GithubRepoDto>>(entry.itemsJson) }
                        .getOrNull()
                } ?: throw ApiFailure(RefreshFailure.API_ERROR)
            }

            response.isSuccessful -> {
                val items = response.body()?.items ?: throw ApiFailure(RefreshFailure.API_ERROR)
                githubCacheDao.upsertSearchCache(
                    GithubSearchCacheEntity(
                        cacheKey = cacheKey,
                        etag = response.headers()["ETag"],
                        itemsJson = json.encodeToString(items),
                        fetchedAt = timeProvider.nowMillis(),
                    ),
                )
                items
            }

            else -> throw ApiFailure(mapFailure(response))
        }
    }

    private fun mapFailure(response: Response<*>): RefreshFailure {
        val remaining = response.headers()["X-RateLimit-Remaining"]
        val retryAfter = response.headers()["Retry-After"]
        val message = runCatching { response.errorBody()?.string() }.getOrNull().orEmpty()
        val rateLimited = response.code() == 429 ||
            (
                response.code() == 403 && (
                    remaining == "0" ||
                        retryAfter != null ||
                        message.contains("rate limit", ignoreCase = true)
                    )
                )
        return if (rateLimited) RefreshFailure.RATE_LIMITED else RefreshFailure.API_ERROR
    }

    private fun mapReadmeFailure(response: Response<*>): ReadmeFailure =
        when (mapFailure(response)) {
            RefreshFailure.RATE_LIMITED -> ReadmeFailure.RATE_LIMITED
            RefreshFailure.OFFLINE -> ReadmeFailure.OFFLINE
            RefreshFailure.API_ERROR -> ReadmeFailure.API_ERROR
        }

    private suspend fun throttle() {
        if (searchRequestIntervalMillis <= 0L) return
        val nowNanos = System.nanoTime()
        if (lastSearchRequestNanos != Long.MIN_VALUE) {
            val elapsedMillis = (nowNanos - lastSearchRequestNanos) / 1_000_000L
            val waitMillis = searchRequestIntervalMillis - elapsedMillis
            if (waitMillis > 0L) delay(waitMillis)
        }
        lastSearchRequestNanos = System.nanoTime()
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

    private class ApiFailure(val failure: RefreshFailure) : Exception()

    companion object {
        const val DEFAULT_SEARCH_REQUEST_INTERVAL_MILLIS = 6_000L
        const val DEFAULT_CACHE_TTL_MILLIS = 6 * 60 * 60 * 1000L
        const val DEFAULT_README_CACHE_TTL_MILLIS = 24 * 60 * 60 * 1000L
        private const val SEARCH_PAGE_SIZE = 100
        private const val HOT_SEARCH_PAGES = 2
        private val BASE_CATEGORIES = listOf(
            RepoCategoryIds.CURATED,
            RepoCategoryIds.HOT,
            RepoCategoryIds.AI,
            RepoCategoryIds.ANDROID,
            RepoCategoryIds.DEVTOOLS,
        )
    }
}

private fun GithubRepoDto.toLiveSummary(
    categoryId: String,
    descriptionZh: String?,
    readmeSignals: ReadmeSignals?,
    releaseSummary: ReleaseSummary?,
    now: Long,
): RepoSummary {
    val resolvedOwner = owner?.login?.takeIf { it.isNotBlank() }
        ?: fullName.substringBefore("/", "")
    val spdx = license?.spdxId?.takeIf { it.isNotBlank() && !it.equals("NOASSERTION", ignoreCase = true) }
    val licenseName = license?.name?.takeIf { it.isNotBlank() }
    val item = this
    return RepoSummary(
        fullName = fullName,
        name = item.name.ifBlank { fullName.substringAfter("/", fullName) },
        owner = resolvedOwner,
        description = item.description,
        descriptionZh = descriptionZh,
        stars = item.stars,
        language = item.language,
        topics = item.topics,
        license = spdx,
        pushedAt = item.pushedAt,
        htmlUrl = item.htmlUrl.ifBlank { "https://github.com/$fullName" },
        forks = item.forks,
        licenseName = licenseName,
        createdAt = item.createdAt,
        archived = item.archived,
        category = categoryId,
        score = computeScore(item, readmeSignals, now),
        riskFlags = computeRiskFlags(item, spdx, licenseName, now),
        releaseSummary = releaseSummary,
        readmeSignals = readmeSignals,
    )
}

private fun computeScore(
    dto: GithubRepoDto,
    readmeSignals: ReadmeSignals?,
    now: Long,
): RepoScore {
    val starsComponent = min(
        1.0,
        log10(1.0 + dto.stars.coerceAtLeast(0)) / log10(1.0 + STAR_SATURATION),
    )
    val pushed = parseInstant(dto.pushedAt)
    val daysSincePushed = pushed?.let {
        maxOf(0.0, (now - it.toEpochMilli()) / MILLIS_PER_DAY)
    } ?: 0.0
    val freshness = 0.5.pow(daysSincePushed / FRESHNESS_HALF_LIFE_DAYS)
    val readme = if (readmeSignals?.hasReadme == true) {
        min(
            1.0,
            0.4 +
                0.2 * min(1.0, readmeSignals.lengthChars / 1000.0) +
                0.2 * min(1.0, readmeSignals.headings / 4.0) +
                if (readmeSignals.hasCodeOrLink) 0.2 else 0.0,
        )
    } else {
        0.0
    }
    val spdx = dto.license?.spdxId?.takeIf { it.isNotBlank() && !it.equals("NOASSERTION", ignoreCase = true) }
    val license = when {
        spdx != null -> 1.0
        dto.license?.name?.isNotBlank() == true -> 0.5
        else -> 0.0
    }
    val metadata = (if (!dto.description.isNullOrBlank()) 0.5 else 0.0) +
        0.5 * min(1.0, dto.topics.size / 3.0)
    val components = mapOf(
        "stars" to round4(starsComponent),
        "freshness" to round4(freshness),
        "readme" to round4(readme),
        "license" to round4(license),
        "metadata" to round4(metadata),
    )
    val total = round4(
        0.35 * components.getValue("stars") +
            0.35 * components.getValue("freshness") +
            0.15 * components.getValue("readme") +
            0.10 * components.getValue("license") +
            0.05 * components.getValue("metadata"),
    )
    return RepoScore(total = total, version = SCORE_VERSION, components = components)
}

private fun computeRiskFlags(
    dto: GithubRepoDto,
    spdx: String?,
    licenseName: String?,
    now: Long,
): List<String> {
    val flags = mutableListOf<String>()
    val pushed = parseInstant(dto.pushedAt)
    val created = parseInstant(dto.createdAt)
    if (dto.archived) flags += "archived"
    if (pushed == null || (now - pushed.toEpochMilli()) / MILLIS_PER_DAY > 180.0) {
        flags += "stale_180d"
    }
    if (spdx == null && licenseName == null) flags += "no_license"
    if (created != null && dto.stars >= 5000) {
        val ageDays = (now - created.toEpochMilli()) / MILLIS_PER_DAY
        if (ageDays <= 180.0) flags += "star_age_anomaly"
    }
    if (dto.stars >= 1000 && dto.forks.toDouble() / maxOf(dto.stars, 1) < 0.02) {
        flags += "low_fork_ratio"
    }
    return flags
}

private fun parseInstant(value: String?): Instant? =
    value?.let { runCatching { Instant.parse(it) }.getOrNull() }

private fun round4(value: Double): Double = (value * 10_000.0).roundToInt() / 10_000.0

private const val STAR_SATURATION = 100_000.0
private const val FRESHNESS_HALF_LIFE_DAYS = 90.0
private const val MILLIS_PER_DAY = 86_400_000.0
private const val SCORE_VERSION = "1.0.0"
