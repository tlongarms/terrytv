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
        val favourites = stringPreferencesKey("favourites")
        val recents = stringPreferencesKey("recents")
        val trackPrefs = stringPreferencesKey("track_prefs")
    }

    /** Favourite channel keys, in the user's order (spec F1, F2). */
    val favourites: Flow<List<String>> = context.dataStore.data.map { split(it[Keys.favourites]) }

    /** Most recent channel keys first, at most [MAX_RECENTS] (spec R4). */
    val recents: Flow<List<String>> = context.dataStore.data.map { split(it[Keys.recents]) }

    /** Per channel key: preferred audio and subtitle language (spec R3). */
    val trackPrefs: Flow<Map<String, TrackPref>> = context.dataStore.data.map { p ->
        split(p[Keys.trackPrefs]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            if (parts.size == 3) parts[0] to TrackPref(parts[1].ifEmpty { null }, parts[2].ifEmpty { null }) else null
        }.toMap()
    }

    suspend fun setFavourites(keys: List<String>) {
        context.dataStore.edit { it[Keys.favourites] = keys.joinToString(SEP_LINE) }
    }

    suspend fun pushRecent(key: String) {
        context.dataStore.edit {
            val list = listOf(key) + split(it[Keys.recents]).filter { k -> k != key }
            it[Keys.recents] = list.take(MAX_RECENTS).joinToString(SEP_LINE)
        }
    }

    suspend fun setTrackPref(key: String, pref: TrackPref) {
        context.dataStore.edit { p ->
            val map = split(p[Keys.trackPrefs]).associate { line ->
                val i = line.indexOf(SEP_FIELD)
                (if (i > 0) line.substring(0, i) else line) to line
            }.toMutableMap()
            map[key] = listOf(key, pref.audio.orEmpty(), pref.text.orEmpty()).joinToString(SEP_FIELD)
            p[Keys.trackPrefs] = map.values.joinToString(SEP_LINE)
        }
    }

    private fun split(s: String?): List<String> = s?.split(SEP_LINE)?.filter { it.isNotEmpty() }.orEmpty()

    companion object {
        const val MAX_RECENTS = 20
        private const val SEP_LINE = "\n"
        private const val SEP_FIELD = "\u001F"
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
