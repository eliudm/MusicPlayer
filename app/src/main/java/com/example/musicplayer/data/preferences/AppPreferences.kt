package com.example.musicplayer.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.musicplayer.domain.model.AutoDjMode
import com.example.musicplayer.domain.model.DjTransitionEffect
import com.example.musicplayer.domain.model.GestureAction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "app_prefs")

@Singleton
class AppPreferences @Inject constructor(@ApplicationContext private val context: Context) {

    private val KEY_THEME = stringPreferencesKey("theme_mode")
    private val KEY_PAUSE_ON_DETACH = booleanPreferencesKey("pause_on_detach")
    private val KEY_COLOR_THEME = stringPreferencesKey("color_theme")
    private val KEY_SKIN = stringPreferencesKey("skin_id")
    private val KEY_MIN_DURATION_SEC = androidx.datastore.preferences.core.intPreferencesKey("min_duration_sec")
    private val KEY_MIN_SIZE_KB = androidx.datastore.preferences.core.intPreferencesKey("min_size_kb")

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        when (prefs[KEY_THEME]) {
            "LIGHT" -> ThemeMode.LIGHT
            "DARK" -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
    }

    val pauseOnDetach: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_PAUSE_ON_DETACH] ?: false
    }

    val colorThemeId: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_COLOR_THEME] ?: "vinyl_warm"
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[KEY_THEME] = mode.name }
    }

    suspend fun setPauseOnDetach(enabled: Boolean) {
        context.dataStore.edit { it[KEY_PAUSE_ON_DETACH] = enabled }
    }

    val skinId: Flow<String> = context.dataStore.data.map { it[KEY_SKIN] ?: "vinyl" }

    suspend fun setSkinId(id: String) {
        context.dataStore.edit { it[KEY_SKIN] = id }
    }

    /** Minimum track duration in seconds (default 30 s). */
    val minDurationSec: Flow<Int> = context.dataStore.data.map { it[KEY_MIN_DURATION_SEC] ?: 30 }

    /** Minimum file size in kilobytes (default 100 KB). */
    val minSizeKb: Flow<Int> = context.dataStore.data.map { it[KEY_MIN_SIZE_KB] ?: 100 }

    suspend fun setColorThemeId(id: String) {
        context.dataStore.edit { it[KEY_COLOR_THEME] = id }
    }

    suspend fun setMinDurationSec(seconds: Int) {
        context.dataStore.edit { it[KEY_MIN_DURATION_SEC] = seconds }
    }

    suspend fun setMinSizeKb(kb: Int) {
        context.dataStore.edit { it[KEY_MIN_SIZE_KB] = kb }
    }

    // ── Gesture preferences ───────────────────────────────────────────────────

    private val KEY_GESTURE_SWIPE = booleanPreferencesKey("gesture_swipe_enabled")
    private val KEY_GESTURE_PINCH = booleanPreferencesKey("gesture_pinch_enabled")
    private val KEY_SWIPE_UP = stringPreferencesKey("swipe_up_action")
    private val KEY_SWIPE_DOWN = stringPreferencesKey("swipe_down_action")

    val gestureSwipeEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_GESTURE_SWIPE] ?: true }

    val gesturePinchEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_GESTURE_PINCH] ?: true }

    val swipeUpAction: Flow<GestureAction> = context.dataStore.data.map { prefs ->
        prefs[KEY_SWIPE_UP]?.let { runCatching { GestureAction.valueOf(it) }.getOrNull() }
            ?: GestureAction.TOGGLE_LYRICS
    }

    val swipeDownAction: Flow<GestureAction> = context.dataStore.data.map { prefs ->
        prefs[KEY_SWIPE_DOWN]?.let { runCatching { GestureAction.valueOf(it) }.getOrNull() }
            ?: GestureAction.NONE
    }

    suspend fun setGestureSwipeEnabled(enabled: Boolean) =
        context.dataStore.edit { it[KEY_GESTURE_SWIPE] = enabled }

    suspend fun setGesturePinchEnabled(enabled: Boolean) =
        context.dataStore.edit { it[KEY_GESTURE_PINCH] = enabled }

    suspend fun setSwipeUpAction(action: GestureAction) =
        context.dataStore.edit { it[KEY_SWIPE_UP] = action.name }

    suspend fun setSwipeDownAction(action: GestureAction) =
        context.dataStore.edit { it[KEY_SWIPE_DOWN] = action.name }

    // ── Crossfade preferences ─────────────────────────────────────────────────

    private val KEY_CROSSFADE_ENABLED = booleanPreferencesKey("crossfade_enabled")
    private val KEY_CROSSFADE_DURATION = floatPreferencesKey("crossfade_duration_sec")

    val crossfadeEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_CROSSFADE_ENABLED] ?: false }

    val crossfadeDuration: Flow<Float> =
        context.dataStore.data.map { it[KEY_CROSSFADE_DURATION] ?: 3f }

    suspend fun setCrossfadeEnabled(enabled: Boolean) =
        context.dataStore.edit { it[KEY_CROSSFADE_ENABLED] = enabled }

    suspend fun setCrossfadeDuration(seconds: Float) =
        context.dataStore.edit { it[KEY_CROSSFADE_DURATION] = seconds }

    // ── Auto-DJ ───────────────────────────────────────────────────────────────

    private val KEY_AUTO_DJ = booleanPreferencesKey("auto_dj_enabled")
    private val KEY_AUTO_DJ_MODE = stringPreferencesKey("auto_dj_mode")
    private val KEY_AUTO_DJ_DEPTH = androidx.datastore.preferences.core.intPreferencesKey("auto_dj_queue_depth")

    val autoDjEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_AUTO_DJ] ?: false }

    val autoDjMode: Flow<AutoDjMode> = context.dataStore.data.map { prefs ->
        prefs[KEY_AUTO_DJ_MODE]?.let { runCatching { AutoDjMode.valueOf(it) }.getOrNull() }
            ?: AutoDjMode.SIMILAR
    }

    val autoDjQueueDepth: Flow<Int> = context.dataStore.data.map { it[KEY_AUTO_DJ_DEPTH] ?: 5 }

    suspend fun setAutoDjEnabled(enabled: Boolean) =
        context.dataStore.edit { it[KEY_AUTO_DJ] = enabled }

    suspend fun setAutoDjMode(mode: AutoDjMode) =
        context.dataStore.edit { it[KEY_AUTO_DJ_MODE] = mode.name }

    suspend fun setAutoDjQueueDepth(depth: Int) =
        context.dataStore.edit { it[KEY_AUTO_DJ_DEPTH] = depth }

    private val KEY_DJ_TRANSITION = stringPreferencesKey("dj_transition_effect")

    val djTransitionEffect: Flow<DjTransitionEffect> = context.dataStore.data.map { prefs ->
        prefs[KEY_DJ_TRANSITION]?.let { runCatching { DjTransitionEffect.valueOf(it) }.getOrNull() }
            ?: DjTransitionEffect.NONE
    }

    suspend fun setDjTransitionEffect(effect: DjTransitionEffect) =
        context.dataStore.edit { it[KEY_DJ_TRANSITION] = effect.name }

    // ── Shuffle ───────────────────────────────────────────────────────────────

    private val KEY_SHUFFLE = booleanPreferencesKey("shuffle_enabled")

    val shuffleEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_SHUFFLE] ?: false }

    suspend fun setShuffleEnabled(enabled: Boolean) =
        context.dataStore.edit { it[KEY_SHUFFLE] = enabled }

    // ── Last session ──────────────────────────────────────────────────────────

    private val KEY_LAST_SONG_ID = androidx.datastore.preferences.core.longPreferencesKey("last_song_id")
    private val KEY_LAST_POSITION_MS = androidx.datastore.preferences.core.longPreferencesKey("last_position_ms")

    val lastSongId: Flow<Long> = context.dataStore.data.map { it[KEY_LAST_SONG_ID] ?: -1L }
    val lastPositionMs: Flow<Long> = context.dataStore.data.map { it[KEY_LAST_POSITION_MS] ?: 0L }

    suspend fun saveLastSongId(id: Long) = context.dataStore.edit { it[KEY_LAST_SONG_ID] = id }
    suspend fun saveLastPositionMs(ms: Long) = context.dataStore.edit { it[KEY_LAST_POSITION_MS] = ms }

    // ── Playback speed / pitch ────────────────────────────────────────────────

    private val KEY_PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
    private val KEY_PLAYBACK_PITCH = floatPreferencesKey("playback_pitch")

    val playbackSpeed: Flow<Float> = context.dataStore.data.map { it[KEY_PLAYBACK_SPEED] ?: 1.0f }
    val playbackPitch: Flow<Float> = context.dataStore.data.map { it[KEY_PLAYBACK_PITCH] ?: 1.0f }

    suspend fun setPlaybackSpeed(speed: Float) = context.dataStore.edit { it[KEY_PLAYBACK_SPEED] = speed }
    suspend fun setPlaybackPitch(pitch: Float) = context.dataStore.edit { it[KEY_PLAYBACK_PITCH] = pitch }
}
