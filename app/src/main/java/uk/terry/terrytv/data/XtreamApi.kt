package uk.terry.terrytv.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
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

    suspend fun categories(cfg: ServerConfig): List<Category> {
        val arr = get(apiUrl(cfg, "get_live_categories")) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["category_id"].str() ?: return@mapNotNull null
            Category(id = id, name = o["category_name"].str()?.trim().orEmpty().ifEmpty { "Category $id" })
        }
    }

    suspend fun channels(cfg: ServerConfig): List<Channel> {
        val arr = get(apiUrl(cfg, "get_live_streams")) as? JsonArray ?: return emptyList()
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

    /** Logo URLs may come back relative to the server; make them absolute. */
    fun absoluteUrl(cfg: ServerConfig, url: String?): String? = when {
        url.isNullOrBlank() -> null
        url.startsWith("http://") || url.startsWith("https://") -> url
        url.startsWith("/") -> cfg.base + url
        else -> "${cfg.base}/$url"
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

/** Xtream servers send numbers as numbers or strings; read both. */
private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
