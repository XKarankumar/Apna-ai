package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(name = "appgenius_settings")

data class WorkerSettings(
    val workerBaseUrl: String = "",
    val workerAuthToken: String = ""
)

class PreferencesRepository(private val context: Context) {

    private val workerUrlKey = stringPreferencesKey("worker_base_url")
    private val workerTokenKey = stringPreferencesKey("worker_auth_token")

    val settingsFlow: Flow<WorkerSettings> = context.studioDataStore.data.map { prefs ->
        WorkerSettings(
            workerBaseUrl = prefs[workerUrlKey].orEmpty().trim(),
            workerAuthToken = prefs[workerTokenKey].orEmpty().trim()
        )
    }

    suspend fun saveWorkerSettings(baseUrl: String, authToken: String) {
        context.studioDataStore.edit { prefs ->
            prefs[workerUrlKey] = baseUrl.trim().trimEnd('/')
            prefs[workerTokenKey] = authToken.trim()
        }
    }
}
