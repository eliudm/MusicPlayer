package com.example.musicplayer.data.repository

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.example.musicplayer.data.local.MusicDatabase
import com.example.musicplayer.data.local.entity.FavoriteEntity
import com.example.musicplayer.data.local.entity.PlayHistoryEntity
import com.example.musicplayer.data.local.entity.PlaylistEntity
import com.example.musicplayer.data.local.entity.PlaylistSongEntity
import com.example.musicplayer.data.mediastore.MediaStoreSource
import com.example.musicplayer.di.ApplicationScope
import com.example.musicplayer.service.EqualizerManager
import com.example.musicplayer.data.preferences.AppPreferences
import com.example.musicplayer.domain.model.Album
import com.example.musicplayer.domain.model.AutoDjMode
import com.example.musicplayer.domain.model.DjTransitionEffect
import com.example.musicplayer.domain.model.Folder
import com.example.musicplayer.domain.model.Playlist
import com.example.musicplayer.domain.model.Song
import com.example.musicplayer.domain.repository.MusicRepository
import com.example.musicplayer.service.CrossfadePlayer
import com.example.musicplayer.service.MusicService
import com.example.musicplayer.service.PlayerController
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import kotlin.coroutines.resume
import javax.inject.Singleton

@Singleton
class MusicRepositoryImpl @Inject constructor(
    private val db: MusicDatabase,
    private val mediaStore: MediaStoreSource,
    private val playerController: PlayerController,
    @ApplicationContext private val context: Context,
    @ApplicationScope private val appScope: CoroutineScope,
    private val equalizerManager: EqualizerManager,
    private val appPreferences: AppPreferences
) : MusicRepository {

    private val SCAN_TIMEOUT_MS = 60_000L

    // Bumped to force a fresh MediaStore query
    private val refreshTrigger = MutableStateFlow(0)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val cachedSongs: StateFlow<List<Song>> =
        combine(appPreferences.minDurationSec, appPreferences.minSizeKb, refreshTrigger) { dur, size, _ ->
            dur * 1000L to size * 1024L
        }.flatMapLatest { (minDurMs, minSizeBytes) ->
            mediaStore.querySongs(minDurMs, minSizeBytes)
        }.map { songs -> songs.distinctBy { it.id } }
            .stateIn(appScope, SharingStarted.Eagerly, emptyList())

    private val _currentSong = MutableStateFlow<Song?>(null)
    private val _queue = MutableStateFlow<List<Song>>(emptyList())

    private val autoDjEnabled = appPreferences.autoDjEnabled
        .stateIn(appScope, SharingStarted.Eagerly, false)

    private val autoDjMode = appPreferences.autoDjMode
        .stateIn(appScope, SharingStarted.Eagerly, AutoDjMode.SIMILAR)

    private val autoDjQueueDepth = appPreferences.autoDjQueueDepth
        .stateIn(appScope, SharingStarted.Eagerly, 5)

    private val crossfadeEnabled = appPreferences.crossfadeEnabled
        .stateIn(appScope, SharingStarted.Eagerly, false)

    private val crossfadeDurationSec = appPreferences.crossfadeDuration
        .stateIn(appScope, SharingStarted.Eagerly, 3f)
    private val crossfadeDurationMs get() = (crossfadeDurationSec.value * 1000L).toLong()

    private val djTransitionEffect = appPreferences.djTransitionEffect
        .stateIn(appScope, SharingStarted.Eagerly, DjTransitionEffect.NONE)

    // Two-player crossfade state (main-thread only)
    private var cfPlayer: CrossfadePlayer? = null
    @Volatile private var crossfadeActive = false
    @Volatile private var crossfadePreStarted = false   // secondary AudioTrack initialized early
    @Volatile private var isCrossfadeCompletion = false
    private var fadeMonitorJob: Job? = null
    private var crossfadeJob: Job? = null

    // IDs of media items added by Auto DJ in this session; cleared on new queue/clear
    private val _djAddedSongIds = MutableStateFlow<Set<String>>(emptySet())

    // Guard: prevent re-entrant refills (only accessed on main thread)
    private var djRefillInProgress = false

    private val mediaItemTransitionListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val uri = mediaItem?.localConfiguration?.uri?.toString() ?: return
            val song = cachedSongs.value.find { it.uri.toString() == uri } ?: return
            if (song.id != _currentSong.value?.id) {
                _currentSong.value = song
                appScope.launch {
                    recordPlay(song.id)
                    readAndApplyReplayGain(song)
                    appPreferences.saveLastSongId(song.id)
                }
            }
            _queue.value = buildQueueFromPlayer()
            if (autoDjEnabled.value) checkAndRefillQueue()
            // On a manual skip, reset the pre-start flag so the new next song gets buffered fresh
            if (!isCrossfadeCompletion) {
                crossfadePreStarted = false
                cfPlayer?.stopAndReset()
            }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            _queue.value = buildQueueFromPlayer()
            if (autoDjEnabled.value) checkAndRefillQueue()
        }
    }

    // ── Crossfade (two-player equal-power overlap) ────────────────────────────
    //
    // Real DJ crossfade: Track A and Track B play simultaneously during the
    // overlap. Equal-power curve: A = cos(t·π/2), B = sin(t·π/2), t: 0→1.
    // This keeps perceived loudness constant — no dip at the crossover point.

    private fun startFadeMonitor() {
        fadeMonitorJob?.cancel()
        fadeMonitorJob = appScope.launch(Dispatchers.Main) {
            while (true) {
                delay(100)
                if (crossfadeActive) continue
                val player = playerController.exoPlayer
                if (!player.isPlaying) continue
                val fadeMs = crossfadeDurationMs
                if (fadeMs <= 0) continue
                val duration = player.duration
                if (duration <= 0 || duration == C.TIME_UNSET) continue
                val position = player.currentPosition
                val remaining = duration - position
                // Need a next track to cross-fade into
                val nextUri = peekNextSongUri() ?: continue

                // Pre-start: load and silently begin playing the next track 5 s before the
                // fade window. This creates the AudioTrack ahead of time so there is no
                // 100-200 ms initialization gap when the actual volume ramp starts.
                if (!crossfadePreStarted && !crossfadeActive &&
                    remaining in (fadeMs + 500L)..(fadeMs + 5000L)) {
                    val cf = getOrCreateCrossfadePlayer()
                    cf.syncEqFrom(equalizerManager)
                    cf.preload(nextUri)
                    cf.player.volume = 0.00001f  // near-silent; keeps AudioTrack alive
                    cf.player.play()
                    crossfadePreStarted = true
                }

                // Enter crossfade window (guard: song must be longer than 2× fade)
                if (!crossfadeActive && remaining in 1L..(fadeMs + 100L) && position > fadeMs) {
                    crossfadeActive = true
                    launchCrossfade(fadeMs)
                }
            }
        }
    }

    private fun launchCrossfade(fadeMs: Long) {
        crossfadeJob?.cancel()
        crossfadeJob = appScope.launch(Dispatchers.Main) {
            val primary = playerController.exoPlayer
            val cf = getOrCreateCrossfadePlayer()
            val secondary = cf.player

            // Snapshot current EQ on both players so effects have a stable reference
            equalizerManager.saveGainsForTransition()
            // cf.syncEqFrom already captured savedGains during pre-buffer; re-call to be safe
            cf.syncEqFrom(equalizerManager)

            // Seek secondary back to 0 so the new song always starts from the beginning.
            // (Pre-start played it silently for up to 5s; we restart it here cleanly.)
            secondary.seekTo(0)
            secondary.volume = 0f
            if (!secondary.isPlaying) secondary.play()

            val effect = djTransitionEffect.value
            val halfPi = (Math.PI / 2).toFloat()

            while (true) {
                val duration = primary.duration
                val remaining = if (duration > 0L && duration != C.TIME_UNSET)
                    (duration - primary.currentPosition).coerceAtLeast(0L) else 0L

                // t: 0 = start of fade window, 1 = song end
                val t = (1f - remaining.toFloat() / fadeMs).coerceIn(0f, 1f)

                // Equal-power crossfade curve (cos² + sin² = 1 → constant loudness)
                primary.volume = kotlin.math.cos(t * halfPi).toFloat().coerceIn(0f, 1f)
                secondary.volume = kotlin.math.sin(t * halfPi).toFloat().coerceIn(0f, 1f)

                // Transition effects on BOTH outgoing (primary) and incoming (secondary)
                when (effect) {
                    DjTransitionEffect.FILTER_SWEEP -> {
                        equalizerManager.applyTransitionFilter(t)  // outgoing: close to bass-only
                        cf.applyIncomingFilterSweep(t)             // incoming: open from bass-only
                    }
                    DjTransitionEffect.BASS_SWAP -> {
                        equalizerManager.applyBassSwap(t)          // outgoing: bass fades out
                        cf.applyIncomingBassSwap(t)                // incoming: bass builds in
                    }
                    DjTransitionEffect.ECHO -> {
                        equalizerManager.applyEchoEffect(t)        // outgoing: progressive reverb hall
                        // Incoming stays dry — the reverb tail belongs to the outgoing track
                    }
                    DjTransitionEffect.LONG_HORIZON -> {
                        equalizerManager.applyLongHorizonEffect(t) // outgoing: plate reverb + deep LP close
                        cf.applyIncomingLongHorizon(t)             // incoming: opens from shimmer (10kHz→all)
                    }
                    DjTransitionEffect.RISER -> {
                        equalizerManager.applyRiserOutgoing(t)     // outgoing: LP close to bass-only
                        cf.applyIncomingRiser(t)                   // incoming: opens from bright highs (5kHz→all)
                    }
                    DjTransitionEffect.NONE -> Unit
                }

                if (t >= 1f || remaining <= 50L) {
                    primary.volume = 0f
                    secondary.volume = 1f
                    completeCrossfade(cf, effect)
                    break
                }
                delay(50)
            }
        }
    }

    private fun completeCrossfade(cf: CrossfadePlayer, effect: DjTransitionEffect) {
        val primary = playerController.exoPlayer
        val secondary = cf.player
        val originalIndex = primary.currentMediaItemIndex

        // Keep primary silent and let ExoPlayer advance gaplessly (~50 ms away from song end).
        // Gapless advance avoids decoder reconfiguration, which is what causes the audible gap
        // when we force-seek with seekToNextMediaItem().
        isCrossfadeCompletion = true
        primary.volume = 0f

        appScope.launch(Dispatchers.Main) {
            // Wait up to 800 ms for the gapless advance (usually < 100 ms)
            var waited = 0
            while (primary.currentMediaItemIndex == originalIndex && waited < 800) {
                delay(20)
                waited += 20
            }

            // Sync primary to where secondary is now playing
            val syncPosition = secondary.currentPosition
            if (syncPosition > 200L) primary.seekTo(syncPosition)

            // 400 ms overlap ramp: secondary stays audible while primary potentially re-buffers
            // from the seek position — this bridges any brief gap completely.
            for (i in 1..20) {
                secondary.volume = (1f - i.toFloat() / 20f).coerceAtLeast(0f)
                primary.volume   = (i.toFloat() / 20f).coerceAtMost(1f)
                delay(20)
            }
            primary.volume = 1f
            secondary.volume = 0f
            cf.restoreEq()
            cf.stopAndReset()
            crossfadeActive = false
            crossfadePreStarted = false
            isCrossfadeCompletion = false

            when (effect) {
                DjTransitionEffect.FILTER_SWEEP  -> equalizerManager.restoreTransitionFilter()
                DjTransitionEffect.BASS_SWAP     -> equalizerManager.restoreTransitionFilter()
                DjTransitionEffect.ECHO          -> equalizerManager.endEchoTransition()
                DjTransitionEffect.LONG_HORIZON  -> equalizerManager.endLongHorizonTransition()
                DjTransitionEffect.RISER         -> equalizerManager.restoreTransitionFilter()
                DjTransitionEffect.NONE          -> Unit
            }
        }
    }

    /** Returns the URI of the next track in ExoPlayer's playlist, or null if at end. */
    private fun peekNextSongUri(): Uri? {
        val player = playerController.exoPlayer
        val nextIndex = player.currentMediaItemIndex + 1
        if (nextIndex >= player.mediaItemCount) return null
        return player.getMediaItemAt(nextIndex).localConfiguration?.uri
    }

    private fun getOrCreateCrossfadePlayer(): CrossfadePlayer {
        return cfPlayer ?: CrossfadePlayer(context).also { cfPlayer = it }
    }

    private fun buildQueueFromPlayer(): List<Song> {
        val player = playerController.exoPlayer
        return (0 until player.mediaItemCount).mapNotNull { i ->
            cachedSongs.value.find { it.id.toString() == player.getMediaItemAt(i).mediaId }
        }
    }

    private fun checkAndRefillQueue() {
        if (djRefillInProgress) return
        val player = playerController.exoPlayer
        val remaining = player.mediaItemCount - player.currentMediaItemIndex - 1
        val depth = autoDjQueueDepth.value
        if (remaining >= depth) return

        djRefillInProgress = true
        appScope.launch(Dispatchers.Main) {
            try {
                val needed = depth - (player.mediaItemCount - player.currentMediaItemIndex - 1)
                if (needed <= 0) return@launch
                val current = _currentSong.value ?: return@launch

                // Exclude: songs currently in queue + last 20 played (before current index)
                val currentIdx = player.currentMediaItemIndex
                val recentStart = maxOf(0, currentIdx - 20)
                val excludeIds = (recentStart until player.mediaItemCount)
                    .mapNotNull { player.getMediaItemAt(it).mediaId.toLongOrNull() }.toSet()

                val playHistory = withContext(Dispatchers.IO) {
                    db.playHistoryDao().getAllOnce()
                }
                val historyMap = playHistory.associateBy { it.songId }
                val maxPlayCount = playHistory.maxOfOrNull { it.playCount }
                    ?.toFloat().takeIf { it != null && it > 0f } ?: 1f
                val now = System.currentTimeMillis()

                val all = cachedSongs.value
                val picks = when (autoDjMode.value) {
                    AutoDjMode.SIMILAR -> {
                        all.filter { it.id !in excludeIds }
                            .map { song ->
                                var score = 0f
                                if (song.artist.isNotBlank() && song.artist == current.artist) score += 40f
                                if (song.album.isNotBlank() && song.album == current.album) score += 30f
                                if (song.genre.isNotBlank() && song.genre == current.genre) score += 20f
                                val h = historyMap[song.id]
                                if (h != null) {
                                    score += (h.playCount / maxPlayCount) * 15f
                                    val daysSince = (now - h.lastPlayedAt) / 86_400_000f
                                    when {
                                        daysSince < 1f -> score -= 20f
                                        daysSince < 7f -> score -= 10f
                                    }
                                } else {
                                    score += 5f // never-played gets small bonus
                                }
                                song to score
                            }
                            .sortedByDescending { it.second }
                            .map { it.first }
                    }
                    AutoDjMode.MOST_PLAYED -> {
                        val withHistory = all.filter { it.id !in excludeIds && historyMap.containsKey(it.id) }
                            .sortedByDescending { historyMap[it.id]?.playCount ?: 0 }
                        withHistory.ifEmpty {
                            all.filter { it.id !in excludeIds }.shuffled()
                        }
                    }
                    AutoDjMode.DISCOVERY -> {
                        all.filter { it.id !in excludeIds }
                            .sortedWith(
                                compareBy(
                                    { historyMap[it.id]?.playCount ?: 0 },
                                    { historyMap[it.id]?.lastPlayedAt ?: 0L }
                                )
                            )
                    }
                    AutoDjMode.RANDOM -> {
                        all.filter { it.id !in excludeIds }.shuffled()
                    }
                }

                val toAdd = picks.take(needed)
                toAdd.forEach { song ->
                    player.addMediaItem(song.toMediaItem())
                    _djAddedSongIds.update { it + song.id.toString() }
                }
            } finally {
                djRefillInProgress = false
            }
        }
    }

    init {
        // Register transition listener on ExoPlayer (always active for local playback)
        appScope.launch(Dispatchers.Main) {
            playerController.exoPlayer.addListener(mediaItemTransitionListener)
            _queue.value = buildQueueFromPlayer()
        }
        // When CastPlayer becomes available, also register on it
        appScope.launch {
            playerController.castPlayer.collect { castPlayer ->
                if (castPlayer != null) {
                    withContext(Dispatchers.Main) {
                        castPlayer.addListener(mediaItemTransitionListener)
                    }
                }
            }
        }
        // Start/stop fade monitor when crossfade setting changes
        appScope.launch {
            crossfadeEnabled.collect { enabled ->
                if (enabled) {
                    startFadeMonitor()
                } else {
                    fadeMonitorJob?.cancel()
                    crossfadeJob?.cancel()
                    fadeMonitorJob = null
                    crossfadeJob = null
                    crossfadeActive = false
                    crossfadePreStarted = false
                    withContext(Dispatchers.Main) {
                        cfPlayer?.stopAndReset()
                        playerController.exoPlayer.volume = 1f
                    }
                }
            }
        }
        // Restore last session once at startup before any user interaction
        appScope.launch { restoreLastSession() }
    }

    override fun getSongs(): Flow<List<Song>> = cachedSongs

    override fun refreshLibrary() {
        refreshTrigger.value++
    }

    override suspend fun rescanLibrary(): Int {
        withTimeoutOrNull(SCAN_TIMEOUT_MS) { scanMusicFolders() }
        refreshLibrary()
        val minDurMs = appPreferences.minDurationSec.first() * 1000L
        val minSizeBytes = appPreferences.minSizeKb.first() * 1024L
        return mediaStore.querySongs(minDurMs, minSizeBytes).first().distinctBy { it.id }.size
    }

    /** Runs the system media scanner over the common music folders so new files get indexed. */
    private suspend fun scanMusicFolders() {
        val dirs = listOf(Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_DOWNLOADS)
            .map { Environment.getExternalStoragePublicDirectory(it) }
            .filter { it.isDirectory }
        // API 29+ scans directories recursively; older scanners need individual files
        val paths = withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) dirs.map(File::getAbsolutePath)
            else dirs.flatMap { dir -> dir.walkTopDown().filter(File::isFile).map(File::getAbsolutePath).toList() }
        }
        if (paths.isEmpty()) return
        suspendCancellableCoroutine { cont ->
            val remaining = AtomicInteger(paths.size)
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ ->
                if (remaining.decrementAndGet() == 0 && cont.isActive) cont.resume(Unit)
            }
        }
    }

    override fun getAlbums(): Flow<List<Album>> = mediaStore.queryAlbums()

    override fun getPlaylists(): Flow<List<Playlist>> =
        db.playlistDao().getAll().map { entities ->
            entities.map { entity ->
                val songRefs = db.playlistDao().getSongsForPlaylist(entity.id).first()
                val allSongs = cachedSongs.value
                val songs = songRefs.mapNotNull { ref -> allSongs.find { it.id == ref.songId } }
                Playlist(
                    id = entity.id,
                    name = entity.name,
                    songs = songs,
                    createdAt = entity.createdAt,
                    modifiedAt = entity.modifiedAt
                )
            }
        }

    override fun searchSongs(query: String): Flow<List<Song>> =
        cachedSongs.map { songs ->
            val q = query.lowercase()
            songs.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
        }

    // Plain startService: MediaSessionService promotes itself to foreground once playback
    // starts. startForegroundService would crash if nothing plays within the timeout
    // (e.g. a restored-but-paused session).
    private fun startServiceIfNeeded() {
        try {
            context.startService(Intent(context, MusicService::class.java))
        } catch (e: IllegalStateException) {
            // App is in background; the MediaSession will start the service when needed
        }
    }

    override suspend fun playWithQueue(songs: List<Song>, startIndex: Int) {
        if (songs.isEmpty()) return
        val idx = startIndex.coerceIn(0, songs.lastIndex)
        val startSong = songs[idx]
        _currentSong.value = startSong
        _djAddedSongIds.value = emptySet()
        startServiceIfNeeded()
        withContext(Dispatchers.Main) {
            playerController.activePlayer.setMediaItems(songs.map { it.toMediaItem() }, idx, C.TIME_UNSET)
            playerController.activePlayer.prepare()
            playerController.activePlayer.play()
        }
        recordPlay(startSong.id)
        readAndApplyReplayGain(startSong)
    }

    override suspend fun play(song: Song) {
        _currentSong.value = song
        startServiceIfNeeded()
        withContext(Dispatchers.Main) {
            playerController.activePlayer.setMediaItem(song.toMediaItem())
            playerController.activePlayer.prepare()
            playerController.activePlayer.play()
        }
        recordPlay(song.id)
        readAndApplyReplayGain(song)
    }

    private suspend fun readAndApplyReplayGain(song: Song) {
        if (Build.VERSION.SDK_INT < 35) return
        val gainDb = withContext(Dispatchers.IO) {
            runCatching {
                MediaMetadataRetriever().use { r ->
                    r.setDataSource(context, song.uri)
                    r.extractMetadata(29 /* METADATA_KEY_REPLAYGAIN_TRACK_GAIN */)
                        ?.trim()?.removeSuffix(" dB")?.toFloatOrNull()
                }
            }.getOrNull()
        } ?: return
        equalizerManager.applyReplayGain(gainDb)
    }

    override suspend fun pause() {
        playerController.activePlayer.pause()
    }

    override suspend fun seekTo(positionMs: Long) {
        playerController.activePlayer.seekTo(positionMs)
    }

    override fun getFolders(): Flow<List<Folder>> =
        cachedSongs.map { songs ->
            songs.groupBy { it.bucketId }
                .map { (id, group) ->
                    Folder(id = id, name = group.first().bucketName, songCount = group.size)
                }
                .distinctBy { it.id }
                .sortedBy { it.name }
        }

    override fun getRecentlyAdded(limit: Int): Flow<List<Song>> =
        cachedSongs.map { songs ->
            songs.sortedByDescending { it.dateAdded }.distinctBy { it.id }.take(limit)
        }

    override fun getSongsInFolder(bucketId: Long): Flow<List<Song>> =
        cachedSongs.map { songs -> songs.filter { it.bucketId == bucketId }.distinctBy { it.id } }

    override fun getCurrentSong(): Flow<Song?> = _currentSong

    override fun observeIsPlaying(): Flow<Boolean> = playerController.isPlaying

    override suspend fun createPlaylist(name: String): Long =
        db.playlistDao().insert(PlaylistEntity(name = name))

    override suspend fun addSongToPlaylist(playlistId: Long, songId: Long, position: Int) =
        db.playlistDao().insertSong(PlaylistSongEntity(playlistId = playlistId, songId = songId, position = position))

    override suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) =
        db.playlistDao().removeSong(playlistId, songId)

    override suspend fun deletePlaylist(playlistId: Long) =
        db.playlistDao().delete(PlaylistEntity(id = playlistId, name = ""))

    override suspend fun toggleFavorite(songId: Long): Boolean {
        return if (db.favoriteDao().isFavorite(songId)) {
            db.favoriteDao().delete(songId)
            false
        } else {
            db.favoriteDao().insert(FavoriteEntity(songId = songId))
            true
        }
    }

    override suspend fun isFavorite(songId: Long): Boolean = db.favoriteDao().isFavorite(songId)

    override fun getFavorites(): Flow<List<Song>> =
        combine(db.favoriteDao().getAll(), cachedSongs) { favs, songs ->
            val favIds = favs.map { it.songId }.toSet()
            songs.filter { it.id in favIds }.distinctBy { it.id }
        }

    override fun getRecentlyPlayed(limit: Int): Flow<List<Song>> =
        combine(db.playHistoryDao().getRecent(limit), cachedSongs) { history, songs ->
            history.mapNotNull { h -> songs.find { it.id == h.songId } }.distinctBy { it.id }
        }

    override suspend fun recordPlay(songId: Long) {
        val existing = db.playHistoryDao().getForSong(songId)
        if (existing != null) {
            db.playHistoryDao().upsert(existing.copy(playCount = existing.playCount + 1, lastPlayedAt = System.currentTimeMillis()))
        } else {
            db.playHistoryDao().upsert(PlayHistoryEntity(songId = songId))
        }
    }

    override fun getMostPlayed(limit: Int): Flow<List<Song>> =
        combine(db.playHistoryDao().getMostPlayed(limit), cachedSongs) { history, songs ->
            history.mapNotNull { h -> songs.find { it.id == h.songId } }.distinctBy { it.id }
        }

    override suspend fun playNext(song: Song) {
        val p = playerController.activePlayer
        val insertIndex = (p.currentMediaItemIndex + 1).coerceAtLeast(0)
        p.addMediaItem(insertIndex, song.toMediaItem())
        if (!p.isPlaying && p.mediaItemCount == 1) {
            p.prepare()
            p.play()
        }
    }

    override suspend fun enqueue(song: Song) {
        val p = playerController.activePlayer
        p.addMediaItem(song.toMediaItem())
        if (!p.isPlaying && p.mediaItemCount == 1) {
            p.prepare()
            p.play()
        }
    }

    override suspend fun deleteSong(song: Song): Boolean {
        return try {
            val deleted = context.contentResolver.delete(song.uri, null, null)
            deleted > 0
        } catch (e: Exception) {
            false
        }
    }

    override fun getQueue(): Flow<List<Song>> = _queue

    override fun getDjAddedSongIds(): Flow<Set<String>> = _djAddedSongIds

    override suspend fun moveQueueItem(from: Int, to: Int) = withContext(Dispatchers.Main) {
        playerController.activePlayer.moveMediaItem(from, to)
    }

    override suspend fun removeFromQueue(index: Int) = withContext(Dispatchers.Main) {
        playerController.activePlayer.removeMediaItem(index)
    }

    override suspend fun clearQueue() = withContext(Dispatchers.Main) {
        playerController.activePlayer.clearMediaItems()
        _djAddedSongIds.value = emptySet()
    }

    override suspend fun savePlaybackPosition(positionMs: Long) {
        appPreferences.saveLastPositionMs(positionMs)
    }

    override suspend fun restoreLastSession() {
        val savedId = appPreferences.lastSongId.first()
        if (savedId == -1L) return
        val rawSongs = withTimeoutOrNull(5_000L) { cachedSongs.first { it.isNotEmpty() } } ?: return
        val songs = rawSongs.sortedBy { it.title.lowercase() }
        val idx = songs.indexOfFirst { it.id == savedId }
        if (idx < 0) return
        val savedPos = appPreferences.lastPositionMs.first()
        val savedShuffle = appPreferences.shuffleEnabled.first()
        _currentSong.value = songs[idx]
        startServiceIfNeeded()
        withContext(Dispatchers.Main) {
            val player = playerController.activePlayer
            // Only restore if nothing is already playing (user tap wins over restore)
            if (player.mediaItemCount == 0) {
                player.shuffleModeEnabled = savedShuffle
                player.setMediaItems(songs.map { it.toMediaItem() }, idx, savedPos)
                player.prepare()
                // No play() — user resumes manually
            }
        }
    }
}

fun Song.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setAlbumArtist(artist)
                .setTrackNumber(trackNumber)
                .setRecordingYear(year.takeIf { it > 0 })
                .setArtworkUri(Uri.parse("content://media/external/audio/albumart/$albumId"))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build()
        )
        .build()
