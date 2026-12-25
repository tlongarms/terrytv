package uk.terry.terrytv.data

/** What the provider says about a film or episode's picture. */
data class VideoInfo(val codec: String?, val width: Int, val height: Int, val tenBit: Boolean) {
    val label: String get() = when {
        width >= 3000 || height >= 2000 -> "4K"
        width >= 1900 || height >= 1000 -> "1080p"
        width > 0 -> "${height}p"
        else -> ""
    } + (if (tenBit) " HDR/10-bit" else "") + (codec?.let { " ${it.uppercase()}" } ?: "")
}
