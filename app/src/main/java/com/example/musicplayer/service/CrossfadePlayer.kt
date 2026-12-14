package com.example.musicplayer.service

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.common.util.UnstableApi

/**
 * Secondary ExoPlayer used exclusively for crossfade overlap.
 * Does NOT request audio focus or show a notification — it just produces audio.
 * Must be created and accessed on the main thread.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class CrossfadePlayer(context: Context) {

    private val eqProcessor = SevenBandEqProcessor()

    val player: ExoPlayer

    init {
        val customSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(eqProcessor))
            .build()

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>
            ) {
                super.buildAudioRenderers(
                    context, extensionRendererMode, mediaCodecSelector,
                    enableDecoderFallback, customSink, eventHandler, eventListener, out
                )
            }
        }

        player = ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ false  // primary already holds focus
            )
            .setHandleAudioBecomingNoisy(false)
            .setSkipSilenceEnabled(false)
            .build()
    }

    // Gains captured from the primary player at crossfade start — reference for effect interpolation.
    private var savedGains: FloatArray? = null

    /**
     * Sync EQ gains from the primary player and save them as the reference for
     * incoming transition effects. Must be called before [preload].
     */
    fun syncEqFrom(equalizerManager: EqualizerManager) {
        val gains = FloatArray(SevenBandEqProcessor.BAND_COUNT) { band ->
            equalizerManager.getBandLevel(band)
        }
        savedGains = gains
        eqProcessor.applyBands(gains)
    }

    /**
     * FILTER SWEEP — incoming side (mirror of the outgoing LP sweep).
     * HP cutoff sweeps 15 kHz → 20 Hz on a log curve, so the incoming track
     * starts as thin/bright highs-only and opens to full spectrum.
     */
    fun applyIncomingFilterSweep(progress: Float) {
        val p = Math.sqrt(progress.toDouble())  // faster opening: new song audible sooner
        val hpCutoff = (15000.0 * Math.pow(20.0 / 15000.0, p)).toFloat()
        eqProcessor.setHighPassCutoff(hpCutoff)
    }

    /**
     * BASS SWAP — incoming side.
     * HP starts at 350 Hz and sweeps to 20 Hz, so bass enters the mix gradually
     * as the outgoing track loses its bass (preventing double-kick).
     */
    fun applyIncomingBassSwap(progress: Float) {
        val hpCutoff = (350f - progress * (350f - 20f)).coerceIn(20f, 350f)
        eqProcessor.setHighPassCutoff(hpCutoff)
    }

    /**
     * LONG HORIZON — incoming side.
     * HP sweeps 10 kHz → 20 Hz: the new song arrives as pure shimmer/air
     * and slowly fills down to full spectrum, matching the outgoing track
     * which is receding into a plate-reverb horizon.
     */
    fun applyIncomingLongHorizon(progress: Float) {
        val p = Math.sqrt(progress.toDouble())
        val hpCutoff = (10000.0 * Math.pow(20.0 / 10000.0, p)).toFloat()
        eqProcessor.setHighPassCutoff(hpCutoff)
    }

    fun applyIncomingRiser(progress: Float) {
        val p = Math.sqrt(progress.toDouble())
        val hpCutoff = (5000.0 * Math.pow(20.0 / 5000.0, p)).toFloat()
        eqProcessor.setHighPassCutoff(hpCutoff)
    }

    /** Restore EQ and clear any transition filters. */
    fun restoreEq() {
        eqProcessor.clearTransitionFilters()
        savedGains?.let { eqProcessor.applyBands(it) }
    }

    /**
     * Load [uri] and buffer it. Volume is set to 0 — caller controls volume.
     * Safe to call even if already loaded (stops and replaces).
     */
    fun preload(uri: Uri) {
        player.stop()
        player.clearMediaItems()
        player.setMediaItem(MediaItem.fromUri(uri))
        player.volume = 0f
        player.prepare()
    }

    fun stopAndReset() {
        player.stop()
        player.clearMediaItems()
        player.volume = 0f
    }

    fun release() {
        player.release()
    }
}
