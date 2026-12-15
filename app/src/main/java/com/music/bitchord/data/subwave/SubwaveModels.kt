package com.music.bitchord.data.subwave

enum class StreamQualityPreference(val label: String) {
    AUTO_FLAC_FALLBACK("Auto (FLAC/MP3)"),
    FLAC_ONLY("FLAC"),
    MP3_ONLY("MP3")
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
    val stationBadge: String = "HEBIGAT RADIO LIVE",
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
    val stationBadge: String = "HEBIGAT RADIO LIVE",
    val djName: String = "AI DJ",
    val entries: List<DjTranscriptEntry> = emptyList()
)

data class DjRequestResult(
    val accepted: Boolean,
    val statusMessage: String,
    val queuePosition: Int? = null,
    val requestId: String? = null,
    val pending: Boolean = false,
    val status: String? = null
)

sealed interface RadioConnectionState {
    data object Idle : RadioConnectionState
    data object Connecting : RadioConnectionState
    data object Connected : RadioConnectionState
    data class Reconnecting(val attempt: Int, val nextRetryMs: Long) : RadioConnectionState
    data class Error(val message: String) : RadioConnectionState
}
