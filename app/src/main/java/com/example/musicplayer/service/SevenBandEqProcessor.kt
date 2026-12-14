package com.example.musicplayer.service

import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Software 7-band graphic EQ implemented as a chain of biquad peaking filters.
 * Runs in ExoPlayer's audio pipeline before the DefaultAudioSink.
 */
@UnstableApi
class SevenBandEqProcessor : AudioProcessor {

    companion object {
        /** Center frequencies in Hz for each of the 7 bands. */
        val FREQUENCIES = floatArrayOf(60f, 170f, 310f, 600f, 1_000f, 3_000f, 6_000f)
        val LABELS = listOf("60Hz", "170Hz", "310Hz", "600Hz", "1kHz", "3kHz", "6kHz")
        const val BAND_COUNT = 7
        const val GAIN_MIN = -12f
        const val GAIN_MAX = 12f
        private const val Q_FACTOR = 1.4f   // Q for each peaking band
    }

    // Gains in dB — written from main thread, read from audio thread; volatile is sufficient
    @Volatile private var gains = FloatArray(BAND_COUNT)

    private var inputFormat = AudioFormat.NOT_SET
    private var outputBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false

    // Per-band per-channel biquad filters; rebuilt on configure() or coefficients update
    private var filters: Array<Array<BiquadFilter>>? = null

    @Volatile private var pendingCoeffUpdate = false

    // ── Transition LP / HP filter stage ──────────────────────────────────────
    // These sit AFTER the 7-band EQ and are only active during DJ transitions.
    // LP sweep: outgoing track closes from 20 kHz → 150 Hz (bass only).
    // HP sweep: incoming track opens from 15 kHz → 20 Hz (full spectrum).

    @Volatile private var lpCutoffHz: Float = 0f   // 0 = off
    @Volatile private var hpCutoffHz: Float = 0f   // 0 = off
    @Volatile private var pendingFilterUpdate = false
    private var lpFilters: Array<BiquadFilter>? = null
    private var hpFilters: Array<BiquadFilter>? = null

    fun setLowPassCutoff(hz: Float) {
        lpCutoffHz = hz.coerceIn(20f, 24000f)
        pendingFilterUpdate = true
    }

    fun setHighPassCutoff(hz: Float) {
        hpCutoffHz = hz.coerceIn(20f, 24000f)
        pendingFilterUpdate = true
    }

    fun clearTransitionFilters() {
        lpCutoffHz = 0f; hpCutoffHz = 0f
        lpFilters?.forEach { it.resetState() }; lpFilters = null
        hpFilters?.forEach { it.resetState() }; hpFilters = null
        pendingFilterUpdate = false
    }

    // ── AudioProcessor interface ─────────────────────────────────────────────

