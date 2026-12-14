package com.example.musicplayer.presentation.queue

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.musicplayer.domain.model.AutoDjMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen(
    onDismiss: () -> Unit,
    viewModel: QueueViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val displayedQueue by viewModel.displayedQueue.collectAsState()
    val searchAddResults by viewModel.searchAddResults.collectAsState()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Up Next",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-DJ", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(4.dp))
                    Switch(
                        checked = state.autoDjEnabled,
                        onCheckedChange = { viewModel.toggleAutoDj() },
                        modifier = Modifier.height(24.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = viewModel::clearQueue) { Text("Clear") }
                }
            }

            // Mode chips — only when Auto DJ is on
            if (state.autoDjEnabled) {
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AutoDjMode.entries) { mode ->
                        FilterChip(
                            selected = state.autoDjMode == mode,
                            onClick = { viewModel.setAutoDjMode(mode) },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = if (mode == AutoDjMode.SIMILAR) {
                                { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp)) }
                            } else null
                        )
                    }
                }
            }

            // Search field
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { viewModel.setSearchQuery(it) },
                placeholder = { Text("Search queue or add songs…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium
            )

            // Add-from-library results (shown when search has 2+ chars and songs found outside queue)
            if (searchAddResults.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Add to queue",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
                )
                LazyColumn(modifier = Modifier.heightIn(max = 160.dp)) {
                    items(searchAddResults, key = { it.id }) { song ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.addToQueue(song) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    song.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    song.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "Add to queue",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            if (displayedQueue.isEmpty() && state.searchQuery.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Queue is empty",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                ReorderableQueueList(
                    items = displayedQueue,
                    onPlay = { viewModel.playItem(it) },
                    onRemove = { viewModel.removeItem(it) },
                    onMove = { from, to ->
                        // Map display indices back to actual queue indices
                        val currentIndex = state.currentIndex
                        viewModel.moveItem(from + currentIndex, to + currentIndex)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReorderableQueueList(
    items: List<DisplayQueueItem>,
    onPlay: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LazyColumn(modifier = modifier) {
        itemsIndexed(items, key = { _, item -> item.song.id }) { displayIndex, item ->
            val isDragging = displayIndex == draggingIndex
            Box(
                modifier = Modifier.then(
                    if (isDragging) Modifier
                        .graphicsLayer { translationY = dragOffsetY }
                        .zIndex(1f)
                    else Modifier
                )
            ) {
                QueueSongRow(
                    item = item,
                    onPlay = { onPlay(item.actualIndex) },
                    onRemove = { onRemove(item.actualIndex) },
                    dragHandleModifier = Modifier.pointerInput(displayIndex) {
                        val itemPx = 64.dp.toPx()
                        detectDragGesturesAfterLongPress(
                            onDragStart = { draggingIndex = displayIndex; dragOffsetY = 0f },
                            onDragEnd = { draggingIndex = -1; dragOffsetY = 0f },
                            onDragCancel = { draggingIndex = -1; dragOffsetY = 0f },
                            onDrag = { _, delta ->
                                dragOffsetY += delta.y
                                val steps = (dragOffsetY / itemPx).toInt()
                                if (steps != 0) {
                                    val newIdx = (draggingIndex + steps).coerceIn(0, items.lastIndex)
                                    if (newIdx != draggingIndex) {
                                        onMove(draggingIndex, newIdx)
                                        draggingIndex = newIdx
                                        dragOffsetY -= steps * itemPx
                                    }
                                }
                            }
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun QueueSongRow(
    item: DisplayQueueItem,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    dragHandleModifier: Modifier
) {
    val bg = if (item.isCurrent)
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.DragHandle,
            contentDescription = "Drag to reorder",
            modifier = dragHandleModifier
                .size(28.dp)
                .padding(horizontal = 4.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (item.isCurrent) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
        } else {
            Spacer(Modifier.width(20.dp))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onPlay)
                .padding(vertical = 8.dp)
        ) {
            Text(
                item.song.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (item.isCurrent) FontWeight.Bold else FontWeight.Normal,
                color = if (item.isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.isDjAdded) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.height(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(9.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                "DJ",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.8f,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }
        }
        IconButton(
            onClick = onRemove,
            enabled = !item.isCurrent,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Remove",
                modifier = Modifier.size(16.dp),
                tint = if (item.isCurrent) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                       else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
