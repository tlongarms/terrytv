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
