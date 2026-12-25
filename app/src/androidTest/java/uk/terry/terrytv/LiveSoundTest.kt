package uk.terry.terrytv

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AssetDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uk.terry.terrytv.data.SmoothPlayback

/**
 * Plays a few seconds of a TV stream with each sound format through the live TV player and checks
 * that sound really comes out. The picture plays either way, so nothing else notices when it doesn't.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class LiveSoundTest {
    @Test fun aac() = hasSound("aac.ts")

    @Test fun mp2() = hasSound("mp2.ts")

    @Test fun ac3() = hasSound("ac3.ts")

    @Test fun eac3() = hasSound("eac3.ts")

    private fun hasSound(asset: String) {
        val inst = InstrumentationRegistry.getInstrumentation()
        fun <T> onMain(block: () -> T): T {
            var out: Result<T>? = null
            inst.runOnMainSync { out = runCatching(block) }
            return out!!.getOrThrow()
        }
        val player = onMain {
            SmoothPlayback.buildPlayer(inst.targetContext, 0).apply {
                setMediaSource(
                    ProgressiveMediaSource.Factory(DataSource.Factory { AssetDataSource(inst.context) })
                        .createMediaSource(MediaItem.fromUri("asset:///$asset")),
                )
                prepare()
            }
        }
        try {
            var played = 0
            var state = ""
            var over = false
            val end = System.currentTimeMillis() + 60_000
            while (played < 20 && !over && System.currentTimeMillis() < end) {
                Thread.sleep(250)
                onMain {
                    played = player.audioDecoderCounters?.renderedOutputBufferCount ?: 0
                    over = player.playbackState == Player.STATE_ENDED || player.playerError != null
                    val audio = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                    state = "audio tracks ${audio.map { it.getTrackFormat(0).sampleMimeType + " supported=" + it.isTrackSupported(0) }}, " +
                        "error ${player.playerError}, position ${player.currentPosition}"
                }
            }
            assertTrue("No sound from $asset: $state", played >= 20)
        } finally {
            onMain { player.release() }
        }
    }
}
