package uk.terry.terrytv.data

import kotlinx.serialization.Serializable

/** Connection to the Dispatcharr Xtream Codes output. The provider is never configured in the app. */
data class ServerConfig(
    val server: String,
    val user: String,
    val pass: String,
) {
    /** Server address without a trailing slash, with http:// added if it was left off. */
    val base: String
        get() {
            val s = server.trim().trimEnd('/')
            return if (s.startsWith("http://") || s.startsWith("https://")) s else "http://$s"
        }

    val isComplete: Boolean
        get() = server.isNotBlank() && user.isNotBlank() && pass.isNotBlank()
}

@Serializable
data class Category(
    val id: String,
    val name: String,
)

@Serializable
data class Channel(
    /** Xtream stream_id, used to build the playback URL. */
    val id: Int,
    /** Channel number from Dispatcharr. */
    val num: Int,
    /** Name exactly as Dispatcharr sends it, kept for matching. */
    val rawName: String,
    /** Cleaned name for display. */
    val name: String,
    val categoryId: String,
    val logo: String? = null,
    val epgId: String? = null,
    /** Quality tag taken from the provider name, shown as a badge: 4K, FHD, HD or SD. */
    val quality: String? = null,
    /** Days of catch-up the provider keeps for this channel; 0 = none (v0.6). */
    val archiveDays: Int = 0,
)

/** What is stored on the device so the app can open instantly without a refresh. */
@Serializable
data class ChannelCache(
    val savedAt: Long,
    val categories: List<Category>,
    val channels: List<Channel>,
)

/** A category as the rail shows it. */
data class CategoryRow(
    val id: String,
    val name: String,
    val count: Int,
)

data class AccountStatus(
    val ok: Boolean,
    val message: String,
)

/** One programme from the guide. Times are epoch milliseconds. */
@Serializable
data class Programme(
    val start: Long,
    val stop: Long,
    val title: String,
    val desc: String? = null,
    val icon: String? = null,
    /** Episode title, from the guide's sub-title (v0.5.4). */
    val subtitle: String? = null,
    /** "S2 E4" style episode number when the guide has one (v0.5.4). */
    val episode: String? = null,
)

/** Guide kept on the device, keyed by Xtream stream id. */
@Serializable
data class GuideCache(
    val savedAt: Long,
    val byChannel: Map<Int, List<Programme>>,
)

/** Stable key for a channel that survives Dispatcharr rebuilding its stream ids (spec F3). */
val Channel.key: String get() = "$num|$rawName"

/** Preferred tracks for a channel; null means the stream's default (audio) or off (subtitles). */
data class TrackPref(
    val audio: String? = null,
    val text: String? = null,
)

/** A programme the user asked to be reminded about (spec G3). */
data class Reminder(
    val streamId: Int,
    val start: Long,
    val title: String,
    val channelName: String,
)

/** Higher is better: used to pick the best of duplicate channels. */
val Channel.qualityRank: Int
    get() = when (quality) {
        "4K" -> 4
        "FHD" -> 3
        "HD" -> 2
        "SD" -> 1
        else -> 0
    }

/** Feed this version comes from, such as "Virgin Media"; null for the main feed (FB2). */
val Channel.source: String? get() = NameCleaner.source(rawName)

/** How a version is named in the player menu and remembered as a choice: "HD", "HD Virgin Media". */
val Channel.versionLabel: String get() = listOfNotNull(quality, source).joinToString(" ").ifEmpty { rawName }
