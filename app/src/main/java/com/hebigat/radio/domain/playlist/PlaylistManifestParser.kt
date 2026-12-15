package com.hebigat.radio.domain.playlist

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class ExtractedPlaylistTrack(
    val title: String,
    val artist: String,
    val album: String = "Imported Playlist",
    val durationMs: Long = 0L,
    val downloadUrl: String,
    val mimeType: String = "audio/mpeg",
    val fileExtension: String = "mp3"
)

data class ExtractedPlaylist(
    val name: String,
    val tracks: List<ExtractedPlaylistTrack>
)

object PlaylistManifestParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(rawContent: String, fallbackName: String = "Synced Playlist"): Result<ExtractedPlaylist> = runCatching {
        val trimmed = rawContent.trim()
        require(trimmed.isNotEmpty()) { "Playlist response is empty." }

        if (trimmed.startsWith("{")) {
            parseJsonManifest(trimmed, fallbackName)
        } else {
            parseM3uManifest(trimmed, fallbackName)
        }
    }

    private fun parseJsonManifest(content: String, fallbackName: String): ExtractedPlaylist {
        val dto = json.decodeFromString<PlaylistManifestDto>(content)
        val playlistName = dto.name?.takeIf { it.isNotBlank() } ?: fallbackName
        val tracks = dto.tracks.orEmpty().mapNotNull { item ->
            val url = (item.downloadUrl ?: item.streamUrl ?: item.url)?.trim()
                ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                ?: return@mapNotNull null

            val ext = inferExtension(url, item.mimeType)
            ExtractedPlaylistTrack(
                title = item.title?.takeIf { it.isNotBlank() } ?: "Untitled Track",
                artist = item.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                album = item.album?.takeIf { it.isNotBlank() } ?: playlistName,
                durationMs = (item.durationSeconds ?: 0L) * 1_000L,
                downloadUrl = url,
                mimeType = item.mimeType ?: inferMimeFromExtension(ext),
                fileExtension = ext
            )
        }
        require(tracks.isNotEmpty()) { "JSON playlist manifest contained no downloadable tracks." }
        return ExtractedPlaylist(name = playlistName, tracks = tracks)
    }

    private fun parseM3uManifest(content: String, fallbackName: String): ExtractedPlaylist {
        val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var pendingTitle = ""
        var pendingArtist = "Unknown Artist"
        var pendingDurationMs = 0L
        var playlistTitle = fallbackName
        val tracks = mutableListOf<ExtractedPlaylistTrack>()

        for (line in lines) {
            when {
                line.startsWith("#PLAYLIST:", ignoreCase = true) -> {
                    playlistTitle = line.substringAfter(":").trim().ifBlank { fallbackName }
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val info = line.substringAfter(":")
                    val secondsStr = info.substringBefore(",").trim()
                    val durationSec = secondsStr.toLongOrNull() ?: 0L
                    pendingDurationMs = durationSec.coerceAtLeast(0L) * 1_000L

                    val display = info.substringAfter(",", "").trim()
                    if (display.contains(" - ")) {
                        pendingArtist = display.substringBefore(" - ").trim().ifBlank { "Unknown Artist" }
                        pendingTitle = display.substringAfter(" - ").trim()
                    } else {
                        pendingArtist = "Unknown Artist"
                        pendingTitle = display
                    }
                }
                line.startsWith("#") -> Unit
                line.startsWith("http://", ignoreCase = true) ||
                    line.startsWith("https://", ignoreCase = true) -> {
                    val ext = inferExtension(line, null)
                    val title = pendingTitle.ifBlank {
                        line.substringAfterLast('/').substringBefore('?').substringBeforeLast('.')
                            .ifBlank { "Track ${tracks.size + 1}" }
                    }
                    tracks.add(
                        ExtractedPlaylistTrack(
                            title = title,
                            artist = pendingArtist,
                            album = playlistTitle,
                            durationMs = pendingDurationMs,
                            downloadUrl = line,
                            mimeType = inferMimeFromExtension(ext),
                            fileExtension = ext
                        )
                    )
                    pendingTitle = ""
                    pendingArtist = "Unknown Artist"
                    pendingDurationMs = 0L
                }
            }
        }

        require(tracks.isNotEmpty()) { "No valid HTTP track URLs found in playlist." }
        return ExtractedPlaylist(name = playlistTitle, tracks = tracks)
    }

    private fun inferExtension(url: String, mimeType: String?): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".flac") || mimeType?.contains("flac", true) == true -> "flac"
            path.endsWith(".opus") || mimeType?.contains("opus", true) == true -> "opus"
            path.endsWith(".wav") || mimeType?.contains("wav", true) == true -> "wav"
            path.endsWith(".m4a") || mimeType?.contains("mp4", true) == true -> "m4a"
            path.endsWith(".ogg") || mimeType?.contains("ogg", true) == true -> "ogg"
            else -> "mp3"
        }
    }

    private fun inferMimeFromExtension(ext: String): String = when (ext) {
        "flac" -> "audio/flac"
        "opus" -> "audio/opus"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        else -> "audio/mpeg"
    }
}

@Serializable
private data class PlaylistManifestDto(
    val name: String? = null,
    val tracks: List<PlaylistTrackDto>? = null
)

@Serializable
private data class PlaylistTrackDto(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Long? = null,
    @SerialName("download_url") val downloadUrl: String? = null,
    @SerialName("stream_url") val streamUrl: String? = null,
    val url: String? = null,
    @SerialName("mime_type") val mimeType: String? = null
)
