package com.sade.muzik.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

object PrefKeys {
    val THEME = stringPreferencesKey("theme")
    val SORT = stringPreferencesKey("sort")
    val SORT_ASC = booleanPreferencesKey("sort_asc")
    val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
    val EQ_PRESET = stringPreferencesKey("eq_preset")
    val EQ_LEVELS = stringPreferencesKey("eq_levels")
    val EQ_BASS = intPreferencesKey("eq_bass")
    val EQ_VIRT = intPreferencesKey("eq_virt")
}

class Prefs(private val ctx: Context) {
    val theme: Flow<String> = ctx.dataStore.data.map { it[PrefKeys.THEME] ?: "system" }
    val sort: Flow<String> = ctx.dataStore.data.map { it[PrefKeys.SORT] ?: "name" }
    val sortAsc: Flow<Boolean> = ctx.dataStore.data.map { it[PrefKeys.SORT_ASC] ?: true }

    suspend fun setTheme(value: String) {
        ctx.dataStore.edit { it[PrefKeys.THEME] = value }
    }

    suspend fun setSort(key: String, asc: Boolean) {
        ctx.dataStore.edit {
            it[PrefKeys.SORT] = key
            it[PrefKeys.SORT_ASC] = asc
        }
    }
}
