package uk.terry.terrytv.data

import android.content.Context
import kotlinx.coroutines.CancellationException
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
 * VOD (for example Dispatcharr) simply has no Films or Series tabs. A list that fails to load
 * keeps its saved copy (v0.7.1, see [mergeVod]).
 */
@OptIn(ExperimentalSerializationApi::class)
class VodRepository(
    context: Context,
    private val api: XtreamApi,
    /** Put before the file name, so each server keeps its own saved copy (v0.8). */
    private val prefix: String = "",
) {
    private val file = File(context.filesDir, "${prefix}vod.json")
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

    /** Returns the lists that could not be refreshed; empty when all is well or nothing was due. */
    suspend fun refresh(cfg: ServerConfig, force: Boolean = false): List<VodProblem> {
        val current = _data.value
        // An empty list is checked again sooner, so VOD switched on in Dispatcharr shows up the same evening.
        val staleAfter = if (current != null && (current.movies.isEmpty() || current.series.isEmpty())) EMPTY_STALE_AFTER_MS else STALE_AFTER_MS
        if (!force && current != null && System.currentTimeMillis() - current.savedAt < staleAfter) return emptyList()
        if (!lock.tryLock()) return emptyList()
        try {
            _refreshing.value = true
            val films = VodPart(attempt { api.vodCategories(cfg) }, attempt { api.vodStreams(cfg) })
            val series = VodPart(attempt { api.seriesCategories(cfg) }, attempt { api.seriesList(cfg) })
            val (next, problems) = mergeVod(_data.value, films, series, System.currentTimeMillis())
            // Nothing saved and nothing fetched: stay "not loaded" rather than saving an empty list.
            if (_data.value == null && problems.isNotEmpty() && next.movies.isEmpty() && next.series.isEmpty()) return problems
            _data.value = next
            withContext(Dispatchers.IO) {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.outputStream().buffered().use { json.encodeToStream(VodCache.serializer(), next, it) }
                java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) // renameTo cannot replace a file on Windows
            }
            return problems
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep whatever we had; VOD is never allowed to disturb live TV.
            return listOf(VodProblem("Films and series", "Could not save the lists: ${e.javaClass.simpleName}", 0))
        } finally {
            _refreshing.value = false
            lock.unlock()
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    companion object {
        const val STALE_AFTER_MS = 12L * 60 * 60 * 1000
        const val EMPTY_STALE_AFTER_MS = 30L * 60 * 1000
    }
}
