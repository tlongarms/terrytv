package uk.terry.terrytv.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Client for Dispatcharr's Xtream Codes output (player_api.php). */
class XtreamApi(
    private val client: OkHttpClient = Net.client(10, 60),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun checkAccount(cfg: ServerConfig): AccountStatus {
        val root = get(apiUrl(cfg, null)) as? JsonObject
            ?: throw IOException("The server did not answer like an Xtream server")
        val info = root["user_info"] as? JsonObject
            ?: throw IOException("The server did not answer like an Xtream server")
        val auth = info["auth"].str()?.toDoubleOrNull()?.toInt() ?: 0
        val status = info["status"].str() ?: ""
        return if (auth == 1) {
            AccountStatus(true, if (status.isBlank()) "Connected" else "Connected ($status)")
        } else {
            AccountStatus(false, "Wrong username or XC password")
        }
    }

    /**
     * Is an Xtream server there at all (v0.8)? Any JSON answer will do, even "wrong password"; a hotel
     * router's web page, an error page or no answer in a few seconds will not.
     */
    suspend fun answers(cfg: ServerConfig): Boolean = withContext(Dispatchers.IO) {
        try {
            val quick = client.newBuilder().callTimeout(ANSWER_SECS, TimeUnit.SECONDS).build()
            val request = Request.Builder().url(apiUrl(cfg, null)).header("User-Agent", "TerryTV/0.1").build()
            quick.newCall(request).execute().use { resp ->
                resp.code < 500 && json.parseToJsonElement(resp.body?.string().orEmpty()) is JsonObject
            }
        } catch (e: Exception) {
            false
        }
    }

    suspend fun categories(cfg: ServerConfig): List<Category> {
        val arr = get(apiUrl(cfg, "get_live_categories")) as? JsonArray ?: throw IOException(NOT_A_LIST)
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["category_id"].str() ?: return@mapNotNull null
            Category(id = id, name = o["category_name"].str()?.trim().orEmpty().ifEmpty { "Category $id" })
        }
    }

    suspend fun channels(cfg: ServerConfig): List<Channel> {
        val arr = get(apiUrl(cfg, "get_live_streams")) as? JsonArray ?: throw IOException(NOT_A_LIST)
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["stream_id"].str()?.toDoubleOrNull()?.toInt() ?: return@mapNotNull null
            val raw = o["name"].str().orEmpty()
            Channel(
                id = id,
                num = o["num"].str()?.toDoubleOrNull()?.toInt() ?: id,
                rawName = raw,
                name = NameCleaner.clean(raw),
                categoryId = o["category_id"].str().orEmpty(),
                logo = o["stream_icon"].str()?.takeIf { it.isNotBlank() },
                epgId = o["epg_channel_id"].str()?.takeIf { it.isNotBlank() },
                quality = NameCleaner.quality(raw),
                archiveDays = if (o["tv_archive"].str()?.toDoubleOrNull()?.toInt() == 1)
                    (o["tv_archive_duration"].str()?.toDoubleOrNull()?.toInt() ?: 1).coerceAtLeast(1) else 0,
            )
        }.sortedWith(compareBy<Channel> { it.num }.thenBy { it.name })
    }

    /**
     * Streams the XMLTV guide to [block] without loading it all into memory.
     * Runs on the IO dispatcher; the response is closed afterwards.
     */
    suspend fun <T> withXmltv(cfg: ServerConfig, block: (java.io.InputStream) -> T): T = withContext(Dispatchers.IO) {
        val url = "${cfg.base}/xmltv.php".toHttpUrl().newBuilder()
            .addQueryParameter("username", cfg.user)
            .addQueryParameter("password", cfg.pass)
            .build()
        val guideClient = client.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()
        val request = Request.Builder().url(url).header("User-Agent", "TerryTV/0.2").build()
        guideClient.newCall(request).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) throw IOException("Wrong username or XC password")
            if (!resp.isSuccessful) throw IOException("Guide download failed (HTTP ${resp.code})")
            val body = resp.body ?: throw IOException("Empty guide from server")
            block(body.byteStream())
        }
    }

    // ---- Films and series (v0.4) -------------------------------------------------------------

    suspend fun vodCategories(cfg: ServerConfig): List<Category> =
        getList(apiUrl(cfg, "get_vod_categories"), CategoryDto.serializer()).mapNotNull { it.toCategory() }

    suspend fun seriesCategories(cfg: ServerConfig): List<Category> =
        getList(apiUrl(cfg, "get_series_categories"), CategoryDto.serializer()).mapNotNull { it.toCategory() }

    suspend fun vodStreams(cfg: ServerConfig): List<VodItem> =
        getList(apiUrl(cfg, "get_vod_streams"), VodDto.serializer()).mapNotNull { d ->
            val id = d.stream_id.str()?.toDoubleOrNull()?.toInt() ?: return@mapNotNull null
            val raw = d.name.str()?.trim().orEmpty()
            if (raw.isEmpty()) return@mapNotNull null
            VodItem(
                id = id,
                name = raw,
                categoryId = d.category_id.str().orEmpty(),
                poster = d.stream_icon.str()?.takeIf { it.isNotBlank() },
                rating = d.rating.str()?.takeIf { it.isNotBlank() && it != "0" },
                year = d.year.str()?.takeIf { it.isNotBlank() } ?: yearIn(raw),
                ext = d.container_extension.str()?.takeIf { it.isNotBlank() } ?: "mp4",
                added = d.added.str()?.toLongOrNull() ?: 0L,
            )
        }

    suspend fun seriesList(cfg: ServerConfig): List<SeriesItem> =
        getList(apiUrl(cfg, "get_series"), SeriesDto.serializer()).mapNotNull { d ->
            val id = d.series_id.str()?.toDoubleOrNull()?.toInt() ?: return@mapNotNull null
            val raw = d.name.str()?.trim().orEmpty()
            if (raw.isEmpty()) return@mapNotNull null
            SeriesItem(
                id = id,
                name = raw,
                categoryId = d.category_id.str().orEmpty(),
                cover = d.cover.str()?.takeIf { it.isNotBlank() },
                plot = d.plot.str()?.takeIf { it.isNotBlank() },
                rating = d.rating.str()?.takeIf { it.isNotBlank() && it != "0" },
                year = (d.year.str() ?: d.releaseDate.str() ?: d.releasedate.str())?.take(4)?.takeIf { it.isNotBlank() } ?: yearIn(raw),
                added = d.last_modified.str()?.toLongOrNull() ?: 0L,
            )
        }

    suspend fun movieDetail(cfg: ServerConfig, id: Int): MovieDetail {
        val b = apiUrl(cfg, "get_vod_info").newBuilder().addQueryParameter("vod_id", id.toString()).build()
        val info = (get(b) as? JsonObject)?.get("info") as? JsonObject
        return MovieDetail(
            plot = info?.get("plot").str() ?: info?.get("description").str(),
            genre = info?.get("genre").str(),
            duration = info?.get("duration").str(),
            director = info?.get("director").str(),
            cast = info?.get("cast").str() ?: info?.get("actors").str(),
            backdrop = info?.get("backdrop_path").firstString(),
            video = videoInfo(info),
        )
    }

    /** "video": {"codec_name": "hevc", "width": 3840, "height": 2160, "pix_fmt": "yuv420p10le", "profile": "Main 10"}. */
    private fun videoInfo(info: JsonObject?): VideoInfo? {
        val v = info?.get("video") as? JsonObject ?: return null
        val w = v["width"].str()?.toDoubleOrNull()?.toInt() ?: 0
        val h = v["height"].str()?.toDoubleOrNull()?.toInt() ?: 0
        val codec = v["codec_name"].str()
        val tenBit = listOf(v["pix_fmt"].str(), v["profile"].str(), v["bits_per_raw_sample"].str()).any { s ->
            s != null && (s.contains("10") || s.contains("12"))
        }
        if (codec == null && w == 0) return null
        return VideoInfo(codec, w, h, tenBit)
    }

    suspend fun seriesDetail(cfg: ServerConfig, id: Int): SeriesDetail {
        val b = apiUrl(cfg, "get_series_info").newBuilder().addQueryParameter("series_id", id.toString()).build()
        val root = get(b) as? JsonObject ?: throw IOException("No details for this series")
        val info = root["info"] as? JsonObject
        // Episodes come as {"1": [...], "2": [...]} on most servers, or as a list of lists.
        val groups: List<JsonArray> = when (val e = root["episodes"]) {
            is JsonObject -> e.values.mapNotNull { it as? JsonArray }
            is JsonArray -> e.mapNotNull { it as? JsonArray }
            else -> emptyList()
        }
        val episodes = groups.flatten().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val epId = o["id"].str() ?: return@mapNotNull null
            val epInfo = o["info"] as? JsonObject
            val season = o["season"].str()?.toDoubleOrNull()?.toInt() ?: 1
            val num = o["episode_num"].str()?.toDoubleOrNull()?.toInt() ?: 0
            Episode(
                id = epId,
                season = season,
                num = num,
                title = o["title"].str()?.trim().orEmpty().ifEmpty { "Episode $num" },
                ext = o["container_extension"].str()?.takeIf { it.isNotBlank() } ?: "mp4",
                plot = epInfo?.get("plot").str()?.takeIf { it.isNotBlank() },
                durationSecs = epInfo?.get("duration_secs").str()?.toDoubleOrNull()?.toInt() ?: 0,
                image = epInfo?.get("movie_image").str()?.takeIf { it.isNotBlank() },
                video = videoInfo(epInfo),
            )
        }
        return SeriesDetail(
            plot = info?.get("plot").str(),
            genre = info?.get("genre").str(),
            cast = info?.get("cast").str(),
            backdrop = info?.get("backdrop_path").firstString(),
            seasons = episodes.groupBy { it.season }.toSortedMap().mapValues { (_, l) -> l.sortedBy { it.num } },
        )
    }

    fun movieUrl(cfg: ServerConfig, item: VodItem): String =
        "${cfg.base}/movie/${Uri.encode(cfg.user)}/${Uri.encode(cfg.pass)}/${item.id}.${item.ext}"

    fun episodeUrl(cfg: ServerConfig, ep: Episode): String =
        "${cfg.base}/series/${Uri.encode(cfg.user)}/${Uri.encode(cfg.pass)}/${ep.id}.${ep.ext}"

    /**
     * Reads a big JSON list straight from the network without holding the whole text in memory
     * (film lists can run to tens of thousands of entries). Anything but a complete list is an
     * error (v0.7.1): it used to count as "no titles", which wiped the saved films.
     */
    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun <T> getList(url: HttpUrl, ser: KSerializer<T>): List<T> = withContext(Dispatchers.IO) {
        val listClient = client.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()
        val request = Request.Builder().url(url).header("User-Agent", "TerryTV/0.4").build()
        listClient.newCall(request).execute().use { resp ->
            when {
                resp.code == 401 || resp.code == 403 -> throw IOException("Wrong username or XC password")
                !resp.isSuccessful -> throw IOException("Server answered HTTP ${resp.code}")
            }
            val body = resp.body ?: throw IOException("Empty answer from server")
            try {
                json.decodeFromStream(ListSerializer(ser), body.byteStream())
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                // Never include the parser's message: it can quote the answer.
                throw IOException(NOT_A_LIST)
            }
        }
    }

    private fun yearIn(name: String): String? = Regex("\\((19|20)\\d{2}\\)").find(name)?.value?.trim('(', ')')

    /** Logo URLs may come back relative to the server; make them absolute. */
    fun absoluteUrl(cfg: ServerConfig, url: String?): String? = when {
        url.isNullOrBlank() -> null
        url.startsWith("http://") || url.startsWith("https://") -> url
        url.startsWith("/") -> cfg.base + url
        else -> "${cfg.base}/$url"
    }

    /** The server's own time zone, used for catch-up addresses (v0.6). */
    suspend fun serverTimezone(cfg: ServerConfig): String? =
        ((get(apiUrl(cfg, null)) as? JsonObject)?.get("server_info") as? JsonObject)?.get("timezone").str()?.takeIf { it.isNotBlank() }

    /**
     * Past programmes on a channel with catch-up (v0.6), newest first. Xtream's full listing for one
     * channel; titles usually arrive base64 encoded.
     */
    suspend fun catchupListings(cfg: ServerConfig, streamId: Int): List<Programme> {
        val url = apiUrl(cfg, "get_simple_data_table").newBuilder().addQueryParameter("stream_id", streamId.toString()).build()
        val list = (get(url) as? JsonObject)?.get("epg_listings") as? JsonArray ?: return emptyList()
        val now = System.currentTimeMillis()
        return list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val start = (o["start_timestamp"].str()?.toLongOrNull() ?: return@mapNotNull null) * 1000
            val stop = (o["stop_timestamp"].str()?.toLongOrNull() ?: return@mapNotNull null) * 1000
            if (stop > now) return@mapNotNull null
            val archived = o["has_archive"].str()?.toDoubleOrNull()?.toInt()
            if (archived == 0) return@mapNotNull null
            Programme(start, stop, b64(o["title"].str()).ifBlank { "Programme" }, b64(o["description"].str()).takeIf { it.isNotBlank() })
        }.sortedByDescending { it.start }
    }

    /** Catch-up / timeshift address: from [startMs] for [minutes], in the server's time zone (v0.6). */
    fun timeshiftUrl(cfg: ServerConfig, streamId: Int, startMs: Long, minutes: Int, zone: String?): String {
        val tz = runCatching { java.util.TimeZone.getTimeZone(zone ?: "Europe/London") }.getOrDefault(java.util.TimeZone.getTimeZone("Europe/London"))
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.UK).apply { timeZone = tz }
        return "${cfg.base}/timeshift/${Uri.encode(cfg.user)}/${Uri.encode(cfg.pass)}/${minutes.coerceAtLeast(1)}/${fmt.format(java.util.Date(startMs))}/$streamId.ts"
    }

    private fun b64(s: String?): String {
        if (s.isNullOrBlank()) return ""
        return runCatching { String(android.util.Base64.decode(s, android.util.Base64.DEFAULT), Charsets.UTF_8) }
            .getOrNull()?.takeIf { it.isNotBlank() && it.none { c -> c == '\uFFFD' } } ?: s
    }

    fun streamUrl(cfg: ServerConfig, streamId: Int): String =
        "${cfg.base}/live/${Uri.encode(cfg.user)}/${Uri.encode(cfg.pass)}/$streamId.ts"

    private fun apiUrl(cfg: ServerConfig, action: String?): HttpUrl {
        val b = "${cfg.base}/player_api.php".toHttpUrl().newBuilder()
            .addQueryParameter("username", cfg.user)
            .addQueryParameter("password", cfg.pass)
        if (action != null) b.addQueryParameter("action", action)
        return b.build()
    }

    private suspend fun get(url: HttpUrl): JsonElement = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", "TerryTV/0.1").build()
        try {
            client.newCall(request).execute().use { resp ->
                when {
                    resp.code == 401 || resp.code == 403 -> throw IOException("Wrong username or XC password")
                    !resp.isSuccessful -> throw IOException("Server answered HTTP ${resp.code}")
                }
                val body = resp.body?.string() ?: throw IOException("Empty answer from server")
                json.parseToJsonElement(body)
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            // Never include the URL: it contains the XC password.
            throw IOException("Could not read the server's answer")
        }
    }
}

