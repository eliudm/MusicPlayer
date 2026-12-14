package com.example.musicplayer.presentation.soundeffects

import androidx.lifecycle.ViewModel
import com.example.musicplayer.service.EqualizerManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

@HiltViewModel
class SoundEffectViewModel @Inject constructor(
    val equalizerManager: EqualizerManager
) : ViewModel() {

    data class State(
        val currentEffectName: String = "Normal",
        val effectEnabled: Boolean = true
    )

    private val _state = MutableStateFlow(
        State(
            currentEffectName = equalizerManager.getCurrentSoundEffectName(),
            effectEnabled = equalizerManager.isEnabled()
        )
    )
    val state: StateFlow<State> = _state.asStateFlow()

    fun applyEffect(preset: EqualizerManager.SoundEffectPreset) {
        equalizerManager.applySoundEffect(preset)
        _state.update { it.copy(currentEffectName = preset.name) }
    }

    fun toggleEnabled(enabled: Boolean) {
        equalizerManager.setEnabled(enabled)
        _state.update { it.copy(effectEnabled = enabled) }
    }
}