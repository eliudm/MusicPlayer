package com.example.musicplayer.service

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EqualizerManager @Inject constructor(
    player: ExoPlayer,
    @ApplicationContext private val context: Context,
    private val sevenBandEq: SevenBandEqProcessor
) {
    private val prefs = context.getSharedPreferences("eq_settings", Context.MODE_PRIVATE)

    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var presetReverb: PresetReverb? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    val bandCount: Int = SevenBandEqProcessor.BAND_COUNT

    // ── EQ Presets ────────────────────────────────────────────────────────────
    // Gains in dB for 7 bands: 60Hz, 170Hz, 310Hz, 600Hz, 1kHz, 3kHz, 6kHz

    data class EqPreset(val name: String, val bands: FloatArray)

    val eqPresets = listOf(
        EqPreset("Normal",     floatArrayOf( 0f,  0f,  0f,  0f,  0f,  0f,  0f)),
        EqPreset("Pop",        floatArrayOf( 1f,  2f,  2f,  0f, -1f,  1f,  2f)),
        EqPreset("Rock",       floatArrayOf( 4f,  2f, -1f, -2f,  1f,  3f,  4f)),
        EqPreset("Jazz",       floatArrayOf( 2f,  1f,  0f, -1f, -1f,  2f,  3f)),
        EqPreset("Classical",  floatArrayOf( 3f,  2f,  0f,  0f,  0f,  2f,  3f)),
        EqPreset("Dance",      floatArrayOf( 4f,  3f,  2f,  0f, -1f,  2f,  3f)),
        EqPreset("Hip-Hop",    floatArrayOf( 4f,  3f,  1f, -1f, -2f,  2f,  2f)),
        EqPreset("Electronic", floatArrayOf( 3f,  2f,  0f, -2f,  0f,  3f,  4f)),
        EqPreset("Acoustic",   floatArrayOf( 2f,  1f,  2f,  2f,  1f,  1f,  2f)),
        EqPreset("Vocal",      floatArrayOf(-1f,  0f,  1f,  3f,  3f,  2f,  1f)),
    )

    // ── Other effects presets ─────────────────────────────────────────────────

    val reverbPresets: List<String> = listOf(
        "None", "Small Room", "Medium Room", "Large Room",
        "Medium Hall", "Large Hall", "Plate"
    )

    init {
        val sessionId = player.audioSessionId
        val enabled = prefs.getBoolean(KEY_ENABLED, true)
        runCatching { bassBoost        = BassBoost(0, sessionId).apply { this.enabled = enabled } }
        runCatching { virtualizer      = Virtualizer(0, sessionId).apply { this.enabled = enabled } }
        runCatching { presetReverb     = PresetReverb(0, sessionId).apply { this.enabled = enabled } }
        runCatching { loudnessEnhancer = LoudnessEnhancer(sessionId).apply { this.enabled = enabled } }
        loadSavedSoftwareBands(enabled)
        loadSavedExtras()
        loadSavedReverb()
        loadSavedLoudness()
    }

    // ── Software EQ band API ─────────────────────────────────────────────────

    fun getBandLevelRange(): Pair<Float, Float> =
        SevenBandEqProcessor.GAIN_MIN to SevenBandEqProcessor.GAIN_MAX

    fun getBandLevel(band: Int): Float = sevenBandEq.getBandGain(band)

    fun getBandFreqLabel(band: Int): String = SevenBandEqProcessor.LABELS.getOrElse(band) { "" }

    fun setBandLevel(band: Int, gainDb: Float) {
        sevenBandEq.setBandGain(band, gainDb)
        prefs.edit().putFloat("$KEY_SW_BAND$band", gainDb).apply()
    }

    fun applyPreset(index: Int) {
        val preset = eqPresets.getOrNull(index) ?: return
        preset.bands.forEachIndexed { band, gain ->
            sevenBandEq.setBandGain(band, gain)
            prefs.edit().putFloat("$KEY_SW_BAND$band", gain).apply()
        }
        prefs.edit().putInt(KEY_PRESET, index).apply()
    }

    // ── Hardware effects ─────────────────────────────────────────────────────

    fun getBassBoostStrength(): Short = bassBoost?.roundedStrength ?: 0
    fun getVirtualizerStrength(): Short = virtualizer?.roundedStrength ?: 0

    fun setBassBoostStrength(strength: Short) {
        bassBoost?.setStrength(strength)
        prefs.edit().putInt(KEY_BASS, strength.toInt()).apply()
    }

    fun setVirtualizerStrength(strength: Short) {
        virtualizer?.setStrength(strength)
        prefs.edit().putInt(KEY_VIRT, strength.toInt()).apply()
    }

    fun getReverbPreset(): Int = prefs.getInt(KEY_REVERB, PresetReverb.PRESET_NONE.toInt())

    fun setReverbPreset(preset: Int) {
        runCatching { presetReverb?.preset = preset.toShort() }
        prefs.edit().putInt(KEY_REVERB, preset).apply()
    }

    /** Target gain in millibels (100 mB = 1 dB). Range 0–1500 mB. */
    fun getLoudnessGainMb(): Int = prefs.getInt(KEY_LOUDNESS, 0)

    fun setLoudnessGainMb(gainMb: Int) {
        if (gainMb <= 0) {
            loudnessEnhancer?.enabled = false
        } else {
            runCatching {
                loudnessEnhancer?.enabled = true
                loudnessEnhancer?.setTargetGain(gainMb)
            }
        }
        prefs.edit().putInt(KEY_LOUDNESS, gainMb).apply()
    }

    /** Apply ReplayGain from track tags (call after each song transition). */
    fun applyReplayGain(gainDb: Float) {
        if (gainDb == 0f) return
        val gainMb = (gainDb * 100).toInt()
        runCatching {
            loudnessEnhancer?.enabled = true
            loudnessEnhancer?.setTargetGain(gainMb)
        }
    }

    // ── Global enable ─────────────────────────────────────────────────────────

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, true)

    fun setEnabled(enabled: Boolean) {
        if (enabled) {
            // Restore saved software EQ bands
            for (band in 0 until bandCount) {
                sevenBandEq.setBandGain(band, prefs.getFloat("$KEY_SW_BAND$band", 0f))
            }
        } else {
            // Zero out all bands (identity filter — no processing)
            sevenBandEq.applyBands(FloatArray(bandCount))
        }
        bassBoost?.enabled = enabled
        virtualizer?.enabled = enabled
        presetReverb?.enabled = enabled
        if (!enabled) loudnessEnhancer?.enabled = false
        else if (getLoudnessGainMb() > 0) loudnessEnhancer?.enabled = true
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getSavedPreset(): Int = prefs.getInt(KEY_PRESET, -1)

    // ── Sound Effect Presets ──────────────────────────────────────────────────

    data class SoundEffectPreset(
        val name: String,
        val bassBoost: Short,
        val virtualizer: Short,
        val reverbPreset: Int
    )

    val soundEffectPresets = listOf(
        SoundEffectPreset("Normal",          bassBoost = 0,    virtualizer = 0,    reverbPreset = 0),
        SoundEffectPreset("Deep Bass",       bassBoost = 1000, virtualizer = 0,    reverbPreset = 0),
        SoundEffectPreset("Bass Drop",       bassBoost = 1000, virtualizer = 300,  reverbPreset = 1),
        SoundEffectPreset("Electronic Tube", bassBoost = 700,  virtualizer = 400,  reverbPreset = 1),
        SoundEffectPreset("Night Drive",     bassBoost = 600,  virtualizer = 400,  reverbPreset = 2),
        SoundEffectPreset("3D Rotate",       bassBoost = 100,  virtualizer = 900,  reverbPreset = 2),
        SoundEffectPreset("Long Horizon",    bassBoost = 200,  virtualizer = 700,  reverbPreset = 5),
        SoundEffectPreset("Cathedral",       bassBoost = 100,  virtualizer = 800,  reverbPreset = 6),
        SoundEffectPreset("Deep Space",      bassBoost = 300,  virtualizer = 1000, reverbPreset = 5),
        SoundEffectPreset("Surround Sound",  bassBoost = 300,  virtualizer = 600,  reverbPreset = 5),
        SoundEffectPreset("Magic Sound",     bassBoost = 500,  virtualizer = 500,  reverbPreset = 3),
        SoundEffectPreset("Live Treble",     bassBoost = 0,    virtualizer = 200,  reverbPreset = 6),
        SoundEffectPreset("Tone Low",        bassBoost = 900,  virtualizer = 0,    reverbPreset = 0),
    )

    fun applySoundEffect(preset: SoundEffectPreset) {
        setBassBoostStrength(preset.bassBoost)
        setVirtualizerStrength(preset.virtualizer)
        setReverbPreset(preset.reverbPreset)
        prefs.edit().putString(KEY_SOUND_EFFECT, preset.name).apply()
    }

    fun getCurrentSoundEffectName(): String =
        prefs.getString(KEY_SOUND_EFFECT, "Normal") ?: "Normal"

    // ── Transition effects (temporary — applied during crossfade, never persisted) ──────

    // Gains captured once at the start of a transition; all effects interpolate from here.
    private var transitionStartGains: FloatArray? = null
    private var savedReverbBeforeTransition: Int? = null

    /** Call once when a crossfade begins to snapshot the current active EQ state. */
    fun saveGainsForTransition() {
        transitionStartGains = FloatArray(SevenBandEqProcessor.BAND_COUNT) { sevenBandEq.getBandGain(it) }
    }

    /**
     * FILTER SWEEP — outgoing side (like VirtualDJ's LP filter knob).
     * LP cutoff sweeps 20 kHz → 150 Hz on a log curve, so the song progressively
     * loses all mids and highs until only bass drum remains.
     */
    fun applyTransitionFilter(progress: Float) {
        // Square-root warp: filter sweeps fast while volume is still high, making the effect audible
        val p = Math.sqrt(progress.toDouble())
        val lpCutoff = (20000.0 * Math.pow(150.0 / 20000.0, p)).toFloat()
        sevenBandEq.setLowPassCutoff(lpCutoff)
    }

    /**
     * BASS SWAP — outgoing side.
     * HP cutoff sweeps 20 Hz → 350 Hz, progressively removing the kick/bass from the
     * outgoing track so only one kick drum is heard at a time during the overlap.
     */
    fun applyBassSwap(progress: Float) {
        val hpCutoff = (20f + progress * (350f - 20f)).coerceIn(20f, 350f)
        sevenBandEq.setHighPassCutoff(hpCutoff)
    }

    /**
     * ECHO FADE — outgoing side.
     * Reverb room size grows Small → Large Hall as the song fades, AND an LP sweep
     * closes from 20 kHz → 500 Hz (the "distant room" sound).
     */
    fun applyEchoEffect(progress: Float) {
        if (savedReverbBeforeTransition == null) {
            savedReverbBeforeTransition = getReverbPreset()
        }
        val reverbPreset: Short = when {
            progress < 0.25f -> 1  // Small Room
            progress < 0.50f -> 2  // Medium Room
            progress < 0.75f -> 3  // Large Room
            else             -> 5  // Large Hall
        }
        runCatching { presetReverb?.enabled = true; presetReverb?.preset = reverbPreset }
        // LP closes to 500 Hz — sounds like the music is moving into another room
        val lpCutoff = (20000.0 * Math.pow(500.0 / 20000.0, progress.toDouble())).toFloat()
        sevenBandEq.setLowPassCutoff(lpCutoff)
    }

    /** Restore EQ and clear any LP/HP transition filters. */
    fun restoreTransitionFilter() {
        sevenBandEq.clearTransitionFilters()
        val start = transitionStartGains ?: return
        for (band in start.indices) sevenBandEq.setBandGain(band, start[band])
        transitionStartGains = null
    }

    /** Restore reverb and EQ after an echo transition. */
    fun endEchoTransition() {
        val saved = savedReverbBeforeTransition ?: return
        runCatching { presetReverb?.preset = saved.toShort() }
        if (saved == 0) runCatching { presetReverb?.enabled = false }
        savedReverbBeforeTransition = null
        restoreTransitionFilter()
    }

    /**
     * LONG HORIZON — outgoing side.
     * Plate reverb fires immediately (maximum tail), and LP closes
     * 20 kHz → 200 Hz — the song sounds like it's receding into the far distance.
     */
    fun applyLongHorizonEffect(progress: Float) {
        if (savedReverbBeforeTransition == null) {
            savedReverbBeforeTransition = getReverbPreset()
            runCatching { presetReverb?.enabled = true; presetReverb?.preset = 6 }  // Plate
        }
        val p = Math.sqrt(progress.toDouble())
        val lpCutoff = (20000.0 * Math.pow(200.0 / 20000.0, p)).toFloat()
        sevenBandEq.setLowPassCutoff(lpCutoff)
    }

    fun endLongHorizonTransition() = endEchoTransition()

    /**
     * RISER — outgoing side: same LP close as Filter Sweep (bass-only finish).
     */
    fun applyRiserOutgoing(progress: Float) {
        val p = Math.sqrt(progress.toDouble())
        val lpCutoff = (20000.0 * Math.pow(150.0 / 20000.0, p)).toFloat()
        sevenBandEq.setLowPassCutoff(lpCutoff)
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun loadSavedSoftwareBands(enabled: Boolean) {
        if (!enabled) return
        for (band in 0 until bandCount) {
            val saved = prefs.getFloat("$KEY_SW_BAND$band", 0f)
            if (saved != 0f) sevenBandEq.setBandGain(band, saved)
        }
    }

    private fun loadSavedExtras() {
        val bass = prefs.getInt(KEY_BASS, 0)
        val virt = prefs.getInt(KEY_VIRT, 0)
        if (bass > 0) bassBoost?.setStrength(bass.toShort())
        if (virt > 0) virtualizer?.setStrength(virt.toShort())
    }

    private fun loadSavedReverb() {
        val preset = prefs.getInt(KEY_REVERB, PresetReverb.PRESET_NONE.toInt())
        runCatching { presetReverb?.preset = preset.toShort() }
    }

    private fun loadSavedLoudness() {
        val gain = prefs.getInt(KEY_LOUDNESS, 0)
        if (gain > 0) runCatching {
            loudnessEnhancer?.enabled = true
            loudnessEnhancer?.setTargetGain(gain)
        }
    }

    companion object {
        private const val KEY_ENABLED     = "enabled"
        private const val KEY_SW_BAND     = "sw_band_"
        private const val KEY_BASS        = "bass_boost"
        private const val KEY_VIRT        = "virtualizer"
        private const val KEY_PRESET      = "preset"
        private const val KEY_REVERB      = "reverb_preset"
        private const val KEY_LOUDNESS    = "loudness_gain_mb"
        private const val KEY_SOUND_EFFECT = "sound_effect_name"
    }
}
