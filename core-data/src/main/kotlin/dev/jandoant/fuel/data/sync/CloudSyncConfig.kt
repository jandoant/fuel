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

/**
 * Where this device syncs and the sync key it sends (decision #56). Device-only: never synced and never part of a
 * JSON backup.
 */
data class CloudSyncConfig(
    val baseUrl: String = DEFAULT_URL,
    val key: String = "",
    val lastSyncAt: Long? = null,
    val lastError: String? = null,
) {
    val isConfigured: Boolean get() = baseUrl.startsWith("https://") && key.length >= MIN_KEY_LENGTH

    companion object {
        const val DEFAULT_URL = "https://fuel.jandoant.workers.dev"
        /** Same minimum as the Worker (worker/src/auth.ts). */
        const val MIN_KEY_LENGTH = 32

        /** A new random key: 32 bytes as 64 hex characters. */
        fun newKey(): String {
            val bytes = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}

private val Context.cloudSyncStore: DataStore<Preferences> by preferencesDataStore(name = "cloud_sync")

class CloudSyncSettings(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.cloudSyncStore)

    private object K {
        val url = stringPreferencesKey("url")
        val key = stringPreferencesKey("sync_key")
        val last = longPreferencesKey("last_sync")
        val error = stringPreferencesKey("last_error")
    }

    val config: Flow<CloudSyncConfig> = store.data.map { p ->
        CloudSyncConfig(
            baseUrl = p[K.url] ?: CloudSyncConfig.DEFAULT_URL,
            key = p[K.key].orEmpty(),
            lastSyncAt = p[K.last],
            lastError = p[K.error],
        )
    }

    suspend fun current(): CloudSyncConfig = config.first()

    suspend fun setCredentials(baseUrl: String, key: String) = store.edit {
        it[K.url] = baseUrl.trim()
        it[K.key] = key.trim()
    }

    suspend fun recordResult(at: Long, error: String?) = store.edit {
        if (error == null) { it[K.last] = at; it.remove(K.error) } else it[K.error] = error
    }
}
