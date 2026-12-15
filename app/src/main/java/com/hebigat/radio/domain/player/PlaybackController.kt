package com.hebigat.radio.domain.player

import com.hebigat.radio.domain.model.PlaybackUiState
import com.hebigat.radio.domain.model.Track
import kotlinx.coroutines.flow.StateFlow

interface PlaybackController {
    val state: StateFlow<PlaybackUiState>

    fun connect()
    fun release()
    fun playQueue(tracks: List<Track>, startIndex: Int = 0)
    fun playLiveStream(track: Track)
    fun stopLiveStream()
    fun updateLiveMetadata(title: String, artist: String, album: String = "", artworkUri: String? = null)
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun skipNext()
    fun skipPrevious()
}
