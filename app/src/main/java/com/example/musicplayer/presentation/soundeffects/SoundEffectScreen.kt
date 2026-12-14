package com.example.musicplayer.presentation.soundeffects

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.musicplayer.service.EqualizerManager
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundEffectScreen(
    onNavigateBack: () -> Unit,
    viewModel: SoundEffectViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val presets = viewModel.equalizerManager.soundEffectPresets

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sound Effects") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Animated waveform header
            item {
                Spacer(modifier = Modifier.height(8.dp))
                WaveformHeader(
                    title = "Sound Effect",
                    isActive = state.effectEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp)
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            // Currently using card with toggle
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Sound Effects",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (state.effectEnabled) "On" else "Off",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                                Switch(
                                    checked = state.effectEnabled,
                                    onCheckedChange = { viewModel.toggleEnabled(it) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Currently using:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                        Text(
                            text = state.currentEffectName,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            // Section header
            item {
                Text(
                    text = "Sound Effect",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            // Preset list
            items(presets) { preset ->
                SoundEffectPresetItem(
                    preset = preset,
                    isActive = preset.name == state.currentEffectName && state.effectEnabled,
                    onUseClick = {
                        viewModel.applyEffect(preset)
                        if (!state.effectEnabled) {
                            viewModel.toggleEnabled(true)
                        }
                    }
                )
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SoundEffectPresetItem(
    preset: EqualizerManager.SoundEffectPreset,
    isActive: Boolean,
    onUseClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive)
                MaterialTheme.colorScheme.secondaryContainer
            else
                MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isActive) 4.dp else 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Audiotrack,
                    contentDescription = null,
                    tint = if (isActive)
                        MaterialTheme.colorScheme.secondary
                    else
                        MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = preset.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isActive)
                            MaterialTheme.colorScheme.onSecondaryContainer
                        else
                            MaterialTheme.colorScheme.onSurface
                    )
                    if (preset.bassBoost > 0 || preset.virtualizer > 0) {
                        val tags = buildList {
                            if (preset.bassBoost > 0) add("Bass")
                            if (preset.virtualizer > 0) add("Surround")
                            if (preset.reverbPreset > 0) add("Reverb")
                        }.joinToString(" · ")
                        Text(
                            text = tags,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isActive)
                                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                            else
                                MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (isActive) {
                Button(onClick = onUseClick) {
                    Text("USE")
                }
            } else {
                OutlinedButton(onClick = onUseClick) {
                    Text("USE")
                }
            }
        }
    }
}

@Composable
private fun WaveformHeader(
    title: String,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "waveform")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )

    val waveColor = if (isActive) Color(0xFF7C4DFF) else Color(0xFF9E9E9E)
    val waveColor2 = if (isActive) Color(0xFF40C4FF) else Color(0xFFBDBDBD)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            val width = size.width
            val height = size.height
            val midY = height / 2f
            val barCount = 40
            val barWidth = width / (barCount * 2f)
            val amplitudes = floatArrayOf(0.2f, 0.5f, 0.8f, 0.6f, 0.9f, 0.4f, 0.7f, 0.3f,
                0.85f, 0.55f, 0.75f, 0.4f, 0.95f, 0.6f, 0.5f, 0.35f,
                0.7f, 0.9f, 0.45f, 0.65f, 0.8f, 0.5f, 0.3f, 0.7f,
                0.6f, 0.4f, 0.85f, 0.55f, 0.75f, 0.3f, 0.9f, 0.5f,
                0.65f, 0.8f, 0.4f, 0.7f, 0.55f, 0.85f, 0.35f, 0.6f)

            for (i in 0 until barCount) {
                val x = i * (width / barCount) + barWidth / 2f
                val baseAmp = amplitudes.getOrElse(i) { 0.5f }
                val animatedAmp = baseAmp * (0.5f + 0.5f * sin((phase + i * 0.4f).toDouble()).toFloat())
                val barHeight = animatedAmp * (height * 0.85f)
                val color = if (i % 2 == 0) waveColor else waveColor2

                drawLine(
                    color = color,
                    start = Offset(x, midY - barHeight / 2f),
                    end = Offset(x, midY + barHeight / 2f),
                    strokeWidth = barWidth * 0.7f,
                    cap = StrokeCap.Round
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}