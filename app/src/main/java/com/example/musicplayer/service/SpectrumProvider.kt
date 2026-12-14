package com.example.musicplayer.service

import android.media.audiofx.Visualizer
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

@Singleton
class SpectrumProvider @Inject constructor(player: ExoPlayer) {

    companion object {
        const val BAR_COUNT = 28
        private const val CAPTURE_SIZE = 1024
        // √(127²+127²) ≈ 179.6 — true max magnitude for a signed-byte FFT pair
        private const val MAX_MAGNITUDE = 180f
        // Boost factor: amplifies quiet signals so bars are more dynamic
        private const val GAIN = 2.2f
    }

    private val _bands = MutableStateFlow(FloatArray(BAR_COUNT))
    val bands: StateFlow<FloatArray> = _bands.asStateFlow()

    private val smoothed = FloatArray(BAR_COUNT)

    private val visualizer: Visualizer? = runCatching {
        Visualizer(player.audioSessionId).apply {
            captureSize = CAPTURE_SIZE
            setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer, bytes: ByteArray, rate: Int) = Unit
                    override fun onFftDataCapture(v: Visualizer, fft: ByteArray, rate: Int) {
                        processFft(fft)
                    }
                },
                Visualizer.getMaxCaptureRate(), // full rate ~20 captures/sec
                false,
                true
            )
            enabled = true
        }
    }.getOrNull()

    val isAvailable: Boolean get() = visualizer != null

    private fun processFft(fft: ByteArray) {
        // Android FFT layout: fft[0]=DC real, fft[1]=Nyquist real,
        // fft[2i], fft[2i+1] = re,im for bins 1..(N/2-1)
        val halfN = fft.size / 2
        if (halfN < 2) return

        // Step 1 – magnitude per bin (skip DC bin 0)
        val magnitudes = FloatArray(halfN)
        magnitudes[0] = 0f // ignore DC
        for (i in 1 until halfN) {
            val re = fft[2 * i].toFloat()
            val im = fft[2 * i + 1].toFloat()
            magnitudes[i] = sqrt(re * re + im * im)
        }

        // Step 2 – aggregate into BAR_COUNT perceptual (log) bands
        val logMin = ln(2.0)
        val logMax = ln(halfN.toDouble())
        val raw = FloatArray(BAR_COUNT)
        for (bar in 0 until BAR_COUNT) {
            val binStart = exp(logMin + bar * (logMax - logMin) / BAR_COUNT)
                .toInt().coerceIn(1, halfN - 1)
            val binEnd = exp(logMin + (bar + 1) * (logMax - logMin) / BAR_COUNT)
                .toInt().coerceIn(binStart, halfN - 1)
            var peak = 0f
            for (bin in binStart..binEnd) {
                if (magnitudes[bin] > peak) peak = magnitudes[bin]
            }
            // Apply gain boost then clamp — makes bars jump visibly with the music
            raw[bar] = ((peak / MAX_MAGNITUDE) * GAIN).coerceIn(0f, 1f)
        }

        // Step 3 – fast attack, snappy decay so bars track the song closely
        for (i in 0 until BAR_COUNT) {
            smoothed[i] = if (raw[i] > smoothed[i]) {
                raw[i] * 0.80f + smoothed[i] * 0.20f  // very fast rise
            } else {
                raw[i] * 0.35f + smoothed[i] * 0.65f  // snappy fall
            }
        }

        _bands.value = smoothed.copyOf()
    }

    fun release() {
        runCatching {
            visualizer?.enabled = false
            visualizer?.release()
        }
    }
}
