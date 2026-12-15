package com.hebigat.radio.domain.model

enum class StreamQualityPreference {
    AUTO_FLAC_FALLBACK,
    FLAC_ONLY,
    MP3_ONLY
}

data class ResolvedStream(
    val streamUrl: String,
    val mimeType: String,
    val formatLabel: String
)

data class SubwaveNowPlaying(
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String? = null,
    val stationBadge: String = "SUB/WAVE LIVE",
    val isLive: Boolean = true,
    val format: String? = null
)

data class DjTranscriptEntry(
    val id: String,
    val speaker: String,
    val message: String,
    val timestamp: String = ""
)

data class SubwaveSession(
    val stationBadge: String = "SUB/WAVE LIVE",
    val djName: String = "AI DJ",
    val entries: List<DjTranscriptEntry> = emptyList()
)

data class DjRequestResult(
    val accepted: Boolean,
    val statusMessage: String,
    val queuePosition: Int? = null
)

sealed interface RadioConnectionState {
    data object Idle : RadioConnectionState
    data object Connecting : RadioConnectionState
    data object Connected : RadioConnectionState
    data class Reconnecting(val attempt: Int, val nextRetryMs: Long) : RadioConnectionState
    data class Error(val message: String) : RadioConnectionState
}
