package uk.terry.terrytv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant

/** A recording in Dispatcharr's DVR (v0.7). Times in epoch ms. */
data class DvrRecording(
    val id: Int,
    val channelId: Int,
    val start: Long,
    val end: Long,
    /** Dispatcharr's status: scheduled, recording, completed, stopped, interrupted… (empty = scheduled). */
    val status: String,
    val title: String,
    val subtitle: String?,
    val description: String?,
    val poster: String?,
    /** Start of the programme it was set for, to match it in the guide. */
    val programStart: Long?,
    /** Playlist of a recording in progress, relative to the server. */
    val liveUrl: String?,
) {
    val isRecording get() = status.equals("recording", true)
    val isDone get() = status.lowercase() in setOf("completed", "stopped", "interrupted", "failed")
    val isScheduled get() = !isRecording && !isDone
    val failed get() = status.lowercase() in setOf("interrupted", "failed")
}

/**
 * Dispatcharr's own API for recordings (v0.7, Terry's build only). Dispatcharr does the recording,
 * so several can run at once and they carry on with every TV off. Signs in with an API key sent as
 * X-API-Key; the key is made once from the web login and only the key is kept.
 */
class DvrApi(private val base: String, private val apiKey: String) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client: OkHttpClient = Net.client(10, 30).newBuilder()
        .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("X-API-Key", apiKey).build()) }
        .build()

    /** Headers the video player sends when playing a recording. */
    val playHeaders: Map<String, String> get() = mapOf("X-API-Key" to apiKey)

    private suspend fun call(method: String, path: String, body: JsonElement? = null): JsonElement? = withContext(Dispatchers.IO) {
        val rb = body?.toString()?.toRequestBody("application/json".toMediaType())
            ?: if (method == "POST") "{}".toRequestBody("application/json".toMediaType()) else null
        val req = Request.Builder().url(base.trimEnd('/') + path).method(method, rb).header("User-Agent", "TerryTV").build()
        client.newCall(req).execute().use { resp ->
            when {
                resp.code == 401 || resp.code == 403 -> throw IOException("Dispatcharr refused the recordings key: reconnect recordings in Settings")
                !resp.isSuccessful -> throw IOException("Dispatcharr answered HTTP ${resp.code}")
            }
            val text = resp.body?.string().orEmpty()
            if (text.isBlank()) null else json.parseToJsonElement(text)
        }
    }

    private fun list(e: JsonElement?): List<JsonObject> = when (e) {
        is JsonArray -> e.filterIsInstance<JsonObject>()
        is JsonObject -> (e["results"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        else -> emptyList()
    }

    suspend fun recordings(): List<DvrRecording> = list(call("GET", "/api/channels/recordings/")).mapNotNull { o ->
        val id = o["id"].int() ?: return@mapNotNull null
        val cp = o["custom_properties"] as? JsonObject
        val prog = cp?.get("program") as? JsonObject
        DvrRecording(
            id = id,
            channelId = o["channel"].int() ?: 0,
            start = time(o["start_time"]) ?: 0L,
            end = time(o["end_time"]) ?: 0L,
            status = cp?.get("status").str().orEmpty(),
            title = NameCleaner.clean(prog?.get("title").str() ?: "Recording $id"),
            subtitle = prog?.get("sub_title").str()?.takeIf { it.isNotBlank() },
            description = prog?.get("description").str()?.takeIf { it.isNotBlank() },
            poster = cp?.get("poster_url").str(),
            programStart = time(prog?.get("start_time")),
            liveUrl = (cp?.get("file_url") ?: cp?.get("output_file_url")).str(),
        )
    }.sortedByDescending { it.start }

    /** Dispatcharr's own channel ids, keyed by channel number. */
    suspend fun channelIdsByNumber(): Map<Int, Int> =
        list(call("GET", "/api/channels/channels/?page_size=5000")).mapNotNull { o ->
            val num = o["channel_number"].str()?.toDoubleOrNull()?.toInt() ?: return@mapNotNull null
            val id = o["id"].int() ?: return@mapNotNull null
            num to id
        }.toMap()

    suspend fun record(channelId: Int, startMs: Long, endMs: Long, p: Programme?, tvgId: String?) {
        val body = buildJsonObject {
            put("channel", channelId)
            put("start_time", Instant.ofEpochMilli(startMs).toString())
            put("end_time", Instant.ofEpochMilli(endMs).toString())
            put("custom_properties", buildJsonObject {
                if (p != null) put("program", buildJsonObject {
                    put("title", p.title)
                    p.subtitle?.let { put("sub_title", it) }
                    p.desc?.let { put("description", it) }
                    put("start_time", Instant.ofEpochMilli(p.start).toString())
                    put("end_time", Instant.ofEpochMilli(p.stop).toString())
                    tvgId?.let { put("tvg_id", it) }
                })
            })
        }
        call("POST", "/api/channels/recordings/", body)
    }

    /** Record every episode (or only new ones) of a programme on one channel's guide. */
    suspend fun seriesRule(tvgId: String, title: String, newOnly: Boolean, channelId: Int?) {
        val body = buildJsonObject {
            put("tvg_id", tvgId)
            put("title", title)
            put("title_mode", "exact")
            put("mode", if (newOnly) "new" else "all")
            channelId?.let { put("channel_id", it) }
        }
        call("POST", "/api/channels/series-rules/", body)
        runCatching { call("POST", "/api/channels/series-rules/evaluate/", buildJsonObject { put("tvg_id", tvgId) }) }
    }

    suspend fun delete(id: Int) { call("DELETE", "/api/channels/recordings/$id/") }

    suspend fun stop(id: Int) { call("POST", "/api/channels/recordings/$id/stop/") }

    /** Where the player streams a recording from: the live playlist while recording, else the file. */
    fun playUrl(r: DvrRecording): String =
        if (r.isRecording && r.liveUrl != null) base.trimEnd('/') + r.liveUrl else base.trimEnd('/') + "/api/channels/recordings/${r.id}/file/"

    companion object {
        /**
         * Signs in once with the Dispatcharr web login and returns an API key for TerryTV to keep.
         * The password is used for this call only and never stored.
         */
        suspend fun obtainKey(base: String, user: String, pass: String): String = withContext(Dispatchers.IO) {
            val json = Json { ignoreUnknownKeys = true; isLenient = true }
            val client = Net.client(10, 30)
            val url = base.trimEnd('/')
            fun post(path: String, body: String, bearer: String?): JsonElement? {
                val b = Request.Builder().url(url + path).post(body.toRequestBody("application/json".toMediaType()))
                bearer?.let { b.header("Authorization", "Bearer $it") }
                return client.newCall(b.build()).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 400) throw IOException("Wrong Dispatcharr username or password")
                    if (!resp.isSuccessful) throw IOException("Dispatcharr answered HTTP ${resp.code}")
                    resp.body?.string()?.takeIf { it.isNotBlank() }?.let { json.parseToJsonElement(it) }
                }
            }
            val login = buildJsonObject { put("username", user); put("password", pass) }.toString()
            val access = (post("/api/accounts/token/", login, null) as? JsonObject)?.get("access").str()
                ?: throw IOException("Dispatcharr did not sign in")
            val made = post("/api/accounts/api-keys/generate/", "{}", access)
            findKey(made) ?: throw IOException("Dispatcharr did not give a key")
        }

        /** The key in Dispatcharr's answer: the first long text value under a name containing "key". */
        private fun findKey(e: JsonElement?, name: String = ""): String? = when (e) {
            is JsonPrimitive -> e.contentOrNull?.takeIf { name.contains("key", true) && it.length >= 16 && ' ' !in it }
            is JsonObject -> e.entries.firstNotNullOfOrNull { (k, v) -> findKey(v, k) }
            is JsonArray -> e.firstNotNullOfOrNull { findKey(it, name) }
            else -> null
        }
    }
}

private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { this !is JsonNull }?.contentOrNull
private fun JsonElement?.int(): Int? = str()?.toDoubleOrNull()?.toInt()
private fun time(e: JsonElement?): Long? = e.str()?.let { s ->
    runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
        ?: runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
}
