package com.example.musicplayer.presentation.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PitchSpeedSheet(
    onDismiss: () -> Unit,
    viewModel: PlayerViewModel
) {
    val state by viewModel.uiState.collectAsState()

    // Convert stored pitch multiplier back to semitones for the slider
    val currentSemitones = remember(state.playbackPitch) {
        ((ln(state.playbackPitch) / ln(2f)) * 12f)
    }
    var sliderSemitones by remember(currentSemitones) { mutableFloatStateOf(currentSemitones) }

    val speedOptions = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ── Title row ─────────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Pitch & Speed",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(
                    onClick = {
                        sliderSemitones = 0f
                        viewModel.onEvent(PlayerEvent.SetSpeed(1.0f))
                        viewModel.onEvent(PlayerEvent.SetPitch(1.0f))
                    }
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Reset all"
                    )
                }
            }

            // ── Speed section ─────────────────────────────────────────────────
            Text(
                text = "Speed",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(speedOptions) { speed ->
                    val selected = state.playbackSpeed == speed
                    val label = when (speed) {
                        0.5f -> "0.5x"
                        0.75f -> "0.75x"
                        1.0f -> "1.0x"
                        1.25f -> "1.25x"
                        1.5f -> "1.5x"
                        2.0f -> "2.0x"
                        else -> "${speed}x"
                    }
                    if (selected) {
                        FilledTonalButton(
                            onClick = { viewModel.onEvent(PlayerEvent.SetSpeed(speed)) }
                        ) {
                            Text(text = label)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { viewModel.onEvent(PlayerEvent.SetSpeed(speed)) }
                        ) {
                            Text(text = label)
                        }
                    }
                }
            }

            // ── Pitch section ─────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pitch",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val displaySemitones = sliderSemitones.roundToInt()
                    Text(
                        text = when {
                            displaySemitones > 0 -> "+$displaySemitones"
                            else -> "$displaySemitones"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
                IconButton(
                    onClick = {
                        sliderSemitones = 0f
                        viewModel.onEvent(PlayerEvent.SetPitch(1.0f))
                    }
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Reset pitch"
                    )
                }
            }

            Slider(
                value = sliderSemitones,
                onValueChange = { sliderSemitones = it },
                onValueChangeFinished = {
                    val pitchMultiplier = 2f.pow(sliderSemitones / 12f)
                    viewModel.onEvent(PlayerEvent.SetPitch(pitchMultiplier))
                },
                valueRange = -6f..6f,
                steps = 11,
                modifier = Modifier.fillMaxWidth()
            )

            // ── Done button ───────────────────────────────────────────────────
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Text(text = "Done")
            }
        }
    }
}