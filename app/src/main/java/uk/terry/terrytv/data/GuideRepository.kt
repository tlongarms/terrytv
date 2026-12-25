package uk.terry.terrytv.data

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Cache-first guide (spec A1, M2).
 * The XMLTV file is streamed and parsed in the background; only the next 24 hours
 * (plus the programme on now) for channels we know are kept.
 */
class GuideRepository(
    context: Context,
    private val api: XtreamApi,
    /** Put before the file name, so each server keeps its own saved copy (v0.8). */
    private val prefix: String = "",
) {
    private val file = File(context.filesDir, "${prefix}guide.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    private val _guide = MutableStateFlow<GuideCache?>(null)
    val guide: StateFlow<GuideCache?> = _guide.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    suspend fun loadCache() = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext
        runCatching { json.decodeFromString(GuideCache.serializer(), file.readText()) }
            .onSuccess { _guide.value = it }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        file.delete()
        _guide.value = null
    }

    suspend fun refresh(cfg: ServerConfig, channels: List<Channel>, force: Boolean = false) {
        if (channels.isEmpty()) return
        val current = _guide.value
        if (!force && current != null && System.currentTimeMillis() - current.savedAt < STALE_AFTER_MS) return
        if (!lock.tryLock()) return
        try {
            _refreshing.value = true
            val parsed = api.withXmltv(cfg) { input -> parse(input, channels) }
            val next = GuideCache(System.currentTimeMillis(), parsed)
            _guide.value = next
            withContext(Dispatchers.IO) {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(json.encodeToString(GuideCache.serializer(), next))
                java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) // renameTo cannot replace a file on Windows
            }
            _lastError.value = null
        } catch (e: Exception) {
            _lastError.value = e.message ?: "Guide refresh failed"
        } finally {
            _refreshing.value = false
            lock.unlock()
        }
    }

    /**
     * Matches XMLTV channels to our channels by, in order:
     * the stream's epg_channel_id, the channel number or stream id, then the cleaned display name.
     */
    private fun parse(input: InputStream, channels: List<Channel>): Map<Int, List<Programme>> {
        val byEpgId = channels.filter { !it.epgId.isNullOrBlank() }.associateBy { it.epgId!!.lowercase() }
        val byNum = channels.associateBy { it.num.toString() }
        val byStreamId = channels.associateBy { it.id.toString() }
        val byName = channels.associateBy { norm(it.name) }

        val xmlToStream = HashMap<String, Int>()
        val out = HashMap<Int, MutableList<Programme>>()
        val now = System.currentTimeMillis()
        val horizon = now + HORIZON_MS
        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)

        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)

        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (p.name) {
                    "channel" -> {
                        val id = p.getAttributeValue(null, "id") ?: ""
                        val names = mutableListOf<String>()
                        while (!(p.next() == XmlPullParser.END_TAG && p.name == "channel")) {
                            if (p.eventType == XmlPullParser.START_TAG && p.name == "display-name") {
                                names += p.nextText()
                            }
                            if (p.eventType == XmlPullParser.END_DOCUMENT) break
                        }
                        val match = byEpgId[id.lowercase()] ?: byNum[id] ?: byStreamId[id]
                            ?: names.firstNotNullOfOrNull { byName[norm(NameCleaner.clean(it))] }
                        if (match != null) xmlToStream[id] = match.id
                    }
                    "programme" -> {
                        val chId = p.getAttributeValue(null, "channel") ?: ""
                        val streamId = xmlToStream[chId]
                            ?: (byEpgId[chId.lowercase()] ?: byNum[chId] ?: byStreamId[chId])?.id
                        val start = parseTime(fmt, p.getAttributeValue(null, "start"))
                        val stop = parseTime(fmt, p.getAttributeValue(null, "stop"))
                        var title = ""
                        var desc: String? = null
                        var icon: String? = null
                        var subtitle: String? = null
                        var episode: String? = null
                        while (!(p.next() == XmlPullParser.END_TAG && p.name == "programme")) {
                            if (p.eventType == XmlPullParser.START_TAG) {
                                when (p.name) {
                                    "title" -> if (title.isEmpty()) title = p.nextText()
                                    "desc" -> if (desc == null) desc = p.nextText()
                                    "icon" -> if (icon == null) icon = p.getAttributeValue(null, "src")
                                    "sub-title" -> if (subtitle == null) subtitle = p.nextText()
                                    "episode-num" -> {
                                        val system = p.getAttributeValue(null, "system")
                                        val text = p.nextText().trim()
                                        val parsed = if (system == "xmltv_ns") xmltvNs(text) else onscreen(text)
                                        if (parsed != null && (episode == null || system == "onscreen")) episode = parsed
                                    }
                                }
                            }
                            if (p.eventType == XmlPullParser.END_DOCUMENT) break
                        }
                        if (streamId != null && start != null && stop != null && stop > now && start < horizon) {
                            out.getOrPut(streamId) { mutableListOf() } +=
                                Programme(
                                    start, stop, title.trim(), desc?.trim()?.takeIf { it.isNotEmpty() }, icon,
                                    subtitle?.trim()?.takeIf { it.isNotEmpty() && !it.equals(title.trim(), ignoreCase = true) },
                                    episode,
                                )
                        }
                    }
                }
            }
            event = p.next()
        }
        return out.mapValues { (_, list) -> list.sortedBy { it.start } }
    }

    private fun parseTime(fmt: SimpleDateFormat, s: String?): Long? {
        if (s.isNullOrBlank()) return null
        val v = s.trim()
        return runCatching {
            if (v.length >= 20) fmt.parse(v)?.time
            else SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }.parse(v.take(14))?.time
        }.getOrNull()
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    companion object {
        const val STALE_AFTER_MS = 6L * 60 * 60 * 1000
        const val HORIZON_MS = 24L * 60 * 60 * 1000
    }
}

/** The programme on now and the next one, for a channel. */
fun GuideCache?.nowNext(streamId: Int, now: Long): Pair<Programme?, Programme?> {
    val list = this?.byChannel?.get(streamId) ?: return null to null
    val idx = list.indexOfFirst { it.start <= now && it.stop > now }
    return if (idx >= 0) list[idx] to list.getOrNull(idx + 1)
    else null to list.firstOrNull { it.start > now }
}

/** Programmes after the one on now, for the info panel. */
fun GuideCache?.upcoming(streamId: Int, now: Long, count: Int): List<Programme> =
    this?.byChannel?.get(streamId)?.filter { it.start > now }?.take(count).orEmpty()

/** xmltv_ns is "season.episode.part", counted from zero: "1.3." is S2 E4 (v0.5.4). */
private fun xmltvNs(text: String): String? {
    val parts = text.split('.')
    val season = parts.getOrNull(0)?.substringBefore('/')?.trim()?.toIntOrNull()
    val ep = parts.getOrNull(1)?.substringBefore('/')?.trim()?.toIntOrNull()
    return when {
        season != null && ep != null -> "S${season + 1} E${ep + 1}"
        ep != null -> "E${ep + 1}"
        else -> null
    }
}

/** Onscreen numbers vary ("S02E04", "2x04", "Ep 4"); tidy the common ones, keep the rest as given. */
private fun onscreen(text: String): String? {
    if (text.isBlank()) return null
    Regex("""[Ss](\d+)\s*[Ee](\d+)""").find(text)?.let { return "S${it.groupValues[1].toInt()} E${it.groupValues[2].toInt()}" }
    Regex("""(\d+)x(\d+)""").find(text)?.let { return "S${it.groupValues[1].toInt()} E${it.groupValues[2].toInt()}" }
    return text.take(20)
}
