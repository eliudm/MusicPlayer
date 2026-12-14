package com.example.musicplayer.presentation.queue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.data.preferences.AppPreferences
import com.example.musicplayer.domain.model.AutoDjMode
import com.example.musicplayer.domain.model.Song
import com.example.musicplayer.domain.repository.MusicRepository
import com.example.musicplayer.service.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DisplayQueueItem(
    val actualIndex: Int,
    val song: Song,
    val isDjAdded: Boolean,
    val isCurrent: Boolean
)

@HiltViewModel
class QueueViewModel @Inject constructor(
    private val repository: MusicRepository,
    private val playerController: PlayerController,
    private val prefs: AppPreferences
) : ViewModel() {

    data class State(
        val queue: List<Song> = emptyList(),
        val currentIndex: Int = 0,
        val autoDjEnabled: Boolean = false,
        val autoDjMode: AutoDjMode = AutoDjMode.SIMILAR,
        val djAddedSongIds: Set<String> = emptySet(),
        val searchQuery: String = "",
        val allSongs: List<Song> = emptyList()
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    // Queue starting from current song, filtered by search query
    val displayedQueue: StateFlow<List<DisplayQueueItem>> = _state.map { s ->
        val base = s.queue
            .mapIndexed { i, song ->
                DisplayQueueItem(
                    actualIndex = i,
                    song = song,
                    isDjAdded = song.id.toString() in s.djAddedSongIds,
                    isCurrent = i == s.currentIndex
                )
            }
            .drop(s.currentIndex)
        val q = s.searchQuery.trim().lowercase()
        if (q.isEmpty()) base
        else base.filter {
            it.song.title.lowercase().contains(q) || it.song.artist.lowercase().contains(q)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Library songs matching search query (for adding to queue), excluding songs already in queue
    val searchAddResults: StateFlow<List<Song>> = _state.map { s ->
        val q = s.searchQuery.trim().lowercase()
        if (q.length < 2) emptyList()
        else {
            val inQueue = s.queue.map { it.id }.toSet()
            s.allSongs.filter { song ->
                song.id !in inQueue &&
                (song.title.lowercase().contains(q) || song.artist.lowercase().contains(q))
            }.take(8)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            repository.getQueue().collect { queue ->
                _state.update { it.copy(queue = queue) }
            }
        }
        viewModelScope.launch {
            prefs.autoDjEnabled.collect { enabled ->
                _state.update { it.copy(autoDjEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            prefs.autoDjMode.collect { mode ->
                _state.update { it.copy(autoDjMode = mode) }
            }
        }
        viewModelScope.launch {
            repository.getDjAddedSongIds().collect { ids ->
                _state.update { it.copy(djAddedSongIds = ids) }
            }
        }
        viewModelScope.launch {
            repository.getSongs().collect { songs ->
                _state.update { it.copy(allSongs = songs) }
            }
        }
        viewModelScope.launch {
            while (true) {
                _state.update {
                    it.copy(currentIndex = playerController.exoPlayer.currentMediaItemIndex)
                }
                delay(500)
            }
        }
    }

    fun playItem(actualIndex: Int) = viewModelScope.launch {
        playerController.exoPlayer.seekTo(actualIndex, 0L)
        playerController.exoPlayer.play()
    }
    fun moveItem(from: Int, to: Int) = viewModelScope.launch { repository.moveQueueItem(from, to) }
    fun removeItem(actualIndex: Int) = viewModelScope.launch { repository.removeFromQueue(actualIndex) }
    fun clearQueue() = viewModelScope.launch { repository.clearQueue() }
    fun toggleAutoDj() = viewModelScope.launch { prefs.setAutoDjEnabled(!_state.value.autoDjEnabled) }
    fun setAutoDjMode(mode: AutoDjMode) = viewModelScope.launch { prefs.setAutoDjMode(mode) }
    fun setSearchQuery(query: String) = _state.update { it.copy(searchQuery = query) }
    fun addToQueue(song: Song) = viewModelScope.launch { repository.enqueue(song) }
}
