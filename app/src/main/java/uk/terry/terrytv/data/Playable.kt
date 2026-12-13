package uk.terry.terrytv.data

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import java.util.concurrent.ConcurrentHashMap

/** What the provider says about a film or episode's picture (v0.7). */
data class VideoInfo(val codec: String?, val width: Int, val height: Int, val tenBit: Boolean) {
    val label: String get() = when {
        width >= 3000 || height >= 2000 -> "4K"
        width >= 1900 || height >= 1000 -> "1080p"
        width > 0 -> "${height}p"
        else -> ""
    } + (if (tenBit) " HDR/10-bit" else "") + (codec?.let { " ${it.uppercase()}" } ?: "")
}

/**
 * Whether this TV's own video chip can decode a format (v0.7), so a 4K or 10-bit title can be
 * flagged before pressing play instead of failing. Unknown formats count as playable.
 */
object Playable {
    private val cache = ConcurrentHashMap<String, Boolean>()

    private fun mime(codec: String?): String? = when (codec?.lowercase()?.replace(".", "")) {
        "hevc", "h265", "x265", "hvc1", "hev1" -> "video/hevc"
        "h264", "avc", "avc1", "x264" -> "video/avc"
        "av1", "av01" -> "video/av01"
        "vp9" -> "video/x-vnd.on2.vp9"
        "mpeg2video", "mpeg2" -> "video/mpeg2"
        else -> null
    }

    fun canPlay(v: VideoInfo?): Boolean {
        if (v == null) return true
        val type = mime(v.codec) ?: return true
        val key = "$type|${v.width}|${v.height}|${v.tenBit}"
        return cache.getOrPut(key) {
            runCatching {
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals(type, true) } }.any { info ->
                    val caps = info.getCapabilitiesForType(type)
                    val sizeOk = v.width <= 0 || v.height <= 0 || caps.videoCapabilities?.isSizeSupported(v.width, v.height) != false
                    val depthOk = !v.tenBit || type != "video/hevc" || caps.profileLevels.any {
                        it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 || it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
                    }
                    sizeOk && depthOk
                }
            }.getOrDefault(true)
        }
    }
}
