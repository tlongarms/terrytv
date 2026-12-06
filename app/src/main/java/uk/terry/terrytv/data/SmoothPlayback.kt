package uk.terry.terrytv.data

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Smooth playback (v0.4.1), switched on per channel from the player menu. Off means the
 * player is built exactly as before. On means:
 * - playback starts only once [seconds] of the stream are held in hand, so short provider
 *   or Wi-Fi hiccups are absorbed by the cushion instead of freezing the picture;
 * - a dropped or stalled connection is reopened quietly underneath the player, while the
 *   cushion keeps the picture going.
 */
object SmoothPlayback {
    /** Choices offered in the player menu, in seconds; 0 is off. */
    val CHOICES = listOf(0, 5, 10, 20, 30)

    /** Drops recovered on the current channel, for the stream info line. */
    val recovered = AtomicInteger(0)

    @OptIn(UnstableApi::class)
    fun buildPlayer(context: Context, seconds: Int): ExoPlayer {
        val builder = ExoPlayer.Builder(context)
        if (seconds > 0) {
            val cushion = seconds * 1000
            builder.setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(cushion + 15_000, cushion + 45_000, cushion, cushion)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build(),
            )
            val http = DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(5_000)
                .setReadTimeoutMs(5_000) // a stalled connection is noticed in 5 s, not 8
                .setAllowCrossProtocolRedirects(true)
                .setUserAgent("TerryTV/0.4")
            builder.setMediaSourceFactory(DefaultMediaSourceFactory(ReconnectingDataSource.Factory(http, (seconds * 1000L).coerceAtLeast(10_000L) + 10_000L)))
        }
        return builder.build().apply { playWhenReady = true }
    }
}

/**
 * Wraps the HTTP source for a live stream. A live stream should never end, so an error or an
 * end of input reopens the same address and carries on feeding bytes; the TS reader picks the
 * stream up again at the next packet. Gives up after [maxGapMs] of failing, and the player's
 * normal reconnect and quality fallback take over.
 */
@OptIn(UnstableApi::class)
class ReconnectingDataSource(
    private val upstream: DataSource,
    private val maxGapMs: Long,
) : DataSource {
    private var spec: DataSpec? = null
    @Volatile private var closed = false

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        closed = false
        // Always from the live edge: a live stream cannot be resumed at a byte position.
        val live = dataSpec.buildUpon().setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build()
        spec = live
        upstream.open(live)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        var failingSince = 0L
        while (true) {
            try {
                val n = upstream.read(buffer, offset, length)
                if (n != C.RESULT_END_OF_INPUT) return n
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {
                // fall through to reconnect
            }
            if (closed || Thread.currentThread().isInterrupted) throw InterruptedIOException("Closed")
            val now = SystemClock.elapsedRealtime()
            if (failingSince == 0L) failingSince = now
            if (now - failingSince > maxGapMs) throw IOException("Stream lost")
            runCatching { upstream.close() }
            try {
                Thread.sleep(400)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Closed")
            }
            try {
                upstream.open(spec ?: throw IOException("Not open"))
                SmoothPlayback.recovered.incrementAndGet()
            } catch (e: IOException) {
                // try again on the next turn of the loop
            }
        }
    }

    override fun getUri() = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        closed = true
        upstream.close()
    }

    class Factory(private val upstream: DataSource.Factory, private val maxGapMs: Long) : DataSource.Factory {
        override fun createDataSource(): DataSource = ReconnectingDataSource(upstream.createDataSource(), maxGapMs)
    }
}
