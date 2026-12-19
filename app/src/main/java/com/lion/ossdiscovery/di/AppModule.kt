package com.lion.ossdiscovery.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.lion.ossdiscovery.core.time.SystemTimeProvider
import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.core.clipboard.AndroidLinkClipboard
import com.lion.ossdiscovery.core.clipboard.LinkClipboard
import com.lion.ossdiscovery.data.local.AppDatabase
import com.lion.ossdiscovery.data.local.CustomProjectDao
import com.lion.ossdiscovery.data.local.GithubCacheDao
import com.lion.ossdiscovery.data.local.RepoDao
import com.lion.ossdiscovery.data.remote.GithubApi
import com.lion.ossdiscovery.data.remote.GithubApiFactory
import com.lion.ossdiscovery.data.repository.DataStoreUserPreferencesRepository
import com.lion.ossdiscovery.data.repository.CustomProjectRepository
import com.lion.ossdiscovery.data.repository.DefaultCustomProjectRepository
import com.lion.ossdiscovery.data.repository.DefaultRepoRepository
import com.lion.ossdiscovery.data.repository.RepoRepository
import com.lion.ossdiscovery.data.repository.UserPreferencesRepository
import com.lion.ossdiscovery.data.seed.AssetSeedDataSource
import com.lion.ossdiscovery.data.seed.SeedDataSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "oss-discovery.db")
            .addMigrations(AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5)
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideRepoDao(database: AppDatabase): RepoDao = database.repoDao()

    @Provides
    fun provideCustomProjectDao(database: AppDatabase): CustomProjectDao = database.customProjectDao()

    @Provides
    fun provideGithubCacheDao(database: AppDatabase): GithubCacheDao = database.githubCacheDao()

    @Provides
    @Singleton
    fun provideCustomProjectRepository(
        customProjectDao: CustomProjectDao,
        timeProvider: TimeProvider,
    ): CustomProjectRepository = DefaultCustomProjectRepository(
        dao = customProjectDao,
        timeProvider = timeProvider,
    )

    @Provides
    @Singleton
    fun provideJson(): Json = Json { ignoreUnknownKeys = true }

    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { context.preferencesDataStoreFile("user_preferences") },
        )

    @Provides
    fun provideUserPreferencesRepository(
        dataStore: DataStore<Preferences>,
    ): UserPreferencesRepository = DataStoreUserPreferencesRepository(dataStore)

    @Provides
    @Singleton
    fun provideTimeProvider(): TimeProvider = SystemTimeProvider

    @Provides
    @Singleton
    fun provideLinkClipboard(@ApplicationContext context: Context): LinkClipboard =
        AndroidLinkClipboard(context)

    @Provides
    @Singleton
    fun provideGithubApi(json: Json): GithubApi =
        GithubApiFactory.create(baseUrl = "https://api.github.com/", json = json)

    @Provides
    fun provideSeedDataSource(
        @ApplicationContext context: Context,
        json: Json,
    ): SeedDataSource = AssetSeedDataSource(context = context, json = json)

    @Provides
    fun provideRepoRepository(
        repoDao: RepoDao,
        githubCacheDao: GithubCacheDao,
        seedDataSource: SeedDataSource,
        githubApi: GithubApi,
        timeProvider: TimeProvider,
        json: Json,
    ): RepoRepository = DefaultRepoRepository(
        repoDao = repoDao,
        githubCacheDao = githubCacheDao,
        seedDataSource = seedDataSource,
        githubApi = githubApi,
        timeProvider = timeProvider,
        json = json,
    )
}
