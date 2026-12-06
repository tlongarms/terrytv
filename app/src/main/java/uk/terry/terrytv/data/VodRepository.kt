package uk.terry.terrytv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File

/**
 * Films and series, cache-first like the channel list (spec A1): the saved copy shows straight away,
 * a refresh runs quietly afterwards. Errors here never show in the header, so a server without
 * VOD (for example Dispatcharr) simply has no Films or Series tabs.
 */
@OptIn(ExperimentalSerializationApi::class)
class VodRepository(
    context: Context,
    private val api: XtreamApi,
) {
    private val file = File(context.filesDir, "vod.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    private val _data = MutableStateFlow<VodCache?>(null)
    val data: StateFlow<VodCache?> = _data.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    suspend fun loadCache() = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext
        runCatching { file.inputStream().buffered().use { json.decodeFromStream(VodCache.serializer(), it) } }
            .onSuccess { _data.value = it }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        file.delete()
        _data.value = null
    }

    suspend fun refresh(cfg: ServerConfig, force: Boolean = false) {
        val current = _data.value
        // An empty result is checked again sooner, so VOD switched on in Dispatcharr shows up the same evening.
        val staleAfter = if (current != null && current.movies.isEmpty() && current.series.isEmpty()) EMPTY_STALE_AFTER_MS else STALE_AFTER_MS
        if (!force && current != null && System.currentTimeMillis() - current.savedAt < staleAfter) return
        if (!lock.tryLock()) return
        try {
            _refreshing.value = true
            val next = VodCache(
                savedAt = System.currentTimeMillis(),
                movieCategories = api.vodCategories(cfg),
                movies = api.vodStreams(cfg),
                seriesCategories = api.seriesCategories(cfg),
                series = api.seriesList(cfg),
            )
            _data.value = next
            withContext(Dispatchers.IO) {
                val tmp = File(file.parentFile, "vod.json.tmp")
                tmp.outputStream().buffered().use { json.encodeToStream(VodCache.serializer(), next, it) }
                tmp.renameTo(file)
            }
        } catch (_: Exception) {
            // Keep whatever we had; VOD is never allowed to disturb live TV.
        } finally {
            _refreshing.value = false
            lock.unlock()
        }
    }

    companion object {
        const val STALE_AFTER_MS = 12L * 60 * 60 * 1000
        const val EMPTY_STALE_AFTER_MS = 30L * 60 * 1000
    }
}
