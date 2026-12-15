package com.hebigat.radio.data.remote

import com.hebigat.radio.data.local.db.TrackEntity
import com.hebigat.radio.data.subwave.SubwaveRepositoryImpl
import com.hebigat.radio.domain.model.CachePolicy
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

class OpenSubsonicClient(
    private val httpClient: HttpClient
) {
    suspend fun ping(baseUrl: String, username: String, password: String): Result<Unit> = runCatching {
        val normalized = SubwaveRepositoryImpl.normalizeBaseUrl(baseUrl)
        val salt = generateSalt()
        val token = md5Hex(password + salt)

        val response = httpClient.get("$normalized/rest/ping.view") {
            parameter("u", username)
            parameter("t", token)
            parameter("s", salt)
            parameter("v", API_VERSION)
            parameter("c", CLIENT_NAME)
            parameter("f", "json")
        }
        require(response.status.isSuccess()) { "OpenSubsonic ping failed: HTTP ${response.status.value}" }
        val envelope = response.body<SubsonicEnvelopeDto>()
        val body = envelope.response ?: error("Invalid OpenSubsonic response")
        require(body.status.equals("ok", ignoreCase = true)) {
            body.error?.message ?: "OpenSubsonic authentication failed"
        }
    }

    suspend fun fetchTracks(
        serverId: String,
        baseUrl: String,
        username: String,
        password: String,
        songCount: Int = 500
    ): Result<List<TrackEntity>> = runCatching {
        val normalized = SubwaveRepositoryImpl.normalizeBaseUrl(baseUrl)
        val salt = generateSalt()
        val token = md5Hex(password + salt)
        val syncedAt = System.currentTimeMillis()

        val response = httpClient.get("$normalized/rest/search3.view") {
            parameter("query", "")
            parameter("artistCount", 0)
            parameter("albumCount", 0)
            parameter("songCount", songCount)
            parameter("u", username)
            parameter("t", token)
            parameter("s", salt)
            parameter("v", API_VERSION)
            parameter("c", CLIENT_NAME)
            parameter("f", "json")
        }
        require(response.status.isSuccess()) { "OpenSubsonic sync failed: HTTP ${response.status.value}" }
        val envelope = response.body<SubsonicEnvelopeDto>()
        val body = envelope.response ?: error("Invalid OpenSubsonic search3 response")
        require(body.status.equals("ok", ignoreCase = true)) {
            body.error?.message ?: "OpenSubsonic sync error"
        }

        val songs = body.searchResult3?.song.orEmpty()
        songs.map { song ->
            val streamUrl = buildStreamUrl(normalized, song.id, username, token, salt)
            val coverArt = song.coverArt?.takeIf { it.isNotBlank() }?.let { artId ->
                buildCoverArtUrl(normalized, artId, username, token, salt)
            }
            TrackEntity(
                id = "remote:$serverId:${song.id}",
                title = song.title?.takeIf { it.isNotBlank() } ?: "Unknown Title",
                artist = song.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                album = song.album?.takeIf { it.isNotBlank() } ?: "Unknown Album",
                durationMs = (song.duration ?: 0L) * 1_000L,
                artworkUri = coverArt,
                folderPath = song.path?.substringBeforeLast('/', "").orEmpty(),
                mimeType = song.contentType ?: inferMimeFromSuffix(song.suffix),
                sourceType = TrackEntity.SOURCE_REMOTE,
                contentUri = streamUrl,
                filePath = song.path.orEmpty(),
                sampleRate = song.samplingRate ?: 0,
                bitDepth = song.bitDepth ?: 0,
                lastScannedEpochMs = syncedAt,
                serverId = serverId,
                remoteTrackId = song.id,
                streamUrl = streamUrl,
                cachedFilePath = null,
                cachePolicy = CachePolicy.PRECACHE_NEXT.name
            )
        }
    }

    companion object {
        const val API_VERSION = "1.16.1"
        const val CLIENT_NAME = "HebigatRadio"

        fun generateSalt(): String = UUID.randomUUID().toString().replace("-", "").take(12)

        fun md5Hex(input: String): String {
            val digest = MessageDigest.getInstance("MD5")
                .digest(input.toByteArray(StandardCharsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun buildStreamUrl(
            baseUrl: String,
            songId: String,
            username: String,
            token: String,
            salt: String
        ): String {
            val encodedId = encode(songId)
            val encodedUser = encode(username)
            return "$baseUrl/rest/stream.view?id=$encodedId&format=raw&u=$encodedUser&t=$token&s=$salt&v=$API_VERSION&c=$CLIENT_NAME"
        }

        fun buildCoverArtUrl(
            baseUrl: String,
            coverArtId: String,
            username: String,
            token: String,
            salt: String
        ): String {
            val encodedId = encode(coverArtId)
            val encodedUser = encode(username)
            return "$baseUrl/rest/getCoverArt.view?id=$encodedId&u=$encodedUser&t=$token&s=$salt&v=$API_VERSION&c=$CLIENT_NAME"
        }

        private fun encode(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name())

        private fun inferMimeFromSuffix(suffix: String?): String = when (suffix?.lowercase()) {
            "flac" -> "audio/flac"
            "mp3" -> "audio/mpeg"
            "opus" -> "audio/opus"
            "wav" -> "audio/wav"
            "m4a", "aac" -> "audio/mp4"
            "ogg" -> "audio/ogg"
            else -> "audio/*"
        }
    }
}

@Serializable
private data class SubsonicEnvelopeDto(
    @SerialName("subsonic-response") val response: SubsonicResponseDto? = null
)

@Serializable
private data class SubsonicResponseDto(
    val status: String? = null,
    val error: SubsonicErrorDto? = null,
    val searchResult3: SubsonicSearchResult3Dto? = null
)

@Serializable
private data class SubsonicErrorDto(
    val code: Int? = null,
    val message: String? = null
)

@Serializable
private data class SubsonicSearchResult3Dto(
    val song: List<SubsonicSongDto>? = null
)

@Serializable
private data class SubsonicSongDto(
    val id: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val duration: Long? = null,
    val coverArt: String? = null,
    val contentType: String? = null,
    val suffix: String? = null,
    val path: String? = null,
    val samplingRate: Int? = null,
    val bitDepth: Int? = null
)
