package com.example.musicplayer.domain.usecase

import com.example.musicplayer.domain.model.Song
import com.example.musicplayer.domain.repository.MusicRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class PlaySongUseCase @Inject constructor(private val repository: MusicRepository) {
    suspend operator fun invoke(song: Song) {
        val allSongs = repository.getSongs().first().sortedBy { it.title.lowercase() }
        val idx = allSongs.indexOfFirst { it.id == song.id }
        if (idx >= 0) {
            repository.playWithQueue(allSongs, idx)
        } else {
            repository.play(song)
        }
    }
}