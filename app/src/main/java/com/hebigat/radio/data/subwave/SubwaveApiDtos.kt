package com.hebigat.radio.data.subwave

import com.hebigat.radio.domain.model.DjRequestResult
import com.hebigat.radio.domain.model.DjTranscriptEntry
import com.hebigat.radio.domain.model.SubwaveNowPlaying
import com.hebigat.radio.domain.model.SubwaveSession
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NowPlayingDto(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("artwork_url") val artworkUrlSnake: String? = null,
    val artworkUrl: String? = null,
    val artwork: String? = null,
    @SerialName("station_name") val stationNameSnake: String? = null,
    val stationName: String? = null,
    val station: String? = null,
    @SerialName("is_live") val isLiveSnake: Boolean? = null,
    val isLive: Boolean? = null,
    val format: String? = null
) {
    fun toDomain(baseUrl: String): SubwaveNowPlaying {
        val rawArtwork = artworkUrlSnake ?: artworkUrl ?: artwork
        val resolvedArtwork = when {
            rawArtwork.isNullOrBlank() -> null
            rawArtwork.startsWith("http://", ignoreCase = true) ||
                rawArtwork.startsWith("https://", ignoreCase = true) -> rawArtwork
            rawArtwork.startsWith("/") -> "$baseUrl$rawArtwork"
            else -> "$baseUrl/$rawArtwork"
        }

        return SubwaveNowPlaying(
            title = title?.takeIf { it.isNotBlank() } ?: "Live Broadcast",
            artist = artist?.takeIf { it.isNotBlank() } ?: "Hebigat Radio",
            album = album.orEmpty(),
            artworkUrl = resolvedArtwork,
            stationBadge = stationNameSnake ?: stationName ?: station ?: "SUB/WAVE LIVE",
            isLive = isLiveSnake ?: isLive ?: true,
            format = format
        )
    }
}

@Serializable
data class DjTranscriptEntryDto(
    val id: String? = null,
    val speaker: String? = null,
    val message: String? = null,
    val text: String? = null,
    val timestamp: String? = null
) {
    fun toDomain(index: Int): DjTranscriptEntry {
        val content = (message ?: text).orEmpty().trim()
        return DjTranscriptEntry(
            id = id?.takeIf { it.isNotBlank() } ?: "entry-$index-${content.hashCode()}",
            speaker = speaker?.takeIf { it.isNotBlank() } ?: "AI DJ",
            message = content,
            timestamp = timestamp.orEmpty()
        )
    }
}

@Serializable
data class SessionDto(
    @SerialName("station_badge") val stationBadgeSnake: String? = null,
    val stationBadge: String? = null,
    val station: String? = null,
    @SerialName("dj_name") val djNameSnake: String? = null,
    val djName: String? = null,
    val transcript: List<DjTranscriptEntryDto>? = null,
    val messages: List<DjTranscriptEntryDto>? = null,
    val entries: List<DjTranscriptEntryDto>? = null
) {
    fun toDomain(): SubwaveSession {
        val rawEntries = transcript ?: messages ?: entries ?: emptyList()
        return SubwaveSession(
            stationBadge = stationBadgeSnake ?: stationBadge ?: station ?: "SUB/WAVE LIVE",
            djName = djNameSnake ?: djName ?: "AI DJ",
            entries = rawEntries
                .mapIndexed { index, dto -> dto.toDomain(index) }
                .filter { it.message.isNotBlank() }
        )
    }
}

@Serializable
data class DjRequestBodyDto(
    val prompt: String
)

@Serializable
data class DjRequestResponseDto(
    val accepted: Boolean? = null,
    val ok: Boolean? = null,
    val queued: Boolean? = null,
    val status: String? = null,
    val message: String? = null,
    val reply: String? = null,
    @SerialName("queue_position") val queuePositionSnake: Int? = null,
    val queuePosition: Int? = null
) {
    fun toDomain(httpSuccess: Boolean): DjRequestResult {
        val isAccepted = accepted ?: ok ?: queued ?: httpSuccess
        val statusText = reply ?: message ?: status
            ?: if (isAccepted) "Request sent to the AI DJ booth." else "Request could not be queued."
        return DjRequestResult(
            accepted = isAccepted,
            statusMessage = statusText,
            queuePosition = queuePositionSnake ?: queuePosition
        )
    }
}
