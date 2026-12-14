package com.example.musicplayer.presentation.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.musicplayer.domain.model.Folder
import com.example.musicplayer.domain.model.Song
import com.example.musicplayer.util.artworkModel
import com.example.musicplayer.util.formatDuration

// ---------------------------------------------------------------------------
// Screen entry point
// ---------------------------------------------------------------------------

@Composable
fun DashboardScreen(
    onSongClick: (Song) -> Unit,
    onSeeAllLibrary: () -> Unit,
    onSeeAllFolders: () -> Unit,
    onFolderClick: (Folder) -> Unit,
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        // ── Header ───────────────────────────────────────────────────────
        item {
            DiscoverHeader(onSearch = onSeeAllLibrary)
        }

        // ── Recently Added — 2 large cards ───────────────────────────────
        if (state.recentlyAdded.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Recently Added",
                    count = state.recentlyAdded.size,
                    onSeeAll = onSeeAllLibrary
                )
                RecentlyAddedCards(
                    songs = state.recentlyAdded.take(2),
                    onSongClick = {
                        viewModel.play(it)
                        onSongClick(it)
                    }
                )
            }
        }

        // ── Most Played — 3 small cards ──────────────────────────────────
        if (state.mostPlayed.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Most Played",
                    count = state.mostPlayed.size,
                    onSeeAll = onSeeAllLibrary
                )
                MostPlayedCards(
                    songs = state.mostPlayed.take(3),
                    onSongClick = {
                        viewModel.play(it)
                        onSongClick(it)
                    }
                )
            }
        }

        // ── Folders — 2 × 2 grid ─────────────────────────────────────────
        if (state.folders.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Folders",
                    count = state.folders.size,
                    onSeeAll = onSeeAllFolders
                )
            }
            // Emit pairs as rows so it stays inside LazyColumn naturally
            val folderPairs = state.folders.take(4).chunked(2)
            itemsIndexed(folderPairs) { _, pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEachIndexed { idx, folder ->
                        FolderGridCard(
                            folder = folder,
                            colorIndex = (state.folders.indexOf(folder)),
                            onClick = { onFolderClick(folder) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    // If odd number in last row, fill the second slot
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Header
// ---------------------------------------------------------------------------

@Composable
private fun DiscoverHeader(onSearch: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "Discover",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp
            )
        )
        IconButton(
            onClick = onSearch,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Search",
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Section header
// ---------------------------------------------------------------------------

@Composable
private fun SectionHeader(title: String, count: Int, onSeeAll: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
        )
        if (count > 0) {
            Text(
                text = "See all",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onSeeAll)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Recently Added — 2 large side-by-side cards
// ---------------------------------------------------------------------------

private val artGradients = listOf(
    listOf(Color(0xFF4C1D95), Color(0xFF1E40AF)),
    listOf(Color(0xFF065F46), Color(0xFF0F766E)),
    listOf(Color(0xFF7F1D1D), Color(0xFFB45309)),
    listOf(Color(0xFF1E3A5F), Color(0xFF0F4C75)),
    listOf(Color(0xFF312E81), Color(0xFF5B21B6)),
    listOf(Color(0xFF134E4A), Color(0xFF0369A1)),
)

@Composable
private fun RecentlyAddedCards(songs: List<Song>, onSongClick: (Song) -> Unit) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        songs.forEachIndexed { index, song ->
            LargeSongCard(
                song = song,
                gradientColors = artGradients[index % artGradients.size],
                onClick = { onSongClick(song) },
                modifier = Modifier.weight(1f)
            )
        }
        // Pad if only 1 song
        if (songs.size == 1) {
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun LargeSongCard(
    song: Song,
    gradientColors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column {
            // Art area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
            ) {
                // Gradient fallback background
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(gradientColors))
                )
                // Artwork image on top
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(song.artworkModel(context))
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                // Play button overlay — top right
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            // Text area
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Most Played — 3 small cards in a row
// ---------------------------------------------------------------------------

@Composable
private fun MostPlayedCards(songs: List<Song>, onSongClick: (Song) -> Unit) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        songs.forEachIndexed { index, song ->
            SmallSongCard(
                song = song,
                rank = index + 1,
                gradientColors = artGradients[index % artGradients.size],
                onClick = { onSongClick(song) },
                modifier = Modifier.weight(1f)
            )
        }
        // Pad remaining slots
        repeat(3 - songs.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun SmallSongCard(
    song: Song,
    rank: Int,
    gradientColors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(
        modifier = modifier.clickable(onClick = onClick)
    ) {
        // Art box
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .clip(RoundedCornerShape(14.dp))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(gradientColors))
            )
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(song.artworkModel(context))
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Rank badge — bottom right
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "#$rank",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    ),
                    color = Color.White
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = song.title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = song.artist,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// Folders — 2 × 2 grid card
// ---------------------------------------------------------------------------

private val folderCardColors = listOf(
    Color(0xFFD97706), // amber
    Color(0xFF0EA5E9), // sky
    Color(0xFF10B981), // emerald
    Color(0xFFA855F7), // purple
    Color(0xFFEF4444), // red
    Color(0xFF14B8A6), // teal
)

@Composable
private fun FolderGridCard(
    folder: Folder,
    colorIndex: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = folderCardColors[colorIndex % folderCardColors.size]
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${folder.songCount} songs",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 1.dp)
                )
            }
        }
    }
}
