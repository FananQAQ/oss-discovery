package com.lion.ossdiscovery.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface RepoDao {
    @Query("SELECT * FROM repos ORDER BY position ASC")
    suspend fun getAll(): List<RepoEntity>

    @Query("SELECT * FROM repos WHERE category = :category ORDER BY position ASC")
    suspend fun getByCategory(category: String): List<RepoEntity>

    @Query("SELECT * FROM repos WHERE fullName = :fullName COLLATE NOCASE LIMIT 1")
    suspend fun getByFullName(fullName: String): RepoEntity?

    @Query("SELECT COUNT(*) FROM repos")
    suspend fun count(): Int

    @Query("SELECT * FROM repos WHERE category != :category")
    suspend fun getAllOutsideCategory(category: String): List<RepoEntity>

    @Query("DELETE FROM repos WHERE category = :category")
    suspend fun deleteByCategory(category: String)

    @Query("DELETE FROM repos WHERE category != :category AND fullName IN (:names)")
    suspend fun deleteFromOtherCategories(category: String, names: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(repos: List<RepoEntity>)

    @Transaction
    suspend fun replaceCategory(category: String, repos: List<RepoEntity>) {
        deleteByCategory(category)
        upsertAll(repos)
    }
}
