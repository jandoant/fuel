package dev.jandoant.fuel.data.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Where and how this device syncs. Device-only: never synced and never part of a JSON backup. */
data class CloudSyncConfig(
    val baseUrl: String = DEFAULT_URL,
    val clientId: String = "",
    val clientSecret: String = "",
    val lastSyncAt: Long? = null,
    val lastError: String? = null,
) {
    val isConfigured: Boolean get() = baseUrl.startsWith("https://") && clientId.isNotBlank() && clientSecret.isNotBlank()

    companion object {
        const val DEFAULT_URL = "https://fuel.jandoant.workers.dev"
    }
}

private val Context.cloudSyncStore: DataStore<Preferences> by preferencesDataStore(name = "cloud_sync")

class CloudSyncSettings(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.cloudSyncStore)

    private object K {
        val url = stringPreferencesKey("url")
        val id = stringPreferencesKey("client_id")
        val secret = stringPreferencesKey("client_secret")
        val last = longPreferencesKey("last_sync")
        val error = stringPreferencesKey("last_error")
    }

    val config: Flow<CloudSyncConfig> = store.data.map { p ->
        CloudSyncConfig(
            baseUrl = p[K.url] ?: CloudSyncConfig.DEFAULT_URL,
            clientId = p[K.id].orEmpty(),
            clientSecret = p[K.secret].orEmpty(),
            lastSyncAt = p[K.last],
            lastError = p[K.error],
        )
    }

    suspend fun current(): CloudSyncConfig = config.first()

    suspend fun setCredentials(baseUrl: String, clientId: String, clientSecret: String) = store.edit {
        it[K.url] = baseUrl.trim()
        it[K.id] = clientId.trim()
        it[K.secret] = clientSecret.trim()
    }

    suspend fun recordResult(at: Long, error: String?) = store.edit {
        if (error == null) { it[K.last] = at; it.remove(K.error) } else it[K.error] = error
    }
}
