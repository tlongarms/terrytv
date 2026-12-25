package uk.terry.terrytv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Cache-first channel list (spec A1).
 * - [loadCache] fills [data] from the device straight away, so the app opens without waiting.
 * - [refresh] runs in the background, only when the cache is stale or when forced,
 *   and only publishes a new value when something actually changed.
 */
class ChannelRepository(
    context: Context,
    private val api: XtreamApi,
    /** Put before the file name, so each server keeps its own saved copy (v0.8). */
    private val prefix: String = "",
) {
    private val file = File(context.filesDir, "${prefix}channels.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    private val _data = MutableStateFlow<ChannelCache?>(null)
    val data: StateFlow<ChannelCache?> = _data.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    suspend fun loadCache() = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext
        runCatching { json.decodeFromString(ChannelCache.serializer(), file.readText()) }
            .onSuccess { _data.value = it }
    }

    /** Clears the cache, for example when the server or user changes. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        file.delete()
        _data.value = null
    }

    suspend fun refresh(cfg: ServerConfig, force: Boolean = false) {
        val current = _data.value
        if (!force && current != null && System.currentTimeMillis() - current.savedAt < STALE_AFTER_MS) return
        if (!lock.tryLock()) return // a refresh is already running
        try {
            _refreshing.value = true
            val categories = api.categories(cfg)
            val channels = api.channels(cfg)
            // An empty answer where there were channels is a server fault, not a new line-up (v0.7.1).
            if (channels.isEmpty() && !current?.channels.isNullOrEmpty()) throw java.io.IOException("The server sent an empty channel list")
            val now = System.currentTimeMillis()
            val unchanged = current != null && current.categories == categories && current.channels == channels
            val next = if (unchanged) current!!.copy(savedAt = now) else ChannelCache(now, categories, channels)
            // Publishing an equal list would not move anything on screen, but only swap when it changed.
            _data.value = next
            withContext(Dispatchers.IO) {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(json.encodeToString(ChannelCache.serializer(), next))
                java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) // renameTo cannot replace a file on Windows
            }
            _lastError.value = null
        } catch (e: Exception) {
            _lastError.value = e.message ?: "Refresh failed"
        } finally {
            _refreshing.value = false
            lock.unlock()
        }
    }

    companion object {
        const val STALE_AFTER_MS = 6L * 60 * 60 * 1000
    }
}
