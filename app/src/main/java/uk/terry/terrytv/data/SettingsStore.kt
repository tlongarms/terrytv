package uk.terry.terrytv.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/**
 * Settings kept on the device.
 * V1 note: the XC password is stored in app-private storage; encrypted storage is planned (spec, NFR Security).
 */
class SettingsStore(private val context: Context) {
    private object Keys {
        val server = stringPreferencesKey("server")
        val user = stringPreferencesKey("user")
        val pass = stringPreferencesKey("pass")
        val lastChannel = intPreferencesKey("last_channel")
        val lastCategory = stringPreferencesKey("last_category")
    }

    val config: Flow<ServerConfig?> = context.dataStore.data.map { p ->
        val cfg = ServerConfig(p[Keys.server].orEmpty(), p[Keys.user].orEmpty(), p[Keys.pass].orEmpty())
        cfg.takeIf { it.isComplete }
    }

    val lastChannel: Flow<Int?> = context.dataStore.data.map { it[Keys.lastChannel] }
    val lastCategory: Flow<String?> = context.dataStore.data.map { it[Keys.lastCategory] }

    suspend fun saveConfig(cfg: ServerConfig) {
        context.dataStore.edit {
            it[Keys.server] = cfg.server.trim()
            it[Keys.user] = cfg.user.trim()
            it[Keys.pass] = cfg.pass
        }
    }

    suspend fun setLastChannel(id: Int) {
        context.dataStore.edit { it[Keys.lastChannel] = id }
    }

    suspend fun setLastCategory(id: String) {
        context.dataStore.edit { it[Keys.lastCategory] = id }
    }
}
