package uk.terry.terrytv.data

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Sound formats (v0.7.2). Many UK channels send MP2 sound, which Android devices need not be able
 * to decode; without a decoder the picture plays in silence with no error. TerryTV carries its own
 * decoder (FFmpeg), used for MP2 always and for anything else only when the TV has no way to play it.
 */
@OptIn(UnstableApi::class)
object Sound {
    fun renderers(context: Context): RenderersFactory =
        DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setMediaCodecSelector { mime, secure, tunneling ->
                if (mime == MimeTypes.AUDIO_MPEG_L2 && FfmpegLibrary.supportsFormat(mime)) emptyList()
                else MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            }

    /** For the stream info line: the sound format playing, or why there is none. Null before the stream is known. */
    fun describe(tracks: Tracks): String? {
        if (tracks.isEmpty) return null
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audio.isEmpty()) return "No sound in this stream"
        for (g in audio) for (i in 0 until g.length) if (g.isTrackSelected(i)) return "Sound " + nameOf(g.getTrackFormat(i))
        return "Sound " + nameOf(audio.first().getTrackFormat(0)) + " (can't be played)"
    }

    private fun nameOf(f: Format): String = when (val m = f.sampleMimeType) {
        MimeTypes.AUDIO_MPEG_L2 -> "MP2"
        MimeTypes.AUDIO_MPEG -> "MP3"
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_AC3 -> "Dolby Digital"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital Plus"
        null -> "unknown"
        else -> m.substringAfter('/').uppercase()
    }
}
