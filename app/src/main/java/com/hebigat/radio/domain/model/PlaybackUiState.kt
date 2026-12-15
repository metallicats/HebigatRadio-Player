package com.hebigat.radio.domain.model

data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val canSeek: Boolean = false,
    val canSkipNext: Boolean = false,
    val canSkipPrevious: Boolean = false,
    val pipelineState: AudioPipelineState = AudioPipelineState(),
    val radioConnectionState: RadioConnectionState = RadioConnectionState.Idle
) {
    val isLive: Boolean
        get() = currentTrack?.isLive == true
}
