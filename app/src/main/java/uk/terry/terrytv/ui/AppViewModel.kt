package uk.terry.terrytv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uk.terry.terrytv.data.AccountStatus
import uk.terry.terrytv.data.CategoryRow
import uk.terry.terrytv.data.Channel
import uk.terry.terrytv.data.ChannelRepository
import uk.terry.terrytv.data.GuideCache
import uk.terry.terrytv.data.GuideRepository
import uk.terry.terrytv.data.Programme
import uk.terry.terrytv.data.Reminder
import uk.terry.terrytv.data.ServerConfig
import uk.terry.terrytv.data.SettingsStore
import uk.terry.terrytv.data.TrackPref
import uk.terry.terrytv.data.XtreamApi
import uk.terry.terrytv.data.key
import uk.terry.terrytv.data.nowNext
import uk.terry.terrytv.data.qualityRank
import uk.terry.terrytv.data.upcoming

enum class Screen { Loading, Settings, Home, Guide, Player }

const val CAT_FAVOURITES = "__favourites"
const val CAT_RECENT = "__recent"

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val api = XtreamApi()
    private val settings = SettingsStore(app)
    private val repo = ChannelRepository(app, api)
    private val guideRepo = GuideRepository(app, api)

    private val _screen = MutableStateFlow(Screen.Loading)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _config = MutableStateFlow<ServerConfig?>(null)
    val config: StateFlow<ServerConfig?> = _config.asStateFlow()

    val refreshing: StateFlow<Boolean> = combine(repo.refreshing, guideRepo.refreshing) { a, b -> a || b }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val lastError: StateFlow<String?> = repo.lastError
    val guideError: StateFlow<String?> = guideRepo.lastError
    val hasData: StateFlow<Boolean> = repo.data.map { it != null && it.channels.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val lastRefreshAt: StateFlow<Long?> = repo.data.map { it?.savedAt }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val guide: StateFlow<GuideCache?> = guideRepo.guide

    /** Ticks every 30 s so now/next, progress bars and reminders move on. */
    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now.asStateFlow()

    val favourites: StateFlow<List<String>> = settings.favourites
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recents: StateFlow<List<String>> = settings.recents
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val trackPrefs: StateFlow<Map<String, TrackPref>> = settings.trackPrefs
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    private val qualityPrefs: StateFlow<Map<String, String>> = settings.qualityPrefs
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val hiddenCategories: StateFlow<Set<String>> = settings.hiddenCategories
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    private val categoryOrder: StateFlow<List<String>> = settings.categoryOrder
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val startOnLast: StateFlow<Boolean> = settings.startOnLast
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val reminders: StateFlow<List<Reminder>> = settings.reminders
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * Duplicate channels merged (v0.3): channels in the same category with the same cleaned name
     * become one entry. The map is primary id -> all versions, best quality first.
     */
    private val variants: StateFlow<Map<Int, List<Channel>>> = repo.data.map { d ->
        d?.channels.orEmpty()
            .groupBy { it.categoryId + "|" + it.name.lowercase().replace(Regex("[^a-z0-9]"), "") }
            .values
            .map { group -> group.sortedWith(compareByDescending<Channel> { it.qualityRank }.thenBy { it.num }) }
            .associateBy { it.first().id }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** One entry per channel after merging, in channel number order. */
    private val merged: StateFlow<List<Channel>> = variants.map { m -> m.values.map { it.first() }.sortedBy { it.num } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Every Dispatcharr category with a channel, in the user's order, hidden ones included (for Settings). */
    val allCategories: StateFlow<List<CategoryRow>> = combine(repo.data, merged, categoryOrder) { d, all, order ->
        if (d == null) emptyList() else {
            val counts = all.groupingBy { it.categoryId }.eachCount()
            val rows = d.categories.mapNotNull { c -> counts[c.id]?.let { CategoryRow(c.id, prettyCategory(c.name), it) } }
            val pos = order.withIndex().associate { it.value to it.index }
            rows.withIndex().sortedBy { (i, r) -> pos[r.id] ?: (order.size + i) }.map { it.value }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** What the rail and guide chips show: Favourites, Recent, then visible categories. */
    val categories: StateFlow<List<CategoryRow>> =
        combine(allCategories, merged, favourites, recents, hiddenCategories) { cats, all, favs, recs, hidden ->
            if (all.isEmpty()) emptyList() else {
                val keys = all.map { it.key }.toSet()
                listOf(
                    CategoryRow(CAT_FAVOURITES, "Favourites", favs.count { it in keys }),
                    CategoryRow(CAT_RECENT, "Recent", recs.count { it in keys }),
                ) + cats.filter { it.id !in hidden }
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _selectedCategory = MutableStateFlow<String?>(null)

    val selectedCategory: StateFlow<String?> = combine(categories, _selectedCategory) { cats, sel ->
        sel?.takeIf { s -> cats.any { it.id == s } }
            ?: cats.firstOrNull { it.count > 0 && !it.id.startsWith("__") }?.id
            ?: cats.firstOrNull()?.id
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val channelsInCategory: StateFlow<List<Channel>> =
        combine(merged, selectedCategory, favourites, recents) { all, cat, favs, recs ->
            channelsFor(cat, all, favs, recs)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The channel as the user chose it (the merged entry). */
    private val _playing = MutableStateFlow<Channel?>(null)
    val playing: StateFlow<Channel?> = _playing.asStateFlow()

    /** The version actually streaming: best quality, the user's pick, or a fallback. */
    private val _playingVariant = MutableStateFlow<Channel?>(null)
    val playingVariant: StateFlow<Channel?> = _playingVariant.asStateFlow()

    private var previous: Channel? = null
    private var playingCategory: String? = null

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    /** A reminder whose programme is starting, shown as a banner on any screen. */
    private val _dueReminder = MutableStateFlow<Reminder?>(null)
    val dueReminder: StateFlow<Reminder?> = _dueReminder.asStateFlow()

    /** Channel to put focus on when Home opens: the one last watched. */
    var lastFocusedId: Int? = null
        private set

    init {
        viewModelScope.launch {
            repo.loadCache()
            guideRepo.loadCache()
            _selectedCategory.value = settings.lastCategory.first()
            val lastId = settings.lastChannel.first()
            lastFocusedId = lastId
            val cfg = settings.config.first()
            _config.value = cfg
            if (cfg == null) {
                _screen.value = Screen.Settings
            } else {
                val last = lastId?.let { id -> repo.data.value?.channels?.firstOrNull { it.id == id } }
                if (settings.startOnLast.first() && last != null) {
                    play(last) // spec S4
                } else {
                    _screen.value = Screen.Home
                }
                // Open from the cache now; refresh quietly behind it (spec A1).
                val oldCache = repo.data.value?.channels?.let { list -> list.isNotEmpty() && list.none { it.quality != null } } == true
                refreshInBackground(cfg, force = oldCache)
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(30_000)
                _now.value = System.currentTimeMillis()
                checkReminders()
            }
        }
    }

    private suspend fun refreshInBackground(cfg: ServerConfig, force: Boolean) {
        repo.refresh(cfg, force)
        guideRepo.refresh(cfg, repo.data.value?.channels.orEmpty(), force)
    }

    private fun prettyCategory(name: String) = name.replace(Regex("^[A-Z]{2,3}\\s*\\|\\s*"), "").trim()

    private fun channelsFor(cat: String?, all: List<Channel>, favs: List<String>, recs: List<String>): List<Channel> {
        val byKey = all.associateBy { it.key }
        return when (cat) {
            CAT_FAVOURITES -> favs.mapNotNull { byKey[it] }
            CAT_RECENT -> recs.mapNotNull { byKey[it] }
            null -> emptyList()
            else -> all.filter { it.categoryId == cat }
        }
    }

    fun channelsFor(categoryId: String?): List<Channel> =
        channelsFor(categoryId, merged.value, favourites.value, recents.value)

    fun playingCategoryId(): String? = playingCategory ?: _playing.value?.categoryId

    // ---- Duplicates and quality -------------------------------------------------------------

    /** All versions of a merged channel, best first. */
    fun variantsOf(channel: Channel): List<Channel> = variants.value[channel.id] ?: listOf(channel)

    /** The merged entry that a channel (possibly a lower-quality version) belongs to. */
    private fun primaryOf(channel: Channel): Channel =
        variants.value.values.firstOrNull { list -> list.any { it.id == channel.id } }?.first() ?: channel

    /** Lower versions available, for the "+ SD" label. */
    fun otherQualities(channel: Channel): String? =
        variantsOf(channel).drop(1).mapNotNull { it.quality }.distinct().takeIf { it.isNotEmpty() }?.joinToString(" ") { "+ $it" }

    private fun preferredVariant(primary: Channel): Channel {
        val list = variantsOf(primary)
        val pref = qualityPrefs.value[primary.key] ?: return list.first()
        return list.firstOrNull { (it.quality ?: it.rawName) == pref } ?: list.first()
    }

    /** User picked a version in the player menu; remembered for this channel. */
    fun chooseVariant(variant: Channel) {
        val primary = _playing.value ?: return
        _playingVariant.value = variant
        val best = variantsOf(primary).first()
        viewModelScope.launch {
            settings.setQualityPref(primary.key, if (variant.id == best.id) null else (variant.quality ?: variant.rawName))
        }
    }

    /** After repeated failures, drop to the next version down. Returns false if there is none. */
    fun fallbackVariant(): Boolean {
        val primary = _playing.value ?: return false
        val current = _playingVariant.value ?: return false
        val list = variantsOf(primary)
        val next = list.getOrNull(list.indexOfFirst { it.id == current.id } + 1) ?: return false
        _playingVariant.value = next
        showToast("Switched to ${next.quality ?: "another version"} after playback problems")
        return true
    }

    // ---- Guide helpers ----------------------------------------------------------------------

    private fun guideIdOf(channel: Channel): Int =
        variantsOf(channel).firstOrNull { guide.value?.byChannel?.get(it.id)?.isNotEmpty() == true }?.id ?: channel.id

    /** Guide data for a merged channel: from whichever version has it. */
    fun programmesOf(channel: Channel): List<Programme> =
        guide.value?.byChannel?.get(guideIdOf(channel)).orEmpty()

    fun nowNextOf(channel: Channel, now: Long): Pair<Programme?, Programme?> = guide.value.nowNext(guideIdOf(channel), now)

    fun upcomingOf(channel: Channel, now: Long, count: Int): List<Programme> = guide.value.upcoming(guideIdOf(channel), now, count)

    // ---- Navigation and playback ------------------------------------------------------------

    fun selectCategory(id: String) {
        if (_selectedCategory.value == id) return
        _selectedCategory.value = id
        viewModelScope.launch { settings.setLastCategory(id) }
    }

    fun play(channel: Channel, fromCategory: String? = null) {
        val primary = primaryOf(channel)
        val current = _playing.value
        if (current != null && current.id != primary.id) previous = current
        if (fromCategory != null) playingCategory = fromCategory
        else if (playingCategory == null) playingCategory = primary.categoryId
        _playing.value = primary
        // A specific lower version typed by number plays as typed; otherwise the preferred version.
        _playingVariant.value = if (channel.id != primary.id) channel else preferredVariant(primary)
        lastFocusedId = primary.id
        _screen.value = Screen.Player
        viewModelScope.launch {
            settings.setLastChannel(primary.id)
            settings.pushRecent(primary.key)
        }
    }

    fun zap(delta: Int) {
        val current = _playing.value ?: return
        val list = channelsFor(playingCategoryId()).ifEmpty { channelsFor(current.categoryId) }
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
        play(list[(idx + delta).mod(list.size)])
    }

    fun previousChannel(): Boolean {
        val p = previous ?: return false
        play(p)
        return true
    }

    fun channelByNumber(n: Int): Channel? = repo.data.value?.channels?.firstOrNull { it.num == n }

    fun channelById(id: Int): Channel? = repo.data.value?.channels?.firstOrNull { it.id == id }

    fun streamUrl(channel: Channel): String? = _config.value?.let { api.streamUrl(it, channel.id) }

    fun logoUrl(channel: Channel): String? = _config.value?.let { api.absoluteUrl(it, channel.logo) }

    fun imageUrl(url: String?): String? = _config.value?.let { api.absoluteUrl(it, url) }

    // ---- Favourites and tracks --------------------------------------------------------------

    fun isFavourite(channel: Channel): Boolean = channel.key in favourites.value

    fun toggleFavourite(channel: Channel) {
        val primary = primaryOf(channel)
        val list = favourites.value
        val added = primary.key !in list
        val next = if (added) list + primary.key else list - primary.key
        viewModelScope.launch { settings.setFavourites(next) }
        showToast(if (added) "Added ${primary.name} to favourites" else "Removed ${primary.name} from favourites")
    }

    fun moveFavourite(channel: Channel, delta: Int) {
        val list = favourites.value.toMutableList()
        val i = list.indexOf(channel.key)
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.removeAt(i)
        list.add(j, channel.key)
        viewModelScope.launch { settings.setFavourites(list) }
    }

    fun trackPrefFor(channel: Channel): TrackPref = trackPrefs.value[channel.key] ?: TrackPref()

    fun setTrackPref(channel: Channel, pref: TrackPref) {
        viewModelScope.launch { settings.setTrackPref(channel.key, pref) }
    }

    // ---- Categories (Settings) --------------------------------------------------------------

    fun toggleCategoryHidden(id: String) {
        val set = hiddenCategories.value
        viewModelScope.launch { settings.setHiddenCategories(if (id in set) set - id else set + id) }
    }

    fun moveCategory(id: String, delta: Int) {
        val ids = allCategories.value.map { it.id }.toMutableList()
        val i = ids.indexOf(id)
        val j = i + delta
        if (i < 0 || j !in ids.indices) return
        ids.removeAt(i)
        ids.add(j, id)
        viewModelScope.launch { settings.setCategoryOrder(ids) }
    }

    fun setStartOnLast(on: Boolean) {
        viewModelScope.launch { settings.setStartOnLast(on) }
    }

    // ---- Reminders (spec G3) ----------------------------------------------------------------

    fun hasReminder(channel: Channel, p: Programme): Boolean =
        reminders.value.any { it.streamId == channel.id && it.start == p.start }

    fun toggleReminder(channel: Channel, p: Programme) {
        val list = reminders.value
        val existing = list.firstOrNull { it.streamId == channel.id && it.start == p.start }
        val next = if (existing != null) list - existing else list + Reminder(channel.id, p.start, p.title, channel.name)
        viewModelScope.launch { settings.setReminders(next) }
        showToast(if (existing != null) "Reminder removed" else "Reminder set for ${p.title} at ${hhmm(p.start)}")
    }

    private fun checkReminders() {
        val now = _now.value
        val due = reminders.value.filter { it.start <= now + 60_000 }
        if (due.isEmpty()) return
        val current = due.filter { it.start > now - 10 * 60_000 }.maxByOrNull { it.start }
        if (current != null) _dueReminder.value = current
        viewModelScope.launch { settings.setReminders(reminders.value - due.toSet()) }
        viewModelScope.launch {
            delay(15_000)
            if (_dueReminder.value == current) _dueReminder.value = null
        }
    }

    fun dismissReminder() {
        _dueReminder.value = null
    }

    fun watchReminder() {
        val r = _dueReminder.value ?: return
        _dueReminder.value = null
        channelById(r.streamId)?.let { play(it) }
    }

    // ---- Misc --------------------------------------------------------------------------------

    fun showToast(text: String) {
        _toast.value = text
        viewModelScope.launch {
            delay(2_500)
            if (_toast.value == text) _toast.value = null
        }
    }

    fun goHome() {
        _screen.value = if (_config.value == null) Screen.Settings else Screen.Home
    }

    fun openGuide() {
        _screen.value = Screen.Guide
    }

    fun openFavourites() {
        selectCategory(CAT_FAVOURITES)
        _screen.value = Screen.Home
    }

    fun openSettings() {
        _screen.value = Screen.Settings
    }

    fun refreshNow() {
        val cfg = _config.value ?: return
        viewModelScope.launch { refreshInBackground(cfg, force = true) }
    }

    suspend fun testAndSave(cfg: ServerConfig): AccountStatus {
        val status = try {
            api.checkAccount(cfg)
        } catch (e: Exception) {
            AccountStatus(false, e.message ?: "Could not reach the server")
        }
        if (status.ok) {
            val changed = _config.value?.let { it.base != cfg.base || it.user != cfg.user } ?: true
            settings.saveConfig(cfg)
            _config.value = cfg
            if (changed) {
                repo.clear()
                guideRepo.clear()
            }
            _screen.value = Screen.Home
            viewModelScope.launch { refreshInBackground(cfg, force = true) }
        }
        return status
    }
}
