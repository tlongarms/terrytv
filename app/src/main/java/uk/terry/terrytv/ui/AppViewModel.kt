package uk.terry.terrytv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import uk.terry.terrytv.data.ServerConfig
import uk.terry.terrytv.data.SettingsStore
import uk.terry.terrytv.data.XtreamApi

enum class Screen { Loading, Settings, Home, Player }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val api = XtreamApi()
    private val settings = SettingsStore(app)
    private val repo = ChannelRepository(app, api)

    private val _screen = MutableStateFlow(Screen.Loading)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _config = MutableStateFlow<ServerConfig?>(null)
    val config: StateFlow<ServerConfig?> = _config.asStateFlow()

    val refreshing: StateFlow<Boolean> = repo.refreshing
    val lastError: StateFlow<String?> = repo.lastError
    val hasData: StateFlow<Boolean> = repo.data.map { it != null && it.channels.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val lastRefreshAt: StateFlow<Long?> = repo.data.map { it?.savedAt }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Categories that have at least one channel, in Dispatcharr order (spec H1). */
    val categories: StateFlow<List<CategoryRow>> = repo.data.map { d ->
        if (d == null) emptyList() else {
            val counts = d.channels.groupingBy { it.categoryId }.eachCount()
            d.categories.mapNotNull { c -> counts[c.id]?.let { CategoryRow(c.id, c.name, it) } }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _selectedCategory = MutableStateFlow<String?>(null)

    /** The chosen category, falling back to the first one when the saved one no longer exists. */
    val selectedCategory: StateFlow<String?> = combine(categories, _selectedCategory) { cats, sel ->
        sel?.takeIf { s -> cats.any { it.id == s } } ?: cats.firstOrNull()?.id
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val channelsInCategory: StateFlow<List<Channel>> = combine(repo.data, selectedCategory) { d, cat ->
        d?.channels?.filter { it.categoryId == cat }.orEmpty()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _playing = MutableStateFlow<Channel?>(null)
    val playing: StateFlow<Channel?> = _playing.asStateFlow()
    private var previous: Channel? = null

    init {
        viewModelScope.launch {
            repo.loadCache()
            _selectedCategory.value = settings.lastCategory.first()
            val cfg = settings.config.first()
            _config.value = cfg
            if (cfg == null) {
                _screen.value = Screen.Settings
            } else {
                // Open from the cache now; refresh quietly behind it (spec A1).
                _screen.value = Screen.Home
                repo.refresh(cfg)
            }
        }
    }

    fun selectCategory(id: String) {
        if (_selectedCategory.value == id) return
        _selectedCategory.value = id
        viewModelScope.launch { settings.setLastCategory(id) }
    }

    fun play(channel: Channel) {
        val current = _playing.value
        if (current != null && current.id != channel.id) previous = current
        _playing.value = channel
        _screen.value = Screen.Player
        viewModelScope.launch { settings.setLastChannel(channel.id) }
    }

    /** Next or previous channel in the playing channel's category (spec P2). */
    fun zap(delta: Int) {
        val current = _playing.value ?: return
        val list = repo.data.value?.channels?.filter { it.categoryId == current.categoryId }.orEmpty()
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
        val next = list[(idx + delta).mod(list.size)]
        play(next)
    }

    /** Swaps to the previous channel. Returns false when there is none. */
    fun previousChannel(): Boolean {
        val p = previous ?: return false
        play(p)
        return true
    }

    fun channelsFor(categoryId: String): List<Channel> =
        repo.data.value?.channels?.filter { it.categoryId == categoryId }.orEmpty()

    fun channelByNumber(n: Int): Channel? = repo.data.value?.channels?.firstOrNull { it.num == n }

    fun streamUrl(channel: Channel): String? = _config.value?.let { api.streamUrl(it, channel.id) }

    fun goHome() {
        _screen.value = if (_config.value == null) Screen.Settings else Screen.Home
    }

    fun openSettings() {
        _screen.value = Screen.Settings
    }

    fun refreshNow() {
        val cfg = _config.value ?: return
        viewModelScope.launch { repo.refresh(cfg, force = true) }
    }

    /** Tests the details; on success saves them, opens Home and loads channels in the background (spec S1). */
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
            if (changed) repo.clear()
            _screen.value = Screen.Home
            viewModelScope.launch { repo.refresh(cfg, force = true) }
        }
        return status
    }
}
