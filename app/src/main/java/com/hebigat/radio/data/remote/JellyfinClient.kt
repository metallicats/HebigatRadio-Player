package com.hebigat.radio.data.remote

import com.hebigat.radio.data.local.db.TrackEntity
import com.hebigat.radio.data.subwave.SubwaveRepositoryImpl
import com.hebigat.radio.domain.model.CachePolicy
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class JellyfinAuthResult(
    val accessToken: String,
    val userId: String
)

class JellyfinClient(
    private val httpClient: HttpClient
) {
    suspend fun authenticate(
        baseUrl: String,
        username: String,
        password: String
    ): Result<JellyfinAuthResult> = runCatching {
        val normalized = SubwaveRepositoryImpl.normalizeBaseUrl(baseUrl)
        val response = httpClient.post("$normalized/Users/AuthenticateByName") {
            header("X-Emby-Authorization", AUTH_HEADER)
            contentType(ContentType.Application.Json)
            setBody(JellyfinAuthRequestDto(username = username, pw = password))
        }
        require(response.status.isSuccess()) {
            "Jellyfin login failed: HTTP ${response.status.value}"
        }
        val dto = response.body<JellyfinAuthResponseDto>()
        val token = dto.accessToken?.takeIf { it.isNotBlank() }
            ?: error("Jellyfin response missing AccessToken")
        val userId = dto.user?.id?.takeIf { it.isNotBlank() }
            ?: error("Jellyfin response missing User.Id")
        JellyfinAuthResult(accessToken = token, userId = userId)
    }

    suspend fun fetchTracks(
        serverId: String,
        baseUrl: String,
        userId: String,
        accessToken: String,
        limit: Int = 500
    ): Result<List<TrackEntity>> = runCatching {
        val normalized = SubwaveRepositoryImpl.normalizeBaseUrl(baseUrl)
        val syncedAt = System.currentTimeMillis()
        val response = httpClient.get("$normalized/Users/$userId/Items") {
            header("X-Emby-Token", accessToken)
            parameter("IncludeItemTypes", "Audio")
            parameter("Recursive", "true")
            parameter("Fields", "MediaSources,Path")
            parameter("Limit", limit)
        }
        require(response.status.isSuccess()) {
            "Jellyfin library sync failed: HTTP ${response.status.value}"
        }
        val body = response.body<JellyfinItemsResponseDto>()
        body.items.orEmpty().map { item ->
            val streamUrl = buildDirectStreamUrl(normalized, item.id, accessToken)
            val artworkUrl = buildArtworkUrl(normalized, item.id, accessToken)
            val mediaSource = item.mediaSources?.firstOrNull()
            val audioStream = mediaSource?.mediaStreams?.firstOrNull {
                it.type.equals("Audio", ignoreCase = true)
            }
            val durationMs = (item.runTimeTicks ?: 0L) / 10_000L

            TrackEntity(
                id = "remote:$serverId:${item.id}",
                title = item.name?.takeIf { it.isNotBlank() } ?: "Unknown Title",
                artist = item.artists?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: item.albumArtist?.takeIf { it.isNotBlank() }
                    ?: "Unknown Artist",
                album = item.album?.takeIf { it.isNotBlank() } ?: "Unknown Album",
                durationMs = durationMs.coerceAtLeast(0L),
                artworkUri = artworkUrl,
                folderPath = item.path?.substringBeforeLast('/', "").orEmpty(),
                mimeType = inferMime(mediaSource?.container ?: audioStream?.codec),
                sourceType = TrackEntity.SOURCE_REMOTE,
                contentUri = streamUrl,
                filePath = item.path.orEmpty(),
                sampleRate = audioStream?.sampleRate ?: 0,
                bitDepth = audioStream?.bitDepth ?: 0,
                lastScannedEpochMs = syncedAt,
                serverId = serverId,
                remoteTrackId = item.id,
                streamUrl = streamUrl,
                cachedFilePath = null,
                cachePolicy = CachePolicy.PRECACHE_NEXT.name
            )
        }
    }

    companion object {
        private const val AUTH_HEADER =
            """MediaBrowser Client="HebigatRadio", Device="Android", DeviceId="hebigat-android", Version="2.0.0""""

        fun buildDirectStreamUrl(baseUrl: String, itemId: String, accessToken: String): String {
            val encodedToken = URLEncoder.encode(accessToken, StandardCharsets.UTF_8.name())
            return "$baseUrl/Items/$itemId/Download?api_key=$encodedToken"
        }

        fun buildArtworkUrl(baseUrl: String, itemId: String, accessToken: String): String {
            val encodedToken = URLEncoder.encode(accessToken, StandardCharsets.UTF_8.name())
            return "$baseUrl/Items/$itemId/Images/Primary?api_key=$encodedToken"
        }

        private fun inferMime(containerOrCodec: String?): String = when (containerOrCodec?.lowercase()) {
            "flac" -> "audio/flac"
            "mp3" -> "audio/mpeg"
            "opus" -> "audio/opus"
            "wav" -> "audio/wav"
            "alac", "aac", "m4a" -> "audio/mp4"
            "ogg", "vorbis" -> "audio/ogg"
            else -> "audio/*"
        }
    }
}

@Serializable
private data class JellyfinAuthRequestDto(
    @SerialName("Username") val username: String,
    @SerialName("Pw") val pw: String
)

@Serializable
private data class JellyfinAuthResponseDto(
    @SerialName("AccessToken") val accessToken: String? = null,
    @SerialName("User") val user: JellyfinUserDto? = null
)

@Serializable
private data class JellyfinUserDto(
    @SerialName("Id") val id: String? = null
)

@Serializable
private data class JellyfinItemsResponseDto(
    @SerialName("Items") val items: List<JellyfinAudioItemDto>? = null
)

@Serializable
private data class JellyfinAudioItemDto(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String? = null,
    @SerialName("Album") val album: String? = null,
    @SerialName("AlbumArtist") val albumArtist: String? = null,
    @SerialName("Artists") val artists: List<String>? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("Path") val path: String? = null,
    @SerialName("MediaSources") val mediaSources: List<JellyfinMediaSourceDto>? = null
)

@Serializable
private data class JellyfinMediaSourceDto(
    @SerialName("Container") val container: String? = null,
    @SerialName("MediaStreams") val mediaStreams: List<JellyfinMediaStreamDto>? = null
)

@Serializable
private data class JellyfinMediaStreamDto(
    @SerialName("Type") val type: String? = null,
    @SerialName("Codec") val codec: String? = null,
    @SerialName("SampleRate") val sampleRate: Int? = null,
    @SerialName("BitDepth") val bitDepth: Int? = null
)
