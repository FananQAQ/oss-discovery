package com.lion.ossdiscovery.data.local

import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RepoEntity::class,
        CustomProjectEntity::class,
        GithubSearchCacheEntity::class,
        CategoryRefreshStateEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun repoDao(): RepoDao
    abstract fun customProjectDao(): CustomProjectDao
    abstract fun githubCacheDao(): GithubCacheDao

    companion object {
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `github_search_cache` " +
                        "(`cacheKey` TEXT NOT NULL, `etag` TEXT, `itemsJson` TEXT NOT NULL, " +
                        "`fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`cacheKey`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `category_refresh_state` " +
                        "(`categoryId` TEXT NOT NULL, `lastRefreshedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`categoryId`))",
                )
            }
        }
    }
}
