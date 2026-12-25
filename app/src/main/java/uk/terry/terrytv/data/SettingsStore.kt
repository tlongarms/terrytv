package uk.terry.terrytv.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import uk.terry.terrytv.BuildConfig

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
        val qualityPrefs = stringPreferencesKey("quality_prefs")
        val hiddenCategories = stringPreferencesKey("hidden_categories")
        val categoryOrder = stringPreferencesKey("category_order")
        val startOnLast = booleanPreferencesKey("start_on_last")
        val reminders = stringPreferencesKey("reminders")
        val vodResume = stringPreferencesKey("vod_resume")
        val smoothPrefs = stringPreferencesKey("smooth_prefs")
        val vodFavourites = stringPreferencesKey("vod_favourites")
        val seenVersion = intPreferencesKey("seen_version")
        val deviceName = stringPreferencesKey("device_name")
        val dvrKey = stringPreferencesKey("dvr_key")
        val vodWatched = stringPreferencesKey("vod_watched")
        val vodTracks = stringPreferencesKey("vod_tracks")
        val vodSearches = stringPreferencesKey("vod_searches")
        val boostPrefs = stringPreferencesKey("boost_prefs")
        val vodHistory = stringPreferencesKey("vod_history")
        val clock24 = booleanPreferencesKey("clock24")
        val accent = stringPreferencesKey("accent")
        val posterCols = intPreferencesKey("poster_cols")
        val vodHidden = stringPreferencesKey("vod_hidden")
        val vodOrder = stringPreferencesKey("vod_order")
        val checkinDay = stringPreferencesKey("checkin_day")
        val awayServer = stringPreferencesKey("away_server")
        val awayUser = stringPreferencesKey("away_user")
        val awayPass = stringPreferencesKey("away_pass")
        val lastPlace = booleanPreferencesKey("last_place_away")

        /**
         * What only makes sense for one server's own lists: channel, category, film and episode ids.
         * Each place keeps its own, so the same id on the other server never picks up the wrong title.
         */
        val perPlace: Set<Preferences.Key<*>> = setOf(
            lastChannel, lastCategory, favourites, recents, hiddenCategories, categoryOrder, reminders,
            vodResume, vodFavourites, vodWatched, vodHistory, vodHidden, vodOrder,
        )
    }

    /** Which server's lists are in use: home (Dispatcharr) or away (straight to the provider). */
    private val away = MutableStateFlow(false)
    fun setPlace(isAway: Boolean) { away.value = isAway }

    @Suppress("UNCHECKED_CAST")
    private fun <T> placed(key: Preferences.Key<T>, isAway: Boolean): Preferences.Key<T> =
        if (!isAway || key !in Keys.perPlace) key
        else if (key == Keys.lastChannel) intPreferencesKey("away_${key.name}") as Preferences.Key<T>
        else stringPreferencesKey("away_${key.name}") as Preferences.Key<T>

    private inner class View(private val p: Preferences, private val isAway: Boolean) {
        operator fun <T> get(key: Preferences.Key<T>): T? = p[placed(key, isAway)]
    }

    private inner class Edit(private val p: MutablePreferences, private val isAway: Boolean) {
        operator fun <T> get(key: Preferences.Key<T>): T? = p[placed(key, isAway)]
        operator fun <T> set(key: Preferences.Key<T>, value: T) { p[placed(key, isAway)] = value }
        fun <T> remove(key: Preferences.Key<T>) { p.remove(placed(key, isAway)) }
    }

    private val view: Flow<View> = combine(context.dataStore.data, away) { p, isAway -> View(p, isAway) }

    private suspend fun edit(block: (Edit) -> Unit) {
        val isAway = away.value
        context.dataStore.edit { block(Edit(it, isAway)) }
    }

    // ---- Away from home (v0.8) ----

    /** The provider's own address and login, used when the home server can't be reached; null when not set up. */
    val awayConfig: Flow<ServerConfig?> = view.map { p ->
        ServerConfig(p[Keys.awayServer].orEmpty(), p[Keys.awayUser].orEmpty(), p[Keys.awayPass].orEmpty()).takeIf { it.isComplete }
    }

    suspend fun saveAwayConfig(cfg: ServerConfig?) {
        edit {
            it[Keys.awayServer] = cfg?.server.orEmpty().trim()
            it[Keys.awayUser] = cfg?.user.orEmpty().trim()
            it[Keys.awayPass] = cfg?.pass.orEmpty()
        }
    }

    /** Forgets the away server's favourites, history and the rest, when it changes to another account. */
    suspend fun clearAwayState() {
        context.dataStore.edit { p -> Keys.perPlace.forEach { p.remove(placed(it, true)) } }
    }

    /** Where TerryTV was last used, so it opens there first. */
    val lastPlaceAway: Flow<Boolean> = view.map { it[Keys.lastPlace] ?: false }
    suspend fun setLastPlaceAway(on: Boolean) { edit { it[Keys.lastPlace] = on } }

    /** Home's favourites, whichever place is in use, to start the away list from. */
    val homeFavourites: Flow<List<String>> = context.dataStore.data.map { split(it[Keys.favourites]) }
    /** True once the away favourites exist, even if emptied since. */
    val awayFavouritesSet: Flow<Boolean> = context.dataStore.data.map { it[placed(Keys.favourites, true)] != null }

    /** Per channel key: the quality the user picked, for example "SD" (v0.3 merged duplicates). */
    val qualityPrefs: Flow<Map<String, String>> = view.map { p ->
        split(p[Keys.qualityPrefs]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            if (parts.size == 2) parts[0] to parts[1] else null
        }.toMap()
    }

    /** Category ids hidden in TerryTV only; Dispatcharr is untouched (v0.3). */
    val hiddenCategories: Flow<Set<String>> = view.map { split(it[Keys.hiddenCategories]).toSet() }

    /** Category ids in the user's order; categories not listed follow in Dispatcharr order. */
    val categoryOrder: Flow<List<String>> = view.map { split(it[Keys.categoryOrder]) }

    val startOnLast: Flow<Boolean> = view.map { it[Keys.startOnLast] ?: false }

    /** Reminders as "streamId|start|title|channelName". */
    val reminders: Flow<List<Reminder>> = view.map { p ->
        split(p[Keys.reminders]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            if (parts.size == 4) {
                val id = parts[0].toIntOrNull()
                val start = parts[1].toLongOrNull()
                if (id != null && start != null) Reminder(id, start, parts[2], parts[3]) else null
            } else null
        }
    }

    suspend fun setQualityPref(key: String, quality: String?) {
        edit { p ->
            val map = split(p[Keys.qualityPrefs]).associate { line ->
                val i = line.indexOf(SEP_FIELD)
                (if (i > 0) line.substring(0, i) else line) to line
            }.toMutableMap()
            if (quality == null) map.remove(key) else map[key] = key + SEP_FIELD + quality
            p[Keys.qualityPrefs] = map.values.joinToString(SEP_LINE)
        }
    }

    suspend fun setHiddenCategories(ids: Set<String>) {
        edit { it[Keys.hiddenCategories] = ids.joinToString(SEP_LINE) }
    }

    suspend fun setCategoryOrder(ids: List<String>) {
        edit { it[Keys.categoryOrder] = ids.joinToString(SEP_LINE) }
    }

    suspend fun setStartOnLast(on: Boolean) {
        edit { it[Keys.startOnLast] = on }
    }

    suspend fun setReminders(list: List<Reminder>) {
        edit { p ->
            p[Keys.reminders] = list.joinToString(SEP_LINE) {
                listOf(it.streamId.toString(), it.start.toString(), it.title.replace(SEP_LINE, " "), it.channelName.replace(SEP_LINE, " "))
                    .joinToString(SEP_FIELD)
            }
        }
    }

    /** Per channel key: smooth playback cushion in seconds (v0.4.1). Missing means off. */
    val smoothPrefs: Flow<Map<String, Int>> = view.map { p ->
        split(p[Keys.smoothPrefs]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            val secs = parts.getOrNull(1)?.toIntOrNull()
            if (parts.size == 2 && secs != null) parts[0] to secs else null
        }.toMap()
    }

    suspend fun setSmoothPref(key: String, seconds: Int) {
        edit { p ->
            val others = split(p[Keys.smoothPrefs]).filter { !it.startsWith(key + SEP_FIELD) }
            val line = if (seconds > 0) key + SEP_FIELD + seconds else null
            p[Keys.smoothPrefs] = (others + listOfNotNull(line)).joinToString(SEP_LINE)
        }
    }

    // ---- Display and Films/Series categories (v0.5.4) ----

    val clock24: Flow<Boolean> = view.map { it[Keys.clock24] ?: true }
    suspend fun setClock24(on: Boolean) { edit { it[Keys.clock24] = on } }

    val accent: Flow<String> = view.map { it[Keys.accent] ?: "Blue" }
    suspend fun setAccent(name: String) { edit { it[Keys.accent] = name } }

    val posterCols: Flow<Int> = view.map { it[Keys.posterCols] ?: 6 }
    suspend fun setPosterCols(n: Int) { edit { it[Keys.posterCols] = n } }

    /** Hidden Films/Series categories as "Films:<id>" or "Series:<id>". */
    val vodHidden: Flow<Set<String>> = view.map { split(it[Keys.vodHidden]).filter { s -> s.isNotEmpty() }.toSet() }
    suspend fun toggleVodHidden(key: String) {
        edit { p ->
            val now = split(p[Keys.vodHidden]).filter { it.isNotEmpty() }.toMutableSet()
            if (!now.add(key)) now.remove(key)
            p[Keys.vodHidden] = now.joinToString(SEP_LINE)
        }
    }

    /** Films/Series category order, same keys. */
    val vodOrder: Flow<List<String>> = view.map { split(it[Keys.vodOrder]).filter { s -> s.isNotEmpty() } }
    suspend fun setVodOrder(keys: List<String>) { edit { it[Keys.vodOrder] = keys.joinToString(SEP_LINE) } }

    /** Clear buttons in Settings (v0.5.4). */
    suspend fun clearVodHistory() { edit { it.remove(Keys.vodHistory) } }
    suspend fun clearResumePoints() { edit { it.remove(Keys.vodResume) } }
    suspend fun clearVodWatched() { edit { it.remove(Keys.vodWatched) } }

    /** Finished films and episodes, newest first (v0.5.4): key, finished at (epoch seconds), series id. */
    val vodHistory: Flow<List<Triple<String, Long, Int?>>> = view.map { p ->
        split(p[Keys.vodHistory]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            val at = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            Triple(parts[0], at, parts.getOrNull(2)?.toIntOrNull())
        }
    }

    suspend fun addVodHistory(key: String, seriesId: Int?) {
        edit { p ->
            val others = split(p[Keys.vodHistory]).filter { it.isNotEmpty() && !it.startsWith(key + SEP_FIELD) }
            val line = listOf(key, (System.currentTimeMillis() / 1000).toString(), seriesId?.toString().orEmpty()).joinToString(SEP_FIELD)
            p[Keys.vodHistory] = (listOf(line) + others).take(300).joinToString(SEP_LINE)
        }
    }

    /** Per channel key: volume boost in dB (v0.5.3). Missing means off. */
    val boostPrefs: Flow<Map<String, Int>> = view.map { p ->
        split(p[Keys.boostPrefs]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            val db = parts.getOrNull(1)?.toIntOrNull()
            if (parts.size == 2 && db != null) parts[0] to db else null
        }.toMap()
    }

    suspend fun setBoostPref(key: String, db: Int) {
        edit { p ->
            val others = split(p[Keys.boostPrefs]).filter { !it.startsWith(key + SEP_FIELD) }
            val line = if (db > 0) key + SEP_FIELD + db else null
            p[Keys.boostPrefs] = (others + listOfNotNull(line)).joinToString(SEP_LINE)
        }
    }

    /** Favourite films and series (FB4): "m:<id>" or "s:<id>" to when it was last opened (epoch seconds). */
    val vodFavourites: Flow<Map<String, Long>> = view.map { p ->
        split(p[Keys.vodFavourites]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            if (parts[0].isEmpty()) null else parts[0] to (parts.getOrNull(1)?.toLongOrNull() ?: 0L)
        }.toMap()
    }

    suspend fun setVodFavourites(map: Map<String, Long>) {
        edit { p ->
            p[Keys.vodFavourites] = map.entries.joinToString(SEP_LINE) { it.key + SEP_FIELD + it.value }
        }
    }

    /** Films and episodes watched to the end or marked watched (v0.5.3): "m:<id>" and "e:<id>". */
    val vodWatched: Flow<Set<String>> = view.map { split(it[Keys.vodWatched]).filter { s -> s.isNotEmpty() }.toSet() }

    suspend fun setVodWatched(keys: Collection<String>, watched: Boolean) {
        edit { p ->
            val now = split(p[Keys.vodWatched]).filter { it.isNotEmpty() }.toMutableSet()
            if (watched) now += keys else now -= keys.toSet()
            p[Keys.vodWatched] = now.joinToString(SEP_LINE)
        }
    }

    /** Audio and subtitle language for films and episodes (v0.5.3): audio, text ("off" = no subtitles). */
    val vodTracks: Flow<Pair<String?, String?>> = view.map { p ->
        val parts = p[Keys.vodTracks].orEmpty().split(SEP_FIELD)
        parts.getOrNull(0)?.takeIf { it.isNotEmpty() } to parts.getOrNull(1)?.takeIf { it.isNotEmpty() }
    }

    suspend fun setVodTracks(audio: String?, text: String?) {
        edit { it[Keys.vodTracks] = audio.orEmpty() + SEP_FIELD + text.orEmpty() }
    }

    /** Recent Films and Series searches (v0.5.3): kind to newest-first queries, five each. */
    val vodSearches: Flow<Map<String, List<String>>> = view.map { p ->
        split(p[Keys.vodSearches]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            if (parts.size == 2 && parts[1].isNotBlank()) parts[0] to parts[1] else null
        }.groupBy({ it.first }, { it.second })
    }

    suspend fun addVodSearch(kind: String, query: String) {
        val q = query.trim()
        if (q.length < 2) return
        edit { p ->
            val all = split(p[Keys.vodSearches]).filter { it.contains(SEP_FIELD) }
            val mine = all.filter { it.startsWith(kind + SEP_FIELD) }.map { it.substringAfter(SEP_FIELD) }
            val others = all.filter { !it.startsWith(kind + SEP_FIELD) }
            val next = (listOf(q) + mine.filter { !it.equals(q, ignoreCase = true) }).take(5)
            p[Keys.vodSearches] = (next.map { kind + SEP_FIELD + it } + others).joinToString(SEP_LINE)
        }
    }

    /** Dispatcharr API key for recordings (v0.7); empty means recordings aren't connected. */
    val dvrKey: Flow<String> = view.map { it[Keys.dvrKey].orEmpty() }

    suspend fun setDvrKey(key: String) {
        edit { it[Keys.dvrKey] = key.trim() }
    }

    /** Name of this TV in check-ins (FB7); empty means a default from the model. */
    val deviceName: Flow<String> = view.map { it[Keys.deviceName].orEmpty() }

    suspend fun setDeviceName(name: String) {
        edit { it[Keys.deviceName] = name.trim() }
    }

    /** Day of the last "started" check-in, so it is sent at most once a day. */
    val checkinDay: Flow<String> = view.map { it[Keys.checkinDay].orEmpty() }

    suspend fun setCheckinDay(day: String) {
        edit { it[Keys.checkinDay] = day }
    }

    /** Last version whose "What's new" was shown (v0.5.1). */
    val seenVersion: Flow<Int> = view.map { it[Keys.seenVersion] ?: 0 }

    suspend fun setSeenVersion(code: Int) {
        edit { it[Keys.seenVersion] = code }
    }

    /** Resume points for films and episodes, newest first (v0.4). */
    val resumePoints: Flow<List<ResumePoint>> = view.map { p ->
        split(p[Keys.vodResume]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            if (parts.size < 4) return@mapNotNull null
            val pos = parts[1].toLongOrNull() ?: return@mapNotNull null
            ResumePoint(parts[0], pos, parts[2].toLongOrNull() ?: 0L, parts[3].toLongOrNull() ?: 0L, parts.getOrNull(4)?.toIntOrNull())
        }
    }

    /** Saves where playback stopped; null position removes it (watched to the end). */
    suspend fun setResume(key: String, positionMs: Long?, durationMs: Long, seriesId: Int?) {
        edit { p ->
            val others = split(p[Keys.vodResume]).filter { !it.startsWith(key + SEP_FIELD) }
            val line = positionMs?.let {
                listOf(key, it.toString(), durationMs.toString(), System.currentTimeMillis().toString(), seriesId?.toString().orEmpty())
                    .joinToString(SEP_FIELD)
            }
            p[Keys.vodResume] = (listOfNotNull(line) + others).take(MAX_RESUME).joinToString(SEP_LINE)
        }
    }

    /** Favourite channel keys, in the user's order (spec F1, F2). */
    val favourites: Flow<List<String>> = view.map { split(it[Keys.favourites]) }

    /** Most recent channel keys first, at most [MAX_RECENTS] (spec R4). */
    val recents: Flow<List<String>> = view.map { split(it[Keys.recents]) }

    /** Per channel key: preferred audio and subtitle language (spec R3). */
    val trackPrefs: Flow<Map<String, TrackPref>> = view.map { p ->
        split(p[Keys.trackPrefs]).mapNotNull { line ->
            val parts = line.split(SEP_FIELD)
            if (parts.size == 3) parts[0] to TrackPref(parts[1].ifEmpty { null }, parts[2].ifEmpty { null }) else null
        }.toMap()
    }

    suspend fun setFavourites(keys: List<String>) {
        edit { it[Keys.favourites] = keys.joinToString(SEP_LINE) }
    }

    suspend fun pushRecent(key: String) {
        edit {
            val list = listOf(key) + split(it[Keys.recents]).filter { k -> k != key }
            it[Keys.recents] = list.take(MAX_RECENTS).joinToString(SEP_LINE)
        }
    }

    suspend fun setTrackPref(key: String, pref: TrackPref) {
        edit { p ->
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
        const val MAX_RESUME = 300
        private const val SEP_LINE = "\n"
        private const val SEP_FIELD = "\u001F"
    }

    val config: Flow<ServerConfig?> = view.map { p ->
        val cfg = ServerConfig(p[Keys.server].orEmpty(), p[Keys.user].orEmpty(), p[Keys.pass].orEmpty())
        // Nothing saved yet: use the login baked into a "family" build (empty in normal builds).
        val preset = ServerConfig(BuildConfig.PRESET_SERVER, BuildConfig.PRESET_USER, BuildConfig.PRESET_PASS)
        cfg.takeIf { it.isComplete } ?: preset.takeIf { it.isComplete }
    }

    val lastChannel: Flow<Int?> = view.map { it[Keys.lastChannel] }
    val lastCategory: Flow<String?> = view.map { it[Keys.lastCategory] }

    suspend fun saveConfig(cfg: ServerConfig) {
        edit {
            it[Keys.server] = cfg.server.trim()
            it[Keys.user] = cfg.user.trim()
            it[Keys.pass] = cfg.pass
        }
    }

    suspend fun setLastChannel(id: Int) {
        edit { it[Keys.lastChannel] = id }
    }

    suspend fun setLastCategory(id: String) {
        edit { it[Keys.lastCategory] = id }
    }
}
