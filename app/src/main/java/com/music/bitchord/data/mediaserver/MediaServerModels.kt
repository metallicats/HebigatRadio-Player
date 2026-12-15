package com.music.bitchord.data.mediaserver

import com.music.bitchord.data.model.Song
import kotlinx.serialization.Serializable

@Serializable
enum class MediaServerType(val label: String) {
    OPENSUBSONIC("Navidrome / OpenSubsonic"),
    JELLYFIN("Jellyfin")
}

@Serializable
data class MediaServerConfig(
    val id: String,
    val name: String,
    val type: MediaServerType,
    val baseUrl: String,
    val username: String,
    val authSecret: String,
    val remoteUserId: String = "",
    val lastSyncedEpochMs: Long = 0L
)

@Serializable
data class RemoteServerTrack(
    val id: String,
    val serverId: String,
    val remoteTrackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long = 0L,
    val artworkUrl: String? = null,
    val streamUrl: String,
    val mimeType: String = "audio/flac",
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val trackNumber: Int? = null,
    val isCached: Boolean = false
) {
    val formatBadge: String
        get() {
            val codec = when {
                mimeType.contains("flac", true) -> "FLAC"
                mimeType.contains("alac", true) -> "ALAC"
                mimeType.contains("wav", true) -> "WAV"
                mimeType.contains("opus", true) -> "OPUS"
                mimeType.contains("mpeg", true) || mimeType.contains("mp3", true) -> "MP3"
                mimeType.contains("mp4", true) || mimeType.contains("aac", true) -> "AAC"
                else -> "AUDIO"
            }
            val bits = if (bitDepth > 0) "${bitDepth}-bit" else null
            val khz = if (sampleRateHz > 0) {
                val k = sampleRateHz / 1000.0
                if (k % 1.0 == 0.0) "${k.toInt()} kHz" else "%.1f kHz".format(k)
            } else null
            return listOfNotNull(codec, bits, khz).joinToString(" • ")
        }

    fun toSong(resolvedPlaybackUri: String): Song {
        val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
        val durationText = if (totalSec > 0L) "%d:%02d".format(totalSec / 60L, totalSec % 60L) else null
        return Song(
            videoId = id,
            title = title,
            artist = artist,
            thumbnailUrl = artworkUrl,
            durationText = durationText,
            albumName = album,
            localUri = resolvedPlaybackUri,
            trackNumber = trackNumber
        )
    }
}
