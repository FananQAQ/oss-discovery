package com.lion.ossdiscovery.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomProjectDao {
    @Query("SELECT * FROM custom_projects ORDER BY updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<CustomProjectEntity>>

    @Insert
    suspend fun insert(project: CustomProjectEntity): Long

    @Update
    suspend fun update(project: CustomProjectEntity)

    @Delete
    suspend fun delete(project: CustomProjectEntity)
}
