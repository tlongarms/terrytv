package uk.terry.terrytv.ui

import android.app.Application
import uk.terry.terrytv.BuildConfig
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uk.terry.terrytv.data.AccountStatus
import uk.terry.terrytv.data.CategoryRow
import uk.terry.terrytv.data.Channel
import uk.terry.terrytv.data.ChannelCache
import uk.terry.terrytv.data.ChannelRepository
import uk.terry.terrytv.data.GuideCache
import uk.terry.terrytv.data.GuideRepository
import uk.terry.terrytv.data.Programme
import uk.terry.terrytv.data.Reminder
import uk.terry.terrytv.data.ServerConfig
import uk.terry.terrytv.data.Source
import uk.terry.terrytv.data.chooseAway
import uk.terry.terrytv.data.favouritesByName
import uk.terry.terrytv.data.mergeVersions
import uk.terry.terrytv.data.SettingsStore
import uk.terry.terrytv.data.TrackPref
import uk.terry.terrytv.data.XtreamApi
import uk.terry.terrytv.data.key
import uk.terry.terrytv.data.nowNext
import uk.terry.terrytv.data.qualityRank
import uk.terry.terrytv.data.NameCleaner
import uk.terry.terrytv.data.source
import uk.terry.terrytv.data.versionLabel
import uk.terry.terrytv.data.upcoming
import uk.terry.terrytv.data.Episode
import uk.terry.terrytv.data.MovieDetail
import uk.terry.terrytv.data.ResumePoint
import uk.terry.terrytv.data.SeriesDetail
import uk.terry.terrytv.data.SeriesItem
import uk.terry.terrytv.data.VodCache
import uk.terry.terrytv.data.VodItem
import uk.terry.terrytv.data.VodRepository
import uk.terry.terrytv.update.UpdateInfo
import uk.terry.terrytv.update.Updater
import uk.terry.terrytv.update.ReleaseNotes
import uk.terry.terrytv.update.CheckIn
import uk.terry.terrytv.data.episodeKey
import uk.terry.terrytv.data.movieKey

enum class Screen { Loading, Settings, Home, Guide, Player, Films, Series, VodDetail, VodPlayer, Recordings }

/** Which VOD list a screen shows (v0.4). */
enum class VodKind { Films, Series }

const val VOD_SEARCH = "__search"
const val VOD_CONTINUE = "__continue"
const val VOD_NEW = "__new"
const val VOD_FAVS = "__favs"
const val VOD_HISTORY = "__history"

/** The film or series open on the details screen. */
sealed interface VodTarget {
    data class Film(val item: VodItem) : VodTarget
    data class Show(val item: SeriesItem) : VodTarget
}

/** What the VOD player is playing. */
data class VodPlay(
    val url: String,
    val title: String,
    val subtitle: String?,
    val key: String,
    val startAtMs: Long,
    val seriesId: Int? = null,
    val episode: Episode? = null,
    /** Where Back from the player goes; set for catch-up, which returns to live TV (v0.6). */
    val returnTo: Screen? = null,
    /** Extra request headers, such as the Dispatcharr key for recordings (v0.7). */
    val headers: Map<String, String> = emptyMap(),
)

/** Two channels at once (v0.6): side by side, or a second channel in the corner. */
enum class DualLayout { Side, Corner }

/** Which picture has the sound in two-channel mode. For the corner layout, Left is the main picture. */
enum class DualSound { Focus, Left, Right, Both }

