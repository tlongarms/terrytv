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
import uk.terry.terrytv.data.ServerConfig
import uk.terry.terrytv.data.SettingsStore
import uk.terry.terrytv.data.TrackPref
import uk.terry.terrytv.data.XtreamApi
import uk.terry.terrytv.data.key

enum class Screen { Loading, Settings, Home, Player }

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

    /** Ticks every 30 s so now/next and progress bars move on. */
    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now.asStateFlow()

    val favourites: StateFlow<List<String>> = settings.favourites
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recents: StateFlow<List<String>> = settings.recents
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val trackPrefs: StateFlow<Map<String, TrackPref>> = settings.trackPrefs
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val allChannels: StateFlow<List<Channel>> = repo.data.map { it?.channels.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Favourites and Recent first, then Dispatcharr categories that have channels (spec H1, F1, R4). */
    val categories: StateFlow<List<CategoryRow>> = combine(repo.data, favourites, recents) { d, favs, recs ->
        if (d == null) emptyList() else {
            val counts = d.channels.groupingBy { it.categoryId }.eachCount()
            val keys = d.channels.map { it.key }.toSet()
            val virtual = listOf(
                CategoryRow(CAT_FAVOURITES, "Favourites", favs.count { it in keys }),
                CategoryRow(CAT_RECENT, "Recent", recs.count { it in keys }),
            )
            virtual + d.categories.mapNotNull { c -> counts[c.id]?.let { CategoryRow(c.id, c.name, it) } }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _selectedCategory = MutableStateFlow<String?>(null)

    val selectedCategory: StateFlow<String?> = combine(categories, _selectedCategory) { cats, sel ->
        sel?.takeIf { s -> cats.any { it.id == s } }
            ?: cats.firstOrNull { it.count > 0 && !it.id.startsWith("__") }?.id
            ?: cats.firstOrNull()?.id
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val channelsInCategory: StateFlow<List<Channel>> =
        combine(allChannels, selectedCategory, favourites, recents) { all, cat, favs, recs ->
            channelsFor(cat, all, favs, recs)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _playing = MutableStateFlow<Channel?>(null)
    val playing: StateFlow<Channel?> = _playing.asStateFlow()
    private var previous: Channel? = null

    /** The category the player zaps through: where the channel was chosen from. */
    private var playingCategory: String? = null

    /** Shown briefly after favourite changes, for example "Added to favourites". */
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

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
                // Open from the cache now; refresh quietly behind it (spec A1).
                _screen.value = Screen.Home
                // A cache from before quality badges existed is refreshed once in the background.
                val oldCache = repo.data.value?.channels?.let { list -> list.isNotEmpty() && list.none { it.quality != null } } == true
                refreshInBackground(cfg, force = oldCache)
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(30_000)
                _now.value = System.currentTimeMillis()
            }
        }
    }

    private suspend fun refreshInBackground(cfg: ServerConfig, force: Boolean) {
        repo.refresh(cfg, force)
        guideRepo.refresh(cfg, repo.data.value?.channels.orEmpty(), force)
    }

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
        channelsFor(categoryId, allChannels.value, favourites.value, recents.value)

    fun playingCategoryId(): String? = playingCategory ?: _playing.value?.categoryId

    fun selectCategory(id: String) {
        if (_selectedCategory.value == id) return
        _selectedCategory.value = id
        viewModelScope.launch { settings.setLastCategory(id) }
    }

    fun play(channel: Channel, fromCategory: String? = null) {
        val current = _playing.value
        if (current != null && current.id != channel.id) previous = current
        if (fromCategory != null) playingCategory = fromCategory
        else if (playingCategory == null) playingCategory = channel.categoryId
        _playing.value = channel
        lastFocusedId = channel.id
        _screen.value = Screen.Player
        viewModelScope.launch {
            settings.setLastChannel(channel.id)
            settings.pushRecent(channel.key)
        }
    }

    /** Next or previous channel in the category the channel was chosen from (spec P2). */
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

    fun channelByNumber(n: Int): Channel? = allChannels.value.firstOrNull { it.num == n }

    fun streamUrl(channel: Channel): String? = _config.value?.let { api.streamUrl(it, channel.id) }

    fun logoUrl(channel: Channel): String? = _config.value?.let { api.absoluteUrl(it, channel.logo) }

    fun isFavourite(channel: Channel): Boolean = channel.key in favourites.value

    /** Hold OK adds or removes a favourite (spec F1). */
    fun toggleFavourite(channel: Channel) {
        val list = favourites.value
        val added = channel.key !in list
        val next = if (added) list + channel.key else list - channel.key
        viewModelScope.launch { settings.setFavourites(next) }
        showToast(if (added) "Added ${channel.name} to favourites" else "Removed ${channel.name} from favourites")
    }

    /** Moves a favourite one place up (-1) or down (+1) (spec F2). */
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

    fun openSettings() {
        _screen.value = Screen.Settings
    }

    fun refreshNow() {
        val cfg = _config.value ?: return
        viewModelScope.launch { refreshInBackground(cfg, force = true) }
    }

    /** Tests the details; on success saves them, opens Home and loads everything in the background (spec S1). */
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
