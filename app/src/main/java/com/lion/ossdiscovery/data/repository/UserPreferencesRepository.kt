package com.lion.ossdiscovery.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface UserPreferencesRepository {
    val hintDismissed: Flow<Boolean>
    suspend fun setHintDismissed(dismissed: Boolean)
}

class DataStoreUserPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) : UserPreferencesRepository {
    override val hintDismissed: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[KEY_HINT_DISMISSED] ?: false
    }

    override suspend fun setHintDismissed(dismissed: Boolean) {
        dataStore.edit { preferences ->
            preferences[KEY_HINT_DISMISSED] = dismissed
        }
    }

    private companion object {
        val KEY_HINT_DISMISSED = booleanPreferencesKey("discover_hint_dismissed")
    }
}