const val CAT_FAVOURITES = "__favourites"
const val CAT_RECENT = "__recent"

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val api = XtreamApi()
    private val settings = SettingsStore(app)
    private fun newSource(app: Application, away: Boolean): Source {
        val prefix = if (away) "away-" else ""
        return Source(away, ChannelRepository(app, api, prefix), GuideRepository(app, api, prefix), VodRepository(app, api, prefix))
    }
    private val homeSource = newSource(app, away = false)
    private val awaySource = newSource(app, away = true)

    /** The lists in use: home's, or the provider's own when home can't be reached (v0.8). */
    private val current = MutableStateFlow(homeSource)
    private val repo get() = current.value.channels
    private val guideRepo get() = current.value.guide
    private val vodRepo get() = current.value.vod
    private fun <T> live(initial: T, pick: (Source) -> StateFlow<T>): StateFlow<T> =
        current.flatMapLatest { pick(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, initial)
    private val channelData: StateFlow<ChannelCache?> = live(null) { it.channels.data }
    private val updater = Updater(app)
    private val checkIn = CheckIn(app)
    private var lastUpdateCheck = 0L

    private val _screen = MutableStateFlow(Screen.Loading)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _config = MutableStateFlow<ServerConfig?>(null)
    val config: StateFlow<ServerConfig?> = _config.asStateFlow()

    /** The two servers as set up in Settings; [config] is whichever of them is in use. */
    private val _homeConfig = MutableStateFlow<ServerConfig?>(null)
    val homeConfig: StateFlow<ServerConfig?> = _homeConfig.asStateFlow()
    private val _awayConfig = MutableStateFlow<ServerConfig?>(null)
    val awayConfig: StateFlow<ServerConfig?> = _awayConfig.asStateFlow()
    val isAway: StateFlow<Boolean> = current.map { it.away }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val refreshing: StateFlow<Boolean> = combine(live(false) { it.channels.refreshing }, live(false) { it.guide.refreshing }) { a, b -> a || b }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val lastError: StateFlow<String?> = live(null) { it.channels.lastError }
    val guideError: StateFlow<String?> = live(null) { it.guide.lastError }
    val hasData: StateFlow<Boolean> = channelData.map { it != null && it.channels.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val lastRefreshAt: StateFlow<Long?> = channelData.map { it?.savedAt }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val guide: StateFlow<GuideCache?> = live(null) { it.guide.guide }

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
    val smoothPrefs: StateFlow<Map<String, Int>> = settings.smoothPrefs
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /**
     * Duplicate channels merged (v0.3): channels in the same category with the same cleaned name
     * become one entry. The map is primary id -> all versions, best quality first.
     */
    private val variants: StateFlow<Map<Int, List<Channel>>> = channelData.map { d ->
        mergeVersions(d?.channels.orEmpty()).associateBy { it.first().id }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** One entry per channel after merging, in channel number order. */
    private val merged: StateFlow<List<Channel>> = variants.map { m -> m.values.map { it.first() }.sortedBy { it.num } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Every Dispatcharr category with a channel, in the user's order, hidden ones included (for Settings). */
    val allCategories: StateFlow<List<CategoryRow>> = combine(channelData, merged, categoryOrder) { d, all, order ->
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
                ).filter { it.id != CAT_RECENT || it.count > 0 } + cats.filter { it.id !in hidden && it.count > 0 }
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

    // ---- Films and series state (v0.4) ---------------------------------------------------------

    val vodData: StateFlow<VodCache?> = live(null) { it.vod.data }
    val vodRefreshing: StateFlow<Boolean> = live(false) { it.vod.refreshing }
    val hasFilms: StateFlow<Boolean> = vodData.map { !it?.movies.isNullOrEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val hasSeries: StateFlow<Boolean> = vodData.map { !it?.series.isNullOrEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val resumePoints: StateFlow<List<ResumePoint>> = settings.resumePoints
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _vodCategory = MutableStateFlow<Map<VodKind, String>>(emptyMap())
    val vodCategory: StateFlow<Map<VodKind, String>> = _vodCategory.asStateFlow()
    private val _vodQuery = MutableStateFlow<Map<VodKind, String>>(emptyMap())
    val vodQuery: StateFlow<Map<VodKind, String>> = _vodQuery.asStateFlow()

    /** Item to put focus back on when returning to a grid. */
    val vodLastFocused = mutableMapOf<VodKind, Int>()

    /** Favourite films and series, key to last opened (FB4). */
    val vodFavourites: StateFlow<Map<String, Long>> = settings.vodFavourites
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _whatsNew = MutableStateFlow<List<Pair<String, List<String>>>?>(null)
    val whatsNew: StateFlow<List<Pair<String, List<String>>>?> = _whatsNew.asStateFlow()
    fun dismissWhatsNew() { _whatsNew.value = null }

    private val _vodTarget = MutableStateFlow<VodTarget?>(null)
    val vodTarget: StateFlow<VodTarget?> = _vodTarget.asStateFlow()
    private val _movieDetail = MutableStateFlow<MovieDetail?>(null)
    val movieDetail: StateFlow<MovieDetail?> = _movieDetail.asStateFlow()
    private val _seriesDetail = MutableStateFlow<SeriesDetail?>(null)
    val seriesDetail: StateFlow<SeriesDetail?> = _seriesDetail.asStateFlow()
    private val _detailError = MutableStateFlow<String?>(null)
    val detailError: StateFlow<String?> = _detailError.asStateFlow()

    /** Watched films and episodes (v0.5.3). */
    val vodWatched: StateFlow<Set<String>> = settings.vodWatched
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val vodTracks: StateFlow<Pair<String?, String?>> = settings.vodTracks
        .stateIn(viewModelScope, SharingStarted.Eagerly, null to null)

    /** Next episode waiting to start, with a countdown in the player (v0.5.3). */
    data class NextUp(val show: SeriesItem, val episode: Episode)
    private val _nextUp = MutableStateFlow<NextUp?>(null)
    val nextUp: StateFlow<NextUp?> = _nextUp.asStateFlow()

    /** Details opened from Home's Continue watching go back to Home. */
    private var detailFromHome = false

    private val _vodPlay = MutableStateFlow<VodPlay?>(null)
    val vodPlay: StateFlow<VodPlay?> = _vodPlay.asStateFlow()

    init {
        viewModelScope.launch {
            _homeConfig.value = settings.config.first()
            if (awaySupported) _awayConfig.value = settings.awayConfig.first()
            // v0.8: home or away is settled first, so the right list opens. At home the answer takes a moment.
            val slow = viewModelScope.launch { delay(1_500); showToast("Looking for your home server…") }
            val wasAway = _awayConfig.value != null && settings.lastPlaceAway.first()
            usePlace(chooseAway(_homeConfig.value, _awayConfig.value, tries = if (wasAway) 1 else 2, answers = api::answers) ?: false)
            slow.cancel()
            val vodLoaded = viewModelScope.async { vodRepo.loadCache() }
            // v0.5.4: the guide's saved copy loads alongside, so Home shows as soon as the channel list is read.
            val guideLoaded = viewModelScope.async { guideRepo.loadCache() }
            repo.loadCache()
            _selectedCategory.value = settings.lastCategory.first()
            val lastId = settings.lastChannel.first()
            lastFocusedId = lastId
            val cfg = _config.value
            // A family copy's built-in login is saved on first start, so later updates (which carry no login) keep it.
            _homeConfig.value?.let { settings.saveConfig(it) }
            // A name for check-ins from a family build's preset (device=...), kept like the login.
            if (BuildConfig.PRESET_DEVICE.isNotBlank() && settings.deviceName.first().isBlank()) settings.setDeviceName(BuildConfig.PRESET_DEVICE)
            // What's new after an update (v0.5.1); a brand new install has nothing to compare, so stays quiet.
            val current = runCatching { updater.installedVersionCode() }.getOrDefault(0)
            val seen = settings.seenVersion.first()
            if (current > seen) {
                if (cfg != null) {
                    val notes = ReleaseNotes.since(seen, current)
                    if (notes.isNotEmpty()) _whatsNew.value = notes
                    val from = ReleaseNotes.byVersion[seen]?.first ?: if (seen == 0) "an earlier version" else "version code $seen"
                    report("Updated from $from")
                }
                settings.setSeenVersion(current)
            }
            if (cfg == null) {
                _screen.value = Screen.Settings
            } else {
                val last = lastId?.let { id -> repo.data.value?.channels?.firstOrNull { it.id == id } }
                if (settings.startOnLast.first() && last != null) {
                    variants.first { it.isNotEmpty() } // the list just read, once it has been merged
                    play(last) // spec S4
                } else {
                    _screen.value = Screen.Home
                }
                // Open from the cache now; refresh quietly behind it (spec A1).
                val oldCache = repo.data.value?.channels?.let { list -> list.isNotEmpty() && list.none { it.quality != null } } == true
                guideLoaded.await() // so the guide refresh sees the saved copy and only refreshes when stale
                vodLoaded.await() // likewise films and series: a refresh must not race the saved copy (v0.7.1)
                refreshInBackground(cfg, force = oldCache)
            }
        }
        // v0.5.4: quiet full refresh at 5am each day, so lists are fresh when someone sits down.
        viewModelScope.launch {
            while (true) {
                val zone = java.time.ZoneId.systemDefault()
                val nowZ = java.time.ZonedDateTime.now(zone)
                var next = nowZ.toLocalDate().atTime(5, 0).atZone(zone)
                if (!next.isAfter(nowZ)) next = next.plusDays(1)
                delay(java.time.Duration.between(nowZ, next).toMillis())
                _config.value?.let { refreshInBackground(it, force = true) }
            }
        }
        // v0.8: notice leaving home or getting back.
        if (awaySupported) viewModelScope.launch {
            while (true) {
                delay(60_000)
                checkPlace()
            }
        }
        // v0.5.4: display choices from Settings.
        viewModelScope.launch { settings.clock24.collect { TT.Clock24 = it } }
        viewModelScope.launch {
            settings.accent.collect { name -> TT.AccentChoices.firstOrNull { it.first == name }?.let { TT.Accent = it.second } }
        }
        // Update check shortly after start, then twice a day while running (v0.5).
        viewModelScope.launch {
            delay(20_000)
            while (true) {
                if (System.currentTimeMillis() - lastUpdateCheck > 60L * 60 * 1000) checkForUpdates(manual = false)
                delay(12L * 60 * 60 * 1000)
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
        // Family copies talk to the provider directly: if it cannot be reached, see whether it has moved (v0.5).
        if (repo.lastError.value != null && updater.isFamily) {
            if (checkForUpdates(manual = false)) return
        }
        if (cfg != _config.value) return // moved between home and away meanwhile; that has its own refresh
        if (current.value.away) startAwayFavourites()
        guideRepo.refresh(cfg, repo.data.value?.channels.orEmpty(), force)
        if (cfg != _config.value) return
        refreshVod(cfg, force) // last, and quietly: live TV always comes first
    }

    // ---- Home and away (v0.8) -----------------------------------------------------------------

    /** Family copies always talk to the provider, so they have no "away". */
    val awaySupported: Boolean get() = !updater.isFamily

    private val placeCheck = kotlinx.coroutines.sync.Mutex()

    private suspend fun usePlace(away: Boolean) {
        settings.setPlace(away)
        current.value = if (away) awaySource else homeSource
        _config.value = if (away) _awayConfig.value else _homeConfig.value
        if (_awayConfig.value != null) settings.setLastPlaceAway(away)
    }

    /** Looks for the home server and moves over if needed. Never while something is playing. */
    private suspend fun checkPlace() {
        fun busy() = _screen.value in setOf(Screen.Loading, Screen.Player, Screen.VodPlayer)
        if (_awayConfig.value == null || busy() || !placeCheck.tryLock()) return
        try {
            val away = chooseAway(_homeConfig.value, _awayConfig.value, answers = api::answers) ?: return
            if (away != current.value.away && !busy()) moveTo(away)
        } finally {
            placeCheck.unlock()
        }
    }

    private suspend fun moveTo(away: Boolean) {
        vodRetry?.cancel()
        usePlace(away)
        // Ids mean something else on the other server: drop everything that holds one.
        previous = null
        playingCategory = null
        _playing.value = null
        _playingVariant.value = null
        _dueReminder.value = null
        _vodTarget.value = null
        _movieDetail.value = null
        _seriesDetail.value = null
        _vodCategory.value = emptyMap()
        _vodQuery.value = emptyMap()
        vodLastFocused.clear()
        serverZone = null
        serverZoneChecked = false
        _recordings.value = emptyList()
        lastFocusedId = settings.lastChannel.first()
        _selectedCategory.value = settings.lastCategory.first()
        if (_screen.value != Screen.Settings) goHome()
        showToast(if (away) "Home can't be reached: using your TV provider directly" else "Back on your home server")
        val here = current.value
        if (here.channels.data.value == null) here.channels.loadCache()
        if (here.guide.guide.value == null) here.guide.loadCache()
        if (here.vod.data.value == null) here.vod.loadCache()
        val cfg = _config.value ?: return
        if (current.value === here) viewModelScope.launch { refreshInBackground(cfg, force = false) }
    }

    /** The first time away, favourites start as the home ones the provider also has. */
    private suspend fun startAwayFavourites() {
        val channels = repo.data.value?.channels ?: return
        if (settings.awayFavouritesSet.first()) return
        val found = favouritesByName(settings.homeFavourites.first(), channels)
        if (found.isNotEmpty() && current.value.away) settings.setFavourites(found)
    }

    /** Tests and keeps the provider's login for use away from home. */
    suspend fun testAndSaveAway(cfg: ServerConfig): AccountStatus {
        val status = try {
            api.checkAccount(cfg)
        } catch (e: Exception) {
            AccountStatus(false, e.message ?: "Could not reach the server")
        }
        if (!status.ok) return status
        val old = _awayConfig.value
        if (old != null && (old.base != cfg.base || old.user != cfg.user)) forgetAway()
        settings.saveAwayConfig(cfg)
        _awayConfig.value = cfg
        if (current.value.away) {
            _config.value = cfg
            viewModelScope.launch { refreshInBackground(cfg, force = true) }
        } else {
            viewModelScope.launch { checkPlace() }
        }
        return AccountStatus(true, "Saved. TerryTV will use this when it can't reach home")
    }

    fun removeAway() {
        viewModelScope.launch {
            settings.saveAwayConfig(null)
            _awayConfig.value = null
            if (current.value.away) moveTo(false)
            forgetAway()
        }
    }

    private suspend fun forgetAway() {
        settings.clearAwayState()
        awaySource.channels.clear()
        awaySource.guide.clear()
        awaySource.vod.clear()
    }

    private var vodRetry: kotlinx.coroutines.Job? = null

    /** Films and series. A list that failed keeps its saved copy, is logged, and is tried again shortly (v0.7.1). */
    private suspend fun refreshVod(cfg: ServerConfig, force: Boolean) {
        val problems = vodRepo.refresh(cfg, force)
        if (problems.isEmpty()) return
        reportVodProblems(problems)
        if (vodRetry?.isActive == true) return
        vodRetry = viewModelScope.launch {
            for (minutes in VOD_RETRY_MINUTES) {
                delay(minutes * 60_000L)
                val now = _config.value ?: return@launch
                if (vodRepo.refresh(now, force = true).isEmpty()) return@launch
            }
        }
    }

    /** One Issue Log row per list per day. Servers that never had films (some Dispatcharr setups) stay quiet. */
    private fun reportVodProblems(problems: List<uk.terry.terrytv.data.VodProblem>) {
        val today = java.time.LocalDate.now()
        problems.filter { updater.isFamily || it.kept > 0 }.forEach { p ->
            if (reportedFailures.add("list:${p.list}:$today"))
                logIssue("${p.list} list didn't load", "${p.reason} | kept ${p.kept} saved", uk.terry.terrytv.data.Net.trail())
        }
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

    /** Channels whose name contains every word typed, or whose number starts with it (v0.7). */
    fun searchChannels(query: String): List<Channel> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val words = q.split(Regex("\\s+"))
        val hiddenCats = hiddenCategories.value
        return merged.value.filter { ch ->
            ch.categoryId !in hiddenCats &&
                (words.all { w -> ch.name.lowercase().contains(w) } || ch.num.toString().startsWith(q))
        }.sortedWith(compareBy<Channel> { !it.name.lowercase().startsWith(q) }.thenBy { it.num }).take(60)
    }

    fun playingCategoryId(): String? = playingCategory ?: _playing.value?.categoryId

    // ---- Duplicates and quality -------------------------------------------------------------

    /** All versions of a merged channel, best first. */
    fun variantsOf(channel: Channel): List<Channel> = variants.value[channel.id] ?: listOf(channel)

    /** The merged entry that a channel (possibly a lower-quality version) belongs to. */
    private fun primaryOf(channel: Channel): Channel =
        variants.value.values.firstOrNull { list -> list.any { it.id == channel.id } }?.first() ?: channel

    /** Lower versions available, for the "+ SD" label. */
    fun otherQualities(channel: Channel): String? =
        variantsOf(channel).drop(1).mapNotNull { v -> listOfNotNull(v.quality, v.source?.let { if (it == "Virgin Media") "VM" else it }).joinToString(" ").ifEmpty { null } }
            .distinct().takeIf { it.isNotEmpty() }?.joinToString(" ") { "+ $it" }

    private fun preferredVariant(primary: Channel): Channel {
        val list = variantsOf(primary)
        val pref = qualityPrefs.value[primary.key] ?: return list.first()
        return list.firstOrNull { it.versionLabel == pref } ?: list.firstOrNull { (it.quality ?: it.rawName) == pref } ?: list.first()
    }

    /** User picked a version in the player menu; remembered for this channel. */
    fun chooseVariant(variant: Channel) {
        val primary = _playing.value ?: return
        _playingVariant.value = variant
        val best = variantsOf(primary).first()
        viewModelScope.launch {
            settings.setQualityPref(primary.key, if (variant.id == best.id) null else variant.versionLabel)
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

    /** Smooth playback cushion for a channel in seconds; 0 is off, the normal player (v0.4.1). */
    fun smoothFor(channel: Channel?): Int = channel?.let { smoothPrefs.value[primaryOf(it).key] } ?: 0

    fun setSmooth(channel: Channel, seconds: Int) {
        val primary = primaryOf(channel)
        viewModelScope.launch { settings.setSmoothPref(primary.key, seconds) }
        showToast(if (seconds > 0) "Smooth playback on for ${primary.name}: $seconds s cushion" else "Smooth playback off for ${primary.name}")
    }

    val boostPrefs: StateFlow<Map<String, Int>> = settings.boostPrefs
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Volume boost for a channel in dB; 0 is off (v0.5.3). */
    fun boostFor(channel: Channel?): Int = channel?.let { boostPrefs.value[primaryOf(it).key] } ?: 0

    fun setBoost(channel: Channel, db: Int) {
        val primary = primaryOf(channel)
        viewModelScope.launch { settings.setBoostPref(primary.key, db) }
        showToast(if (db > 0) "Volume boost +$db dB for ${primary.name}" else "Volume boost off for ${primary.name}")
    }

    /** The channel Back would flip to, for the hint in the banner (v0.5.3). */
    fun previousChannelHint(): Channel? = previous

    /** Where the guide was, so reopening it goes back there (v0.5.3). */
    var guideChannelId: Int? = null
    var guideCursor: Long = 0L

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
        _second.value = null
        _nextUp.value = null
        detailFromHome = false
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

    /** The Recordings tab (v0.7). */
    fun openRecordings() {
        _screen.value = Screen.Recordings
        refreshRecordings()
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
            val changed = _homeConfig.value?.let { it.base != cfg.base || it.user != cfg.user } ?: true
            settings.saveConfig(cfg)
            _homeConfig.value = cfg
            if (changed) {
                homeSource.channels.clear()
                homeSource.guide.clear()
                homeSource.vod.clear()
            }
            if (current.value.away) moveTo(false) else _config.value = cfg
            _screen.value = Screen.Home
            viewModelScope.launch { refreshInBackground(cfg, force = true) }
        }
        return status
    }

    // ---- Films and series (v0.4) --------------------------------------------------------------

    fun openVod(kind: VodKind) {
        _screen.value = if (kind == VodKind.Films) Screen.Films else Screen.Series
    }

    fun selectVodCategory(kind: VodKind, id: String) {
        if (_vodCategory.value[kind] == id) return
        _vodCategory.value = _vodCategory.value + (kind to id)
    }

    fun setVodQuery(kind: VodKind, q: String) {
        _vodQuery.value = _vodQuery.value + (kind to q)
    }

    /** Rail entries for a VOD screen: Search, Continue watching (when there is any), New, then categories. */
    fun vodRail(kind: VodKind, data: VodCache?, resume: List<ResumePoint>): List<CategoryRow> {
        if (data == null) return emptyList()
        val (cats, counts) = if (kind == VodKind.Films) {
            data.movieCategories to data.movies.groupingBy { it.categoryId }.eachCount()
        } else {
            data.seriesCategories to data.series.groupingBy { it.categoryId }.eachCount()
        }
        val cont = continueCount(kind, data, resume)
        return buildList {
            add(CategoryRow(VOD_SEARCH, "Search", 0))
            val favPrefix = if (kind == VodKind.Films) "m:" else "s:"
            val favCount = vodFavourites.value.keys.count { it.startsWith(favPrefix) }
            add(CategoryRow(VOD_FAVS, "Favourites", favCount)) // FB5: always there, so people know it exists
            val histCount = if (kind == VodKind.Films) historyFilms(data).size else historySeries(data).size
            if (histCount > 0) add(CategoryRow(VOD_HISTORY, "History", histCount))
            if (cont > 0) add(CategoryRow(VOD_CONTINUE, "Continue watching", cont))
            add(CategoryRow(VOD_NEW, "Recently added", minOf(NEW_COUNT, counts.values.sum())))
            // v0.5.4: hidden Films/Series categories stay out; the rest follow the order set in Settings.
            val hidden = vodHidden.value
            val pos = vodOrder.value.withIndex().associate { it.value to it.index }
            cats.withIndex()
                .filter { (_, c) -> "${kind.name}:${c.id}" !in hidden }
                .sortedBy { (i, c) -> pos["${kind.name}:${c.id}"] ?: (10_000 + i) }
                .forEach { (_, c) -> counts[c.id]?.let { add(CategoryRow(c.id, prettyCategory(c.name), it)) } }
        }
    }

    private fun continueCount(kind: VodKind, data: VodCache, resume: List<ResumePoint>): Int =
        if (kind == VodKind.Films) continueFilms(data, resume).size else continueSeries(data, resume).size

    private fun continueFilms(data: VodCache, resume: List<ResumePoint>): List<VodItem> {
        val byId = data.movies.associateBy { it.id }
        return resume.filter { it.key.startsWith("m:") }.mapNotNull { r -> r.key.removePrefix("m:").toIntOrNull()?.let { byId[it] } }
    }

    private fun continueSeries(data: VodCache, resume: List<ResumePoint>): List<SeriesItem> {
        val byId = data.series.associateBy { it.id }
        return resume.mapNotNull { it.seriesId }.distinct().mapNotNull { byId[it] }
    }

    fun filmsFor(cat: String?, data: VodCache?, resume: List<ResumePoint>, query: String): List<VodItem> {
        if (data == null) return emptyList()
        return when (cat) {
            VOD_SEARCH -> searchIn(data.movies, query) { it.name }
            VOD_CONTINUE -> continueFilms(data, resume)
            VOD_FAVS -> data.movies.filter { "m:${it.id}" in vodFavourites.value }.sortedBy { it.name.lowercase() }
            VOD_HISTORY -> historyFilms(data)
            VOD_NEW, null -> data.movies.sortedByDescending { it.added }.take(NEW_COUNT)
            else -> data.movies.filter { it.categoryId == cat }
        }
    }

    fun seriesFor(cat: String?, data: VodCache?, resume: List<ResumePoint>, query: String): List<SeriesItem> {
        if (data == null) return emptyList()
        return when (cat) {
            VOD_SEARCH -> searchIn(data.series, query) { it.name }
            VOD_CONTINUE -> continueSeries(data, resume)
            // Favourite series with new episodes first, then by name.
            VOD_HISTORY -> historySeries(data)
            VOD_FAVS -> data.series.filter { "s:${it.id}" in vodFavourites.value }
                .sortedWith(compareByDescending<SeriesItem> { isNewForFavourite(it) }.thenBy { it.name.lowercase() })
            VOD_NEW, null -> data.series.sortedByDescending { it.added }.take(NEW_COUNT)
            else -> data.series.filter { it.categoryId == cat }
        }
    }

    private fun <T> searchIn(list: List<T>, query: String, name: (T) -> String): List<T> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        val words = q.split(Regex("\\s+"))
        return list.filter { item -> val n = name(item).lowercase(); words.all { it in n } }
            .sortedBy { name(it).lowercase().indexOf(words.first()) }
            .take(SEARCH_LIMIT)
    }

    fun resumeFor(key: String): ResumePoint? = resumePoints.value.firstOrNull { it.key == key }

    /** The episode to offer first for a series: the part-watched one, else the one after the last finished, else the first. */
    fun continueEpisode(series: SeriesItem, detail: SeriesDetail): Episode? {
        val all = detail.seasons.values.flatten()
        val part = resumePoints.value.firstOrNull { it.seriesId == series.id }
        val done = vodHistory.value.firstOrNull { it.third == series.id }
        return uk.terry.terrytv.data.episodeToOffer(all, part?.key, part?.updated ?: 0L, done?.first, (done?.second ?: 0L) * 1000)
    }

    fun isVodFavourite(key: String): Boolean = key in vodFavourites.value

    /** A favourite series whose list entry changed after it was last opened (servers update it when episodes are added). */
    fun isNewForFavourite(item: SeriesItem): Boolean {
        val seen = vodFavourites.value["s:${item.id}"] ?: return false
        return seen > 0 && item.added > seen
    }

    fun toggleVodFavourite(key: String, name: String) {
        val now = System.currentTimeMillis() / 1000
        val map = vodFavourites.value
        val next = if (key in map) map - key else map + (key to now)
        viewModelScope.launch { settings.setVodFavourites(next) }
        showToast(if (key in map) "Removed $name from favourites" else "Added $name to favourites")
    }

    private fun markFavouriteSeen(key: String) {
        val map = vodFavourites.value
        if (key !in map) return
        viewModelScope.launch { settings.setVodFavourites(map + (key to System.currentTimeMillis() / 1000)) }
    }

    fun openFilm(item: VodItem, fromHome: Boolean = false) {
        detailFromHome = fromHome
        _vodTarget.value = VodTarget.Film(item)
        _movieDetail.value = null
        _detailError.value = null
        _screen.value = Screen.VodDetail
        val cfg = _config.value ?: return
        viewModelScope.launch {
            // No details is an answer too, or the page would say "Loading details…" for ever (v0.7.1).
            val detail = runCatching { api.movieDetail(cfg, item.id) }
                .getOrDefault(MovieDetail(null, null, null, null, null, null))
            // A slow answer must not land on a film opened since.
            if ((_vodTarget.value as? VodTarget.Film)?.item?.id == item.id) _movieDetail.value = detail
        }
    }

    fun openSeries(item: SeriesItem, fromHome: Boolean = false) {
        detailFromHome = fromHome
        val sameShow = (_vodTarget.value as? VodTarget.Show)?.item?.id == item.id
        _vodTarget.value = VodTarget.Show(item)
        markFavouriteSeen("s:${item.id}")
        if (!sameShow) _seriesDetail.value = null
        _detailError.value = null
        _screen.value = Screen.VodDetail
        val cfg = _config.value ?: return
        viewModelScope.launch {
            fun stillOpen() = (_vodTarget.value as? VodTarget.Show)?.item?.id == item.id
            try {
                val detail = api.seriesDetail(cfg, item.id)
                if (stillOpen()) _seriesDetail.value = detail
            } catch (e: Exception) {
                if (stillOpen() && _seriesDetail.value == null) _detailError.value = e.message ?: "Could not load episodes"
            }
        }
    }

    /** Back from the details screen to the grid it came from. */
    fun closeVodDetail() {
        if (detailFromHome) {
            detailFromHome = false
            _screen.value = Screen.Home
            return
        }
        _screen.value = if (_vodTarget.value is VodTarget.Show) Screen.Series else Screen.Films
    }

    fun playFilm(item: VodItem, fromStart: Boolean) {
        val cfg = _config.value ?: return
        val key = movieKey(item.id)
        val start = if (fromStart) 0L else resumeFor(key)?.positionMs ?: 0L
        _vodPlay.value = VodPlay(api.movieUrl(cfg, item), item.name, item.year, key, start)
        _screen.value = Screen.VodPlayer
    }

    fun playEpisode(series: SeriesItem, ep: Episode, fromStart: Boolean) {
        val cfg = _config.value ?: return
        val key = episodeKey(ep.id)
        val start = if (fromStart) 0L else resumeFor(key)?.positionMs ?: 0L
        _vodPlay.value = VodPlay(
            url = api.episodeUrl(cfg, ep),
            title = series.name,
            subtitle = "S${ep.season} E${ep.num}  ${ep.title}",
            key = key,
            startAtMs = start,
            seriesId = series.id,
            episode = ep,
        )
        _screen.value = Screen.VodPlayer
    }

    /** Called every few seconds and on exit. Near the end counts as watched and clears the point. */
    fun saveVodPosition(play: VodPlay, positionMs: Long, durationMs: Long) {
        if (play.key.startsWith("c:") || play.key.startsWith("r:")) return // catch-up and recordings are not tracked as films
        if (positionMs < 15_000 && play.startAtMs == 0L) return
        val finished = durationMs > 0 && (durationMs - positionMs < 120_000 || positionMs > durationMs * 0.95)
        viewModelScope.launch {
            settings.setResume(play.key, if (finished) null else positionMs, durationMs, play.seriesId)
            if (finished) {
                settings.setVodWatched(listOf(play.key), true)
                settings.addVodHistory(play.key, play.seriesId)
            }
        }
    }

    /** Playback reached the end: next episode for a series, otherwise back to the details. */
    fun onVodEnded() {
        val play = _vodPlay.value ?: return
        if (play.key.startsWith("c:") || play.key.startsWith("r:")) { closeVodPlayer(); return }
        viewModelScope.launch {
            settings.setResume(play.key, null, 0, play.seriesId)
            settings.setVodWatched(listOf(play.key), true)
            settings.addVodHistory(play.key, play.seriesId)
        }
        val ep = play.episode
        val show = (_vodTarget.value as? VodTarget.Show)?.item
        val all = _seriesDetail.value?.seasons?.values?.flatten().orEmpty()
        val next = ep?.let { e -> all.getOrNull(all.indexOfFirst { it.id == e.id } + 1) }
        if (next != null && show != null) {
            _nextUp.value = NextUp(show, next) // the player counts down, then plays it
        } else {
            // Last episode finished: the whole series counts as watched (Unwatched only filter).
            if (show != null) viewModelScope.launch { settings.setVodWatched(listOf("s:${show.id}"), true) }
            closeVodPlayer()
        }
    }

    fun playNextUpNow() {
        val n = _nextUp.value ?: return
        _nextUp.value = null
        playEpisode(n.show, n.episode, fromStart = true)
    }

    fun cancelNextUp() {
        _nextUp.value = null
        closeVodPlayer()
    }

    fun closeVodPlayer() {
        _nextUp.value = null
        val back = _vodPlay.value?.returnTo
        _vodPlay.value = null
        if (back != null) { _screen.value = back; return }
        _screen.value = if (_vodTarget.value != null) Screen.VodDetail else Screen.Films
    }

    fun posterUrl(url: String?): String? = imageUrl(url)

    private companion object {
        const val NEW_COUNT = 120
        const val SEARCH_LIMIT = 150
        /** Waits between tries after films or series failed to load. */
        val VOD_RETRY_MINUTES = listOf(2, 10, 30, 60, 120)
    }

    // ---- Updates and server address (v0.5) -------------------------------------------------------

    private val _updateOffer = MutableStateFlow<UpdateInfo?>(null)
    val updateOffer: StateFlow<UpdateInfo?> = _updateOffer.asStateFlow()
    private val _updateStatus = MutableStateFlow<String?>(null)
    val updateStatus: StateFlow<String?> = _updateStatus.asStateFlow()
    private var installing = false

    val versionName: String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull() ?: ""

    /**
     * Reads terrytv.json from Drive. Offers an update when there is a newer version, and for family
     * copies follows the provider's address if it changed. Returns true if the server was switched.
     */
    suspend fun checkForUpdates(manual: Boolean): Boolean {
        lastUpdateCheck = System.currentTimeMillis()
        if (manual) _updateStatus.value = "Checking for updates…"
        val info = try {
            updater.fetch()
        } catch (e: Exception) {
            if (manual) _updateStatus.value = e.message ?: "Could not check for updates"
            return false
        }
        var moved = false
        val cfg = _config.value
        if (updater.isFamily && cfg != null && info.server != null && info.server != cfg.base) {
            val next = cfg.copy(server = info.server)
            settings.saveConfig(next)
            _homeConfig.value = next
            _config.value = next
            showToast("The provider moved - server updated")
            moved = true
            viewModelScope.launch { refreshInBackground(next, force = true) }
        }
        val installed = runCatching { updater.installedVersionCode() }.getOrDefault(0)
        if (info.versionCode > installed && info.apkId.isNotBlank()) {
            _updateOffer.value = info
            if (manual) _updateStatus.value = "Version ${info.versionName} is available"
        } else if (manual) {
            _updateStatus.value = "TerryTV is up to date ($versionName)"
        }
        return moved
    }

    fun checkForUpdatesNow() {
        viewModelScope.launch { checkForUpdates(manual = true) }
    }

    fun dismissUpdate() {
        _updateOffer.value = null
    }

    fun installUpdate() {
        val info = _updateOffer.value ?: return
        if (installing) return
        if (!updater.canInstall()) {
            showToast("Allow TerryTV to install apps: Settings > My Fire TV > Developer options > Install unknown apps > TerryTV")
            updater.openInstallPermission()
            return
        }
        installing = true
        _updateOffer.value = null
        viewModelScope.launch {
            try {
                _updateStatus.value = "Downloading ${info.versionName}…"
                val apk = updater.download(info) { f -> _updateStatus.value = "Downloading ${info.versionName}… ${(f * 100).toInt()}%" }
                _updateStatus.value = "Installing ${info.versionName}…"
                updater.install(apk)
                // If the Install screen is cancelled, clear the note after a while; on success the app restarts.
                delay(30_000)
                if (_updateStatus.value?.startsWith("Installing") == true) _updateStatus.value = null
            } catch (e: Exception) {
                _updateStatus.value = e.message ?: "Update failed"
                showToast(e.message ?: "Update failed")
                report("Update to ${info.versionName} failed: ${e.message ?: "unknown"}")
            } finally {
                installing = false
            }
        }
    }

    // ---- Check-ins and coming back to the screen (FB6, FB7, v0.5.2) ------------------------------

    val deviceName: StateFlow<String> = settings.deviceName
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    fun setDeviceName(name: String) {
        viewModelScope.launch { settings.setDeviceName(name) }
        showToast("Saved")
    }

    /** Sends one check-in to the private form. Fire and forget. */
    private val reportedFailures = mutableSetOf<String>()
    private val issueLog = uk.terry.terrytv.update.IssueLog()

    /**
     * A film or episode wouldn't play: send what happened to the Issue Log sheet (v0.6.3), once per
     * title per session. Server names and the failure only; the login is removed.
     */
    fun reportPlayFailure(title: String, e: androidx.media3.common.PlaybackException) {
        if (!reportedFailures.add(title)) return
        val causes = generateSequence(e.cause) { it.cause }.take(4)
            .joinToString(" / ") { "${it.javaClass.simpleName}: ${it.message ?: ""}".take(150) }
        logIssue(title, "${e.errorCodeName}${if (causes.isNotBlank()) " | $causes" else ""}", uk.terry.terrytv.data.Net.trail())
    }

    /** Adds a row to the Issue Log sheet, with the login removed. */
    private fun logIssue(title: String, error: String, servers: String) {
        fun clean(t: String): String {
            var out = t
            listOfNotNull(_homeConfig.value, _awayConfig.value).forEach { cfg -> listOf(cfg.user, cfg.pass).filter { it.length > 2 }.forEach { out = out.replace(it, "***") } }
            return out
        }
        viewModelScope.launch {
            val name = settings.deviceName.first().ifBlank { checkIn.defaultName() }
            issueLog.send(name, "${getApplication<Application>().packageName.substringAfterLast('.')} $versionName", clean(title), clean(error).take(900), clean(servers).take(900))
        }
    }

    fun report(event: String) {
        viewModelScope.launch {
            val name = settings.deviceName.first().ifBlank { checkIn.defaultName() }
            checkIn.send(name, "${getApplication<Application>().packageName.substringAfterLast('.')} $versionName", event)
        }
    }

    /** TerryTV came back to the screen: check for updates (at most hourly) and a daily "started" check-in. */
    fun onAppResumed() {
        viewModelScope.launch { checkPlace() }
        viewModelScope.launch {
            if (System.currentTimeMillis() - lastUpdateCheck > 60L * 60 * 1000) checkForUpdates(manual = false)
            val today = java.time.LocalDate.now().toString()
            if (settings.checkinDay.first() != today) {
                settings.setCheckinDay(today)
                report("Started")
            }
        }
    }

    // ---- Quality of life (v0.5.3) -----------------------------------------------------------------

    fun isWatched(key: String) = key in vodWatched.value

    fun setWatched(keys: Collection<String>, watched: Boolean, label: String) {
        viewModelScope.launch {
            settings.setVodWatched(keys, watched)
            if (watched) keys.forEach { k -> settings.setResume(k, null, 0, null) }
        }
        showToast(if (watched) "Marked $label as watched" else "Marked $label as not watched")
    }

    fun saveVodTracks(audio: String?, text: String?) {
        viewModelScope.launch { settings.setVodTracks(audio, text) }
    }

    /** One entry in Home's Continue watching. */
    data class ContinueItem(val key: String, val title: String, val subtitle: String, val image: String?, val fraction: Float, val film: VodItem?, val show: SeriesItem?)

    fun continueItems(data: VodCache?, resume: List<ResumePoint>): List<ContinueItem> {
        if (data == null) return emptyList()
        val films = data.movies.associateBy { it.id }
        val shows = data.series.associateBy { it.id }
        val seenShows = mutableSetOf<Int>()
        return resume.mapNotNull { r ->
            when {
                r.key.startsWith("m:") -> films[r.key.removePrefix("m:").toIntOrNull() ?: -1]?.let { f ->
                    val left = ((r.durationMs - r.positionMs) / 60_000).coerceAtLeast(1)
                    ContinueItem(r.key, f.name, "Film  ·  $left min left", imageUrl(f.poster), r.fraction, f, null)
                }
                r.seriesId != null && seenShows.add(r.seriesId) -> shows[r.seriesId]?.let { s ->
                    ContinueItem("s:${s.id}", s.name, "Series  ·  carry on where you left off", imageUrl(s.cover), r.fraction, null, s)
                }
                else -> null
            }
        }.take(20)
    }

    fun openContinue(item: ContinueItem) {
        item.film?.let { openFilm(it, fromHome = true) } ?: item.show?.let { openSeries(it, fromHome = true) }
    }

    /** Read the release notes again from Settings. */
    fun showWhatsNewNow() {
        val current = runCatching { updater.installedVersionCode() }.getOrDefault(0)
        val notes = ReleaseNotes.since(current - 2, current)
        if (notes.isNotEmpty()) _whatsNew.value = notes
    }

    // ---- More quality of life (v0.5.3) -------------------------------------------------------------

    val vodSearches: StateFlow<Map<String, List<String>>> = settings.vodSearches
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Remembers a search once something from its results is opened. */
    fun rememberVodSearch(kind: VodKind) {
        val q = _vodQuery.value[kind].orEmpty()
        viewModelScope.launch { settings.addVodSearch(kind.name, q) }
    }

    /** Removes a film or a whole series from Continue watching (after the user confirms). */
    fun removeFromContinue(item: ContinueItem) {
        val keys = if (item.show != null) resumePoints.value.filter { it.seriesId == item.show.id }.map { it.key } else listOf(item.key)
        viewModelScope.launch { keys.forEach { settings.setResume(it, null, 0, null) } }
        showToast("Removed ${item.title} from Continue watching")
    }

    // ---- Films and Series sorting and filters (v0.5.3) ---------------------------------------------

    enum class VodSort(val label: String) { Added("Recently added"), Name("A to Z"), Year("Year"), Rating("Rating") }

    private val _vodSort = MutableStateFlow<Map<VodKind, VodSort>>(emptyMap())
    val vodSort: StateFlow<Map<VodKind, VodSort>> = _vodSort.asStateFlow()
    private val _unwatchedOnly = MutableStateFlow<Map<VodKind, Boolean>>(emptyMap())
    val unwatchedOnly: StateFlow<Map<VodKind, Boolean>> = _unwatchedOnly.asStateFlow()

    fun cycleVodSort(kind: VodKind) {
        val cur = _vodSort.value[kind] ?: VodSort.Added
        _vodSort.value = _vodSort.value + (kind to VodSort.entries[(cur.ordinal + 1) % VodSort.entries.size])
    }

    fun cycleVodSortTo(kind: VodKind, sort: VodSort) {
        _vodSort.value = _vodSort.value + (kind to sort)
    }

    fun toggleUnwatchedOnly(kind: VodKind) {
        _unwatchedOnly.value = _unwatchedOnly.value + (kind to !(_unwatchedOnly.value[kind] ?: false))
    }

    /** Sort and filter a list for the grid; Continue, Recently added and Search keep their own order. */
    fun <T> arrange(kind: VodKind, cat: String?, list: List<T>, key: (T) -> String, name: (T) -> String, year: (T) -> String?, rating: (T) -> String?, added: (T) -> Long): List<T> {
        val watched = vodWatched.value
        val filtered = if (_unwatchedOnly.value[kind] == true) list.filter { key(it) !in watched } else list
        if (cat == VOD_CONTINUE || cat == VOD_NEW || cat == VOD_SEARCH || cat == VOD_HISTORY || cat == null) return filtered
        return when (_vodSort.value[kind] ?: VodSort.Added) {
            VodSort.Added -> filtered.sortedByDescending(added)
            VodSort.Name -> filtered.sortedBy { name(it).lowercase().removePrefix("the ") }
            VodSort.Year -> filtered.sortedByDescending { year(it)?.take(4)?.toIntOrNull() ?: 0 }
            VodSort.Rating -> filtered.sortedByDescending { rating(it)?.toDoubleOrNull() ?: 0.0 }
        }
    }

    /** After marking episodes, keep the series' own watched flag in step (whole series done or not). */
    fun syncSeriesWatched(show: SeriesItem, detail: SeriesDetail, changed: Collection<String>, watched: Boolean) {
        val all = detail.seasons.values.flatten().map { episodeKey(it.id) }
        val nowWatched = (vodWatched.value + if (watched) changed else emptyList()) - (if (watched) emptySet() else changed.toSet())
        val done = all.isNotEmpty() && all.all { it in nowWatched }
        viewModelScope.launch { settings.setVodWatched(listOf("s:${show.id}"), done) }
    }

    // ---- Watch history (v0.5.4) ----------------------------------------------------------------------

    val vodHistory: StateFlow<List<Triple<String, Long, Int?>>> = settings.vodHistory
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Films finished, newest first. */
    fun historyFilms(data: VodCache): List<VodItem> {
        val byId = data.movies.associateBy { it.id }
        return vodHistory.value.filter { it.first.startsWith("m:") }
            .mapNotNull { h -> h.first.removePrefix("m:").toIntOrNull()?.let { byId[it] } }
    }

    /** Series with a finished episode, most recent first, once each. */
    fun historySeries(data: VodCache): List<SeriesItem> {
        val byId = data.series.associateBy { it.id }
        return vodHistory.value.mapNotNull { it.third }.distinct().mapNotNull { byId[it] }
    }

    // ---- Final round (v0.5.4) ---------------------------------------------------------------------

    val vodHidden: StateFlow<Set<String>> = settings.vodHidden.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val vodOrder: StateFlow<List<String>> = settings.vodOrder.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val posterCols: StateFlow<Int> = settings.posterCols.stateIn(viewModelScope, SharingStarted.Eagerly, 6)
    val clock24: StateFlow<Boolean> = settings.clock24.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val accentName: StateFlow<String> = settings.accent.stateIn(viewModelScope, SharingStarted.Eagerly, "Blue")

    fun setClock24(on: Boolean) { viewModelScope.launch { settings.setClock24(on) } }
    fun cycleAccent() {
        val names = TT.AccentChoices.map { it.first }
        val next = names[(names.indexOf(accentName.value) + 1).mod(names.size)]
        viewModelScope.launch { settings.setAccent(next) }
    }
    fun cyclePosterCols() {
        val next = when (posterCols.value) { 5 -> 6; 6 -> 7; else -> 5 }
        viewModelScope.launch { settings.setPosterCols(next) }
    }

    /** All Films or Series categories for Settings, in the chosen order, hidden ones included. */
    fun vodCategoriesForSettings(kind: VodKind): List<CategoryRow> {
        val data = vodData.value ?: return emptyList()
        val (cats, counts) = if (kind == VodKind.Films) data.movieCategories to data.movies.groupingBy { it.categoryId }.eachCount()
        else data.seriesCategories to data.series.groupingBy { it.categoryId }.eachCount()
        val pos = vodOrder.value.withIndex().associate { it.value to it.index }
        return cats.withIndex().sortedBy { (i, c) -> pos["${kind.name}:${c.id}"] ?: (10_000 + i) }
            .mapNotNull { (_, c) -> counts[c.id]?.let { CategoryRow(c.id, prettyCategory(c.name), it) } }
    }

    fun toggleVodHidden(kind: VodKind, catId: String) {
        viewModelScope.launch { settings.toggleVodHidden("${kind.name}:$catId") }
    }

    fun moveVodCategory(kind: VodKind, catId: String, delta: Int) {
        val keys = vodCategoriesForSettings(kind).map { "${kind.name}:${it.id}" }.toMutableList()
        val i = keys.indexOf("${kind.name}:$catId")
        val j = i + delta
        if (i < 0 || j !in keys.indices) return
        keys.add(j, keys.removeAt(i))
        val otherKind = vodOrder.value.filter { !it.startsWith("${kind.name}:") }
        viewModelScope.launch { settings.setVodOrder(otherKind + keys) }
    }

    fun clearVod(what: String) {
        viewModelScope.launch {
            when (what) {
                "history" -> settings.clearVodHistory()
                "continue" -> settings.clearResumePoints()
                "watched" -> settings.clearVodWatched()
            }
        }
        showToast("Cleared")
    }

    /** Surprise me: a random unwatched title from what the grid shows. */
    fun surpriseFilm(list: List<VodItem>) {
        val pick = list.filter { movieKey(it.id) !in vodWatched.value }.ifEmpty { list }.randomOrNull() ?: return
        openFilm(pick)
    }

    fun surpriseSeries(list: List<SeriesItem>) {
        val pick = list.filter { "s:${it.id}" !in vodWatched.value }.ifEmpty { list }.randomOrNull() ?: return
        openSeries(pick)
    }

    /** Last button press anywhere, for "Are you still watching?" (v0.5.4). */
    @Volatile var lastInputAt: Long = System.currentTimeMillis()
    /** True while "Are you still watching?" is on screen; the players leave the remote to it. */
    val stillAsking = MutableStateFlow(false)
    fun touch() { lastInputAt = System.currentTimeMillis() }

    // ---- Catch-up, restart and pause (v0.6) -----------------------------------------------------------

    private var serverZone: String? = null
    private var serverZoneChecked = false

    private suspend fun zone(cfg: ServerConfig): String? {
        if (!serverZoneChecked) {
            // Only a real answer is remembered; after a failure the next catch-up asks again (v0.7.1).
            runCatching { api.serverTimezone(cfg) }.onSuccess { serverZone = it; serverZoneChecked = true }
        }
        return serverZone
    }

    /** Days of catch-up on a channel (any of its versions); 0 = none. */
    fun archiveDaysOf(channel: Channel?): Int = channel?.let { c -> variantsOf(primaryOf(c)).maxOf { it.archiveDays } } ?: 0

    private fun archiveVersionOf(channel: Channel): Channel? = variantsOf(primaryOf(channel)).firstOrNull { it.archiveDays > 0 }

    suspend fun catchupFor(channel: Channel): List<Programme> {
        val cfg = _config.value ?: return emptyList()
        val v = archiveVersionOf(channel) ?: return emptyList()
        val oldest = System.currentTimeMillis() - v.archiveDays * 24L * 60 * 60 * 1000
        return runCatching { api.catchupListings(cfg, v.id) }.getOrDefault(emptyList()).filter { it.start >= oldest }
    }

    /** Plays [minutes] of [channel] from [startMs] through the provider's catch-up; Back returns to live TV. */
    fun playFromArchive(channel: Channel, startMs: Long, minutes: Int, title: String, subtitle: String?, returnTo: Screen = Screen.Player) {
        val cfg = _config.value ?: return
        val v = archiveVersionOf(channel) ?: return
        viewModelScope.launch {
            val url = api.timeshiftUrl(cfg, v.id, startMs, minutes, zone(cfg))
            _vodPlay.value = VodPlay(url, title, subtitle, "c:${v.id}:$startMs", 0L, returnTo = returnTo)
            _screen.value = Screen.VodPlayer
        }
    }

    fun playCatchup(channel: Channel, p: Programme, returnTo: Screen = Screen.Player) {
        val mins = ((p.stop - p.start) / 60_000).toInt() + 2
        playFromArchive(channel, p.start, mins, p.title, "${primaryOf(channel).name}  ·  catch-up from ${hhmm(p.start)}", returnTo)
    }

    /** Restart what's on now from its beginning (channels with catch-up). */
    fun restartProgramme(channel: Channel): Boolean {
        if (archiveDaysOf(channel) == 0) return false
        val nowP = nowNextOf(channel, System.currentTimeMillis()).first ?: return false
        val mins = ((nowP.stop - nowP.start) / 60_000).toInt() + 5
        playFromArchive(channel, nowP.start, mins, nowP.title, "${primaryOf(channel).name}  ·  from the start")
        return true
    }

    /** Carry on from where live TV was paused, through catch-up. */
    fun resumeFromPause(channel: Channel, pausedAt: Long): Boolean {
        if (archiveDaysOf(channel) == 0) return false
        val nowP = nowNextOf(channel, pausedAt).first
        val mins = (((nowP?.stop ?: (pausedAt + 3 * 60 * 60_000)) - pausedAt) / 60_000).toInt().coerceAtLeast(30) + 60
        playFromArchive(channel, pausedAt, mins, nowP?.title ?: primaryOf(channel).name, "${primaryOf(channel).name}  ·  paused at ${hhmm(pausedAt)}")
        return true
    }

    // ---- Two channels: side by side and picture in picture (v0.6) --------------------------------------

    private val _second = MutableStateFlow<Channel?>(null)
    val second: StateFlow<Channel?> = _second.asStateFlow()
    val dualLayout = MutableStateFlow(DualLayout.Side)
    val dualSound = MutableStateFlow(DualSound.Focus)
    /** Focus on the second picture (right tile, or the corner). */
    val focusSecond = MutableStateFlow(false)
    /** Corner position 0 top right, 1 bottom right, 2 bottom left, 3 top left. */
    val cornerPos = MutableStateFlow(0)

    fun startDual(layout: DualLayout, ch: Channel) {
        dualLayout.value = layout
        dualSound.value = if (layout == DualLayout.Side) DualSound.Focus else DualSound.Left
        focusSecond.value = false
        _second.value = primaryOf(ch)
    }

    fun setSecond(ch: Channel) { _second.value = primaryOf(ch) }

    fun closeSecond() {
        val keepSecond = focusSecond.value && dualLayout.value == DualLayout.Side
        val s = _second.value
        _second.value = null
        focusSecond.value = false
        if (keepSecond && s != null) play(s) // the focused picture carries on full screen
    }

    fun swapDual() {
        val main = _playing.value ?: return
        val s = _second.value ?: return
        _second.value = main
        play(s)
    }

    fun toggleDualLayout() {
        dualLayout.value = if (dualLayout.value == DualLayout.Side) DualLayout.Corner else DualLayout.Side
        if (dualLayout.value == DualLayout.Corner && dualSound.value == DualSound.Focus) dualSound.value = DualSound.Left
    }

    /** The second picture uses the lightest version from the same feed as your usual one: it is small, so HD is plenty. */
    fun secondStreamUrl(): String? = _second.value?.let { s ->
        val pref = preferredVariant(s)
        val light = variantsOf(s).firstOrNull { v ->
            val q = (v.quality ?: "").uppercase()
            v.source == pref.source && "HD" in q && "FHD" !in q && "UHD" !in q
        }
        streamUrl(light ?: pref)
    }

    // ---- Recordings through Dispatcharr (v0.7, Terry's build only) ----------------------------------

    /** Dispatcharr API key; empty until recordings are connected in Settings. */
    val dvrKey: StateFlow<String> = settings.dvrKey.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** Recordings only make sense where Dispatcharr is behind TerryTV: not the family copies. */
    val dvrAvailable: Boolean get() = !updater.isFamily

    private fun dvr(): uk.terry.terrytv.data.DvrApi? {
        val key = dvrKey.value.takeIf { it.isNotBlank() } ?: return null
        val cfg = _homeConfig.value ?: return null
        if (!dvrAvailable || current.value.away) return null
        return uk.terry.terrytv.data.DvrApi(cfg.base, key)
    }

    val dvrOn: Boolean get() = dvr() != null

    private val _recordings = MutableStateFlow<List<uk.terry.terrytv.data.DvrRecording>>(emptyList())
    val recordings: StateFlow<List<uk.terry.terrytv.data.DvrRecording>> = _recordings.asStateFlow()
    private var dvrIds: Map<Int, Int> = emptyMap()

    init {
        // Keep the recordings list fresh while TerryTV is open.
        viewModelScope.launch {
            delay(8_000)
            while (true) {
                refreshRecordings()
                delay(60_000)
            }
        }
    }

    fun refreshRecordings() {
        val api = dvr() ?: run { _recordings.value = emptyList(); return }
        viewModelScope.launch {
            runCatching {
                if (dvrIds.isEmpty()) dvrIds = runCatching { api.channelIdsByNumber() }.getOrDefault(emptyMap())
                _recordings.value = api.recordings()
            }
        }
    }

    /** Sign in once with the Dispatcharr web login; only the key it gives is kept. */
    fun connectDvr(user: String, pass: String, onDone: (String?) -> Unit) {
        val cfg = _homeConfig.value ?: return onDone("Set up the server first")
        if (current.value.away) return onDone("Your home server can't be reached from here")
        viewModelScope.launch {
            val r = runCatching { uk.terry.terrytv.data.DvrApi.obtainKey(cfg.base, user.trim(), pass) }
            r.onSuccess { key ->
                settings.setDvrKey(key)
                dvrIds = emptyMap()
                delay(200)
                refreshRecordings()
                onDone(null)
            }.onFailure { onDone(it.message ?: "Could not connect") }
        }
    }

    fun disconnectDvr() {
        viewModelScope.launch { settings.setDvrKey(""); _recordings.value = emptyList() }
    }

    /** Dispatcharr's channel id for a channel: matched by number, else the Xtream id. */
    private fun dvrChannelId(ch: Channel): Int {
        val v = preferredVariant(primaryOf(ch))
        return dvrIds[v.num] ?: v.id
    }

    private fun dvrChannelIds(ch: Channel): Set<Int> =
        variantsOf(primaryOf(ch)).flatMap { listOfNotNull(dvrIds[it.num], it.id) }.toSet()

    /** The recording set for a programme on a channel, if any. */
    fun recordingFor(ch: Channel, p: Programme, list: List<uk.terry.terrytv.data.DvrRecording> = _recordings.value): uk.terry.terrytv.data.DvrRecording? {
        val ids = dvrChannelIds(ch)
        return list.firstOrNull { r ->
            r.channelId in ids && (r.programStart == p.start || (r.programStart == null && r.start < p.stop && r.end > p.start + 60_000))
        }
    }

    private fun dvrAction(done: String, block: suspend (uk.terry.terrytv.data.DvrApi) -> Unit) {
        val api = dvr() ?: return showToast("Connect recordings in Settings first")
        viewModelScope.launch {
            runCatching {
                if (dvrIds.isEmpty()) dvrIds = runCatching { api.channelIdsByNumber() }.getOrDefault(emptyMap())
                block(api)
            }.onSuccess { showToast(done); delay(1_500); refreshRecordings() }
                .onFailure { showToast(it.message ?: "Dispatcharr couldn't do that") }
        }
    }

    /** Record a programme, two minutes early and three late, like a set-top box. */
    fun recordProgramme(ch: Channel, p: Programme) {
        val now = System.currentTimeMillis()
        val start = maxOf(now, p.start - 2 * 60_000)
        dvrAction("Recording set: ${p.title}") { api ->
            api.record(dvrChannelId(ch), start, p.stop + 3 * 60_000, p, epgIdOf(ch))
        }
    }

    fun recordSeries(ch: Channel, p: Programme, newOnly: Boolean) {
        val tvg = epgIdOf(ch) ?: return showToast("This channel has no guide, so a series can't be matched")
        dvrAction(if (newOnly) "Recording new episodes of ${p.title}" else "Recording every episode of ${p.title}") { api ->
            api.seriesRule(tvg, p.title, newOnly, dvrChannelId(ch))
        }
    }

    /** Record what's on now on a channel, from now to the end of the programme (or an hour). */
    fun recordNow(ch: Channel) {
        val now = System.currentTimeMillis()
        val p = nowNextOf(ch, now).first
        if (p != null) recordProgramme(ch, p)
        else dvrAction("Recording ${primaryOf(ch).name} for the next hour") { api -> api.record(dvrChannelId(ch), now, now + 60 * 60_000, null, epgIdOf(ch)) }
    }

    fun deleteRecording(r: uk.terry.terrytv.data.DvrRecording) =
        dvrAction(if (r.isScheduled) "Recording cancelled" else "Recording deleted") { api -> api.delete(r.id) }

    fun stopRecording(r: uk.terry.terrytv.data.DvrRecording) =
        dvrAction("Recording stopped; what's recorded so far is kept") { api -> api.stop(r.id) }

    fun playRecording(r: uk.terry.terrytv.data.DvrRecording) {
        val api = dvr() ?: return
        if (r.isScheduled) return showToast("This recording starts at ${hhmm(r.start)}")
        val chName = channelNameForDvr(r.channelId)
        _vodPlay.value = VodPlay(
            url = api.playUrl(r),
            title = r.title,
            subtitle = listOfNotNull(r.subtitle, chName, if (r.isRecording) "still recording" else null).joinToString("  ·  ").ifBlank { null },
            key = "r:${r.id}",
            startAtMs = 0L,
            returnTo = _screen.value,
            headers = api.playHeaders,
        )
        _screen.value = Screen.VodPlayer
    }

    fun channelNameForDvr(dvrId: Int): String? {
        val num = dvrIds.entries.firstOrNull { it.value == dvrId }?.key
        val all = repo.data.value?.channels.orEmpty()
        val ch = (num?.let { n -> all.firstOrNull { it.num == n } }) ?: all.firstOrNull { it.id == dvrId }
        return ch?.let { primaryOf(it).name }
    }

    /** The guide id (tvg-id) Dispatcharr knows the channel by. */
    private fun epgIdOf(ch: Channel): String? = variantsOf(primaryOf(ch)).firstNotNullOfOrNull { it.epgId?.takeIf { e -> e.isNotBlank() } }
}