    override fun configure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != android.media.AudioFormat.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != android.media.AudioFormat.ENCODING_PCM_FLOAT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        inputFormat = inputAudioFormat
        rebuildFilters()
        return inputAudioFormat
    }

    override fun isActive(): Boolean = inputFormat != AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        applyPendingCoefficients()
        applyPendingTransitionFilters()
        val f = filters ?: return
        val channels = inputFormat.channelCount
        val is16bit = inputFormat.encoding == android.media.AudioFormat.ENCODING_PCM_16BIT
        val bytesPerSample = if (is16bit) 2 else 4
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val frameCount = remaining / (bytesPerSample * channels)
        val lp = lpFilters
        val hp = hpFilters

        val output = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder())
        repeat(frameCount) {
            repeat(channels) { ch ->
                var sample = if (is16bit) {
                    inputBuffer.short.toFloat() / 32768f
                } else {
                    inputBuffer.float
                }
                // 7-band peaking EQ
                for (band in 0 until BAND_COUNT) {
                    sample = f[band][ch].process(sample)
                }
                // LP transition filter (outgoing: closes to bass)
                lp?.getOrNull(ch)?.let { sample = it.process(sample) }
                // HP transition filter (incoming: opens from treble)
                hp?.getOrNull(ch)?.let { sample = it.process(sample) }

                sample = sample.coerceIn(-1f, 1f)
                if (is16bit) output.putShort((sample * 32767f).toInt().toShort())
                else output.putFloat(sample)
            }
        }
        output.flip()
        outputBuffer = output
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer === AudioProcessor.EMPTY_BUFFER

    override fun queueEndOfStream() { inputEnded = true }

    override fun flush() {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        filters?.forEach { chArray -> chArray.forEach { it.resetState() } }
        lpFilters?.forEach { it.resetState() }
        hpFilters?.forEach { it.resetState() }
    }

    override fun reset() {
        flush()
        inputFormat = AudioFormat.NOT_SET
        filters = null
        clearTransitionFilters()
    }

    // ── Public control API ───────────────────────────────────────────────────

    fun setBandGain(band: Int, gainDb: Float) {
        if (band !in 0 until BAND_COUNT) return
        gains[band] = gainDb.coerceIn(GAIN_MIN, GAIN_MAX)
        pendingCoeffUpdate = true
    }

    fun getBandGain(band: Int): Float = gains.getOrElse(band) { 0f }

    fun applyBands(newGains: FloatArray) {
        require(newGains.size == BAND_COUNT)
        gains = newGains.copyOf()
        pendingCoeffUpdate = true
    }

    // ── Internal helpers ─────────────────────────────────────────────────────

    private fun rebuildFilters() {
        val sampleRate = inputFormat.sampleRate.toFloat()
        val channels = inputFormat.channelCount
        filters = Array(BAND_COUNT) { band ->
            Array(channels) {
                BiquadFilter().also { it.update(FREQUENCIES[band], gains[band], Q_FACTOR, sampleRate) }
            }
        }
        pendingCoeffUpdate = false
    }

    private fun applyPendingCoefficients() {
        if (!pendingCoeffUpdate) return
        val sampleRate = inputFormat.sampleRate.toFloat()
        filters?.forEachIndexed { band, chArray ->
            chArray.forEach { it.update(FREQUENCIES[band], gains[band], Q_FACTOR, sampleRate) }
        }
        pendingCoeffUpdate = false
    }

    private fun applyPendingTransitionFilters() {
        if (!pendingFilterUpdate) return
        val sampleRate = inputFormat.sampleRate.toFloat()
        val channels = inputFormat.channelCount
        if (lpCutoffHz > 0f) {
            if (lpFilters == null || lpFilters!!.size != channels)
                lpFilters = Array(channels) { BiquadFilter() }
            lpFilters!!.forEach { it.updateLP(lpCutoffHz, 0.707f, sampleRate) }
        } else {
            lpFilters = null
        }
        if (hpCutoffHz > 0f) {
            if (hpFilters == null || hpFilters!!.size != channels)
                hpFilters = Array(channels) { BiquadFilter() }
            hpFilters!!.forEach { it.updateHP(hpCutoffHz, 0.707f, sampleRate) }
        } else {
            hpFilters = null
        }
        pendingFilterUpdate = false
    }
}

/**
 * Second-order biquad filter — Direct Form II Transposed.
 * Supports peaking EQ, 2nd-order Butterworth LP, and 2nd-order Butterworth HP modes.
 * Coefficients from the Audio EQ Cookbook (Robert Bristow-Johnson).
 */
private class BiquadFilter {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0
    private var a1 = 0.0; private var a2 = 0.0
    private var s1 = 0.0; private var s2 = 0.0

    // Peaking EQ
    fun update(fc: Float, gainDb: Float, Q: Float, sampleRate: Float) {
        if (gainDb == 0f) { b0=1.0; b1=0.0; b2=0.0; a1=0.0; a2=0.0; return }
        val A = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * fc / sampleRate
        val cosW0 = cos(w0); val alpha = sin(w0) / (2.0 * Q)
        val a0inv = 1.0 / (1.0 + alpha / A)
        b0 = (1.0 + alpha * A) * a0inv;  b1 = (-2.0 * cosW0) * a0inv
        b2 = (1.0 - alpha * A) * a0inv;  a1 = b1;  a2 = (1.0 - alpha / A) * a0inv
    }

    // 2nd-order Butterworth low-pass: passes frequencies below fc
    fun updateLP(fc: Float, Q: Float, sampleRate: Float) {
        val w0 = 2.0 * PI * fc / sampleRate
        val cosW0 = cos(w0); val alpha = sin(w0) / (2.0 * Q)
        val a0inv = 1.0 / (1.0 + alpha)
        b0 = (1.0 - cosW0) / 2.0 * a0inv;  b1 = (1.0 - cosW0) * a0inv
        b2 = b0;  a1 = -2.0 * cosW0 * a0inv;  a2 = (1.0 - alpha) * a0inv
    }

    // 2nd-order Butterworth high-pass: passes frequencies above fc
    fun updateHP(fc: Float, Q: Float, sampleRate: Float) {
        val w0 = 2.0 * PI * fc / sampleRate
        val cosW0 = cos(w0); val alpha = sin(w0) / (2.0 * Q)
        val a0inv = 1.0 / (1.0 + alpha)
        b0 = (1.0 + cosW0) / 2.0 * a0inv;  b1 = -(1.0 + cosW0) * a0inv
        b2 = b0;  a1 = -2.0 * cosW0 * a0inv;  a2 = (1.0 - alpha) * a0inv
    }

    fun process(x: Float): Float {
        val xd = x.toDouble()
        val y = b0 * xd + s1
        s1 = b1 * xd - a1 * y + s2
        s2 = b2 * xd - a2 * y
        return y.toFloat()
    }

    fun resetState() { s1 = 0.0; s2 = 0.0 }
}
