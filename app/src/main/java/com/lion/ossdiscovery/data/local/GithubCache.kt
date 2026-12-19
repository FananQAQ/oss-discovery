package com.lion.ossdiscovery.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "github_search_cache")
data class GithubSearchCacheEntity(
    @PrimaryKey val cacheKey: String,
    val etag: String?,
    val itemsJson: String,
    val fetchedAt: Long,
)

@Entity(tableName = "category_refresh_state")
data class CategoryRefreshStateEntity(
    @PrimaryKey val categoryId: String,
    val lastRefreshedAt: Long,
)

@Entity(tableName = "readme_cache")
data class ReadmeCacheEntity(
    @PrimaryKey val fullName: String,
    val etag: String?,
    val markdown: String,
    val fetchedAt: Long,
)

@Dao
interface GithubCacheDao {
    @Query("SELECT * FROM github_search_cache WHERE cacheKey = :cacheKey")
    suspend fun getSearchCache(cacheKey: String): GithubSearchCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchCache(entry: GithubSearchCacheEntity)

    @Query("SELECT * FROM category_refresh_state WHERE categoryId = :categoryId")
    suspend fun getRefreshState(categoryId: String): CategoryRefreshStateEntity?

    @Query("SELECT * FROM category_refresh_state")
    suspend fun getAllRefreshStates(): List<CategoryRefreshStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRefreshState(state: CategoryRefreshStateEntity)

    @Query("DELETE FROM category_refresh_state WHERE categoryId = :categoryId")
    suspend fun deleteRefreshState(categoryId: String)

    @Query("DELETE FROM category_refresh_state")
    suspend fun clearRefreshStates()

    @Query("SELECT * FROM readme_cache WHERE fullName = :fullName COLLATE NOCASE")
    suspend fun getReadmeCache(fullName: String): ReadmeCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReadmeCache(entry: ReadmeCacheEntity)
}
