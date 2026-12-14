package com.example.musicplayer.presentation.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.musicplayer.domain.model.DjTransitionEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToEqualizer: () -> Unit = {},
    onNavigateToScanFilters: () -> Unit = {},
    onNavigateToBackup: () -> Unit = {},
    onNavigateToGestureSettings: () -> Unit = {},
    onNavigateToSoundEffects: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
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
        ) {
            item { SectionHeader("Audio") }

            item {
                ListItem(
                    headlineContent = { Text("Equalizer") },
                    supportingContent = { Text("EQ bands, bass boost, reverb and loudness") },
                    leadingContent = {
                        Icon(Icons.Default.Equalizer, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    },
                    modifier = Modifier.clickableListItem(onClick = onNavigateToEqualizer)
                )
            }

            item {
                ListItem(
                    headlineContent = { Text("Sound Effects") },
                    supportingContent = { Text("Apply preset sound effects to your music") },
                    leadingContent = {
                        Icon(Icons.Default.MusicNote, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    },
                    modifier = Modifier.clickableListItem(onClick = onNavigateToSoundEffects)
                )
            }

            item { HorizontalDivider() }
            item { SectionHeader("Library") }

            item {
                ListItem(
                    headlineContent = { Text("Scan Filters") },
                    supportingContent = { Text("Exclude songs by duration or file size") },
                    leadingContent = {
                        Icon(Icons.Default.FilterList,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    },
                    modifier = Modifier.clickableListItem(onClick = onNavigateToScanFilters)
                )
            }

            item {
                ListItem(
                    headlineContent = { Text("Backup & Restore") },
                    supportingContent = { Text("Save and restore your data via Google Drive") },
                    leadingContent = {
                        Icon(Icons.Default.Backup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    },
                    modifier = Modifier.clickableListItem(onClick = onNavigateToBackup)
                )
            }

            item {
                ListItem(
                    headlineContent = { Text("Gesture Controls") },
                    supportingContent = { Text("Swipe to skip, pinch for volume, custom actions") },
                    leadingContent = {
                        Icon(Icons.Default.Swipe,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    },
                    modifier = Modifier.clickableListItem(onClick = onNavigateToGestureSettings)
                )
            }

            item { HorizontalDivider() }
            item { SectionHeader("Playback") }

            item {
                ListItem(
                    headlineContent = { Text("Crossfade") },
                    supportingContent = { Text("Blend between tracks") },
                    trailingContent = {
                        Switch(
                            checked = state.crossfadeEnabled,
                            onCheckedChange = { viewModel.setCrossfadeEnabled(it) }
                        )
                    }
                )
            }
            if (state.crossfadeEnabled) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            "Duration: ${state.crossfadeDurationSec.toInt()}s",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = state.crossfadeDurationSec,
                            onValueChange = { viewModel.setCrossfadeDuration(it) },
                            valueRange = 1f..10f,
                            steps = 8
                        )
                    }
                }
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(
                            "Transition Effect",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(DjTransitionEffect.entries) { effect ->
                                FilterChip(
                                    selected = state.djTransitionEffect == effect,
                                    onClick = { viewModel.setDjTransitionEffect(effect) },
                                    label = { Text(effect.label) }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            when (state.djTransitionEffect) {
                                DjTransitionEffect.NONE -> "Equal-power crossfade — constant loudness, no dip"
                                DjTransitionEffect.FILTER_SWEEP -> "Outgoing closes to bass-only while incoming opens from treble — classic club DJ filter"
                                DjTransitionEffect.BASS_SWAP -> "Bass fades out on outgoing, builds in on incoming — prevents double-kick clash"
                                DjTransitionEffect.ECHO -> "Reverb builds from small room to large hall as the outgoing track fades into the distance"
                                DjTransitionEffect.LONG_HORIZON -> "Plate reverb fires immediately on outgoing while incoming rises from shimmer to full"
                                DjTransitionEffect.RISER -> "Outgoing fades to bass-only as incoming rises from bright highs — energetic upward sweep"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                ListItem(
                    headlineContent = { Text("Auto DJ Queue Depth") },
                    supportingContent = { Text("Songs to keep queued ahead: ${state.autoDjQueueDepth}") }
                )
            }
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Slider(
                        value = state.autoDjQueueDepth.toFloat(),
                        onValueChange = { viewModel.setAutoDjQueueDepth(it.toInt()) },
                        valueRange = 3f..10f,
                        steps = 6
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("3", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("10", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            item { HorizontalDivider() }
            item { SectionHeader("Audio Device") }

            item {
                val sampleKhz = if (state.outputSampleRateHz > 0)
                    "${"%.0f".format(state.outputSampleRateHz / 1000f)} kHz" else "Unknown"
                ListItem(
                    headlineContent = { Text("Output Sample Rate") },
                    supportingContent = { Text(sampleKhz) },
                    leadingContent = {
                        Icon(Icons.Default.Usb, contentDescription = null,
                            tint = if (state.hasUsbDac) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                )
            }

            if (state.hasUsbDac) {
                item {
                    ListItem(
                        headlineContent = { Text("USB DAC connected") },
                        supportingContent = { Text("External DAC/headphone amplifier detected") },
                        leadingContent = {
                            Icon(Icons.Default.Usb, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary)
                        }
                    )
                }
            }

            if (state.hasHighResPlatform) {
                item {
                    ListItem(
                        headlineContent = { Text("Hi-Res Audio certified") },
                        supportingContent = { Text("This device supports professional-grade audio latency") }
                    )
                }
            }

            item { HorizontalDivider() }
            item { SectionHeader("About") }
            item {
                ListItem(
                    headlineContent = { Text("Version") },
                    supportingContent = { Text("1.0.0") }
                )
            }
        }
    }
}

private fun Modifier.clickableListItem(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(onClick = onClick))

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}