private const val NOT_A_LIST = "The server's answer was not a complete list"
private const val ANSWER_SECS = 3L

/** Xtream servers send numbers as numbers or strings; read both. */
private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull

/** backdrop_path is a list on most servers and a plain string on some. */
private fun JsonElement?.firstString(): String? = when (this) {
    is JsonArray -> firstOrNull().str()
    else -> str()
}?.takeIf { it.isNotBlank() }

// Only the fields TerryTV uses are read; everything else in each entry is skipped.
// Fields are kept as JSON values because servers mix numbers, strings and nulls.

@Serializable
private class CategoryDto(
    val category_id: JsonElement? = null,
    val category_name: JsonElement? = null,
) {
    fun toCategory(): Category? {
        val id = category_id.str() ?: return null
        return Category(id, category_name.str()?.trim().orEmpty().ifEmpty { "Category $id" })
    }
}

@Serializable
private class VodDto(
    val stream_id: JsonElement? = null,
    val name: JsonElement? = null,
    val stream_icon: JsonElement? = null,
    val category_id: JsonElement? = null,
    val rating: JsonElement? = null,
    val year: JsonElement? = null,
    val container_extension: JsonElement? = null,
    val added: JsonElement? = null,
)

@Serializable
private class SeriesDto(
    val series_id: JsonElement? = null,
    val name: JsonElement? = null,
    val cover: JsonElement? = null,
    val plot: JsonElement? = null,
    val rating: JsonElement? = null,
    val year: JsonElement? = null,
    val releaseDate: JsonElement? = null,
    val releasedate: JsonElement? = null,
    val category_id: JsonElement? = null,
    val last_modified: JsonElement? = null,
)
