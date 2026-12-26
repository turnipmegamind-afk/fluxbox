package com.example.idm.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val connections: Int = 8,
    val maxParallel: Int = 3,
    val globalLimitKbps: Int = 0,
    val wifiOnly: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val treeUri: String? = null,
)

private val Context.dataStore by preferencesDataStore("settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val connections = intPreferencesKey("connections")
    private val maxParallel = intPreferencesKey("max_parallel")
    private val limit = intPreferencesKey("global_limit")
    private val wifiOnly = booleanPreferencesKey("wifi_only")
    private val theme = stringPreferencesKey("theme")
    private val tree = stringPreferencesKey("tree_uri")

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            connections = p[connections] ?: 8,
            maxParallel = p[maxParallel] ?: 3,
            globalLimitKbps = p[limit] ?: 0,
            wifiOnly = p[wifiOnly] ?: false,
            theme = ThemeMode.entries.firstOrNull { it.name == p[theme] } ?: ThemeMode.SYSTEM,
            treeUri = p[tree],
        )
    }

    suspend fun update(value: Settings) {
        context.dataStore.edit { p ->
            p[connections] = value.connections.coerceIn(1, 16)
            p[maxParallel] = value.maxParallel.coerceIn(1, 6)
            p[limit] = value.globalLimitKbps.coerceAtLeast(0)
            p[wifiOnly] = value.wifiOnly
            p[theme] = value.theme.name
            val uri = value.treeUri
            if (uri == null) p.remove(tree) else p[tree] = uri
        }
    }
}
