package com.music.bitchord.data.subwave

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

interface SubwaveRepository {
    suspend fun resolveStreamUrl(
        baseUrl: String,
        preference: StreamQualityPreference = StreamQualityPreference.AUTO_FLAC_FALLBACK
    ): Result<ResolvedStream>

    suspend fun fetchNowPlaying(baseUrl: String): Result<SubwaveNowPlaying>
    suspend fun fetchSession(baseUrl: String): Result<SubwaveSession>
    suspend fun submitDjRequest(baseUrl: String, prompt: String, requesterName: String = ""): Result<DjRequestResult>
    suspend fun pollDjRequest(baseUrl: String, requestId: String): Result<DjRequestResult>
}

class SubwaveRepositoryImpl(
    private val httpClient: HttpClient = defaultHttpClient()
) : SubwaveRepository {

    override suspend fun resolveStreamUrl(
        baseUrl: String,
        preference: StreamQualityPreference
    ): Result<ResolvedStream> = runCatching {
        val normalized = normalizeBaseUrl(baseUrl)
        val flacUrl = "$normalized/stream.flac"
        val mp3Url = "$normalized/stream.mp3"

        when (preference) {
            StreamQualityPreference.FLAC_ONLY -> ResolvedStream(
                streamUrl = flacUrl,
                mimeType = "audio/flac",
                formatLabel = "FLAC LIVE"
            )
            StreamQualityPreference.MP3_ONLY -> ResolvedStream(
                streamUrl = mp3Url,
                mimeType = "audio/mpeg",
                formatLabel = "MP3 LIVE"
            )
            StreamQualityPreference.AUTO_FLAC_FALLBACK -> {
                val flacAvailable = runCatching {
                    val npResp = httpClient.get("$normalized/api/now-playing")
                    if (npResp.status.isSuccess()) {
                        npResp.body<NowPlayingEnvelopeDto>().stream?.flacEnabled == true
                    } else {
                        httpClient.head(flacUrl).status.isSuccess()
                    }
                }.getOrElse {
                    runCatching { httpClient.head(flacUrl).status.isSuccess() }.getOrDefault(false)
                }

                if (flacAvailable) {
                    ResolvedStream(
                        streamUrl = flacUrl,
                        mimeType = "audio/flac",
                        formatLabel = "FLAC LIVE"
                    )
                } else {
                    ResolvedStream(
                        streamUrl = mp3Url,
                        mimeType = "audio/mpeg",
                        formatLabel = "MP3 LIVE"
                    )
                }
            }
        }
    }

    override suspend fun fetchNowPlaying(baseUrl: String): Result<SubwaveNowPlaying> = runCatching {
        val normalized = normalizeBaseUrl(baseUrl)
        val response = httpClient.get("$normalized/api/now-playing")
        require(response.status.isSuccess()) {
            "GET /api/now-playing failed with HTTP ${response.status.value}"
        }
        response.body<NowPlayingEnvelopeDto>().toDomain(normalized)
    }

    override suspend fun fetchSession(baseUrl: String): Result<SubwaveSession> = runCatching {
        val normalized = normalizeBaseUrl(baseUrl)
        val response = httpClient.get("$normalized/api/session")
        require(response.status.isSuccess()) {
            "GET /api/session failed with HTTP ${response.status.value}"
        }
        response.body<SessionEnvelopeDto>().toDomain()
    }

    override suspend fun submitDjRequest(
        baseUrl: String,
        prompt: String,
        requesterName: String
    ): Result<DjRequestResult> = runCatching {
        val trimmed = prompt.trim()
        require(trimmed.isNotEmpty()) { "Request prompt cannot be empty." }

        val normalized = normalizeBaseUrl(baseUrl)
        val response = httpClient.post("$normalized/api/request") {
            contentType(ContentType.Application.Json)
            setBody(
                DjRequestBodyDto(
                    text = trimmed,
                    name = requesterName.trim()
                )
            )
        }
        val dto = runCatching { response.body<DjRequestResponseDto>() }
            .getOrElse { DjRequestResponseDto() }
        dto.toDomain(httpSuccess = response.status.isSuccess())
    }

    override suspend fun pollDjRequest(
        baseUrl: String,
        requestId: String
    ): Result<DjRequestResult> = runCatching {
        val normalized = normalizeBaseUrl(baseUrl)
        val encodedId = URLEncoder.encode(requestId, StandardCharsets.UTF_8.name())
        val response = httpClient.get("$normalized/api/request/$encodedId")
        val dto = runCatching { response.body<DjRequestResponseDto>() }
            .getOrElse { DjRequestResponseDto(status = "unknown") }
        dto.toDomain(httpSuccess = response.status.isSuccess())
    }

    companion object {
        const val DEFAULT_SUBWAVE_URL = "https://radio.hebigat.com"
        const val LEGACY_SUBWAVE_URL = "https://radio.didaskitchen.com"

        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        isLenient = true
                        explicitNulls = false
                    }
                )
            }
        }

        fun normalizeBaseUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim().trimEnd('/')
            require(trimmed.isNotEmpty()) { "SUB/WAVE server URL is not configured." }
            return if (
                trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }
    }
}

@Serializable
private data class NowPlayingTrackDto(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("subsonic_id") val subsonicId: String? = null
)

@Serializable
private data class DjPublicDto(
    val name: String? = null,
    val station: String? = null
)

@Serializable
private data class ActiveShowDto(
    val name: String? = null
)

@Serializable
private data class StreamInfoDto(
    val mount: String? = null,
    val format: String? = null,
    val flacEnabled: Boolean? = null
)

@Serializable
private data class NowPlayingEnvelopeDto(
    val nowPlaying: NowPlayingTrackDto? = null,
    val dj: DjPublicDto? = null,
    val activeShow: ActiveShowDto? = null,
    val streamOnline: Boolean? = null,
    val stream: StreamInfoDto? = null,
    // Flat fallback fields
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("artwork_url") val artworkUrlSnake: String? = null,
    val artworkUrl: String? = null,
    val station: String? = null
) {
    fun toDomain(baseUrl: String): SubwaveNowPlaying {
        val track = nowPlaying
        val subsonicId = track?.subsonicId?.takeIf { it.isNotBlank() }
        val resolvedArtwork = when {
            subsonicId != null -> "$baseUrl/api/cover/${URLEncoder.encode(subsonicId, StandardCharsets.UTF_8.name())}"
            !artworkUrlSnake.isNullOrBlank() -> resolveUrl(baseUrl, artworkUrlSnake)
            !artworkUrl.isNullOrBlank() -> resolveUrl(baseUrl, artworkUrl)
            else -> null
        }

        val badgeParts = listOfNotNull(
            dj?.station?.takeIf { it.isNotBlank() } ?: station?.takeIf { it.isNotBlank() } ?: "HEBIGAT RADIO",
            activeShow?.name?.takeIf { it.isNotBlank() }
        )

        return SubwaveNowPlaying(
            title = track?.title?.takeIf { it.isNotBlank() }
                ?: title?.takeIf { it.isNotBlank() }
                ?: "Live Broadcast",
            artist = track?.artist?.takeIf { it.isNotBlank() }
                ?: artist?.takeIf { it.isNotBlank() }
                ?: "Hebigat Radio",
            album = track?.album ?: album.orEmpty(),
            artworkUrl = resolvedArtwork,
            stationBadge = badgeParts.joinToString(" • "),
            isLive = streamOnline ?: true,
            format = stream?.format
        )
    }

    private fun resolveUrl(baseUrl: String, raw: String): String = when {
        raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
        raw.startsWith("/") -> "$baseUrl$raw"
        else -> "$baseUrl/$raw"
    }
}

@Serializable
private data class SessionInfoDto(
    val id: String? = null,
    val show: String? = null
)

@Serializable
private data class SessionTurnDto(
    val id: String? = null,
    val t: JsonElement? = null,
    val role: String? = null,
    val speaker: String? = null,
    val kind: String? = null,
    val text: String? = null,
    val message: String? = null,
    val timestamp: String? = null
) {
    fun toDomain(index: Int): DjTranscriptEntry {
        val content = (text ?: message).orEmpty().trim()
        val speakerLabel = speaker?.takeIf { it.isNotBlank() }
            ?: when (role?.lowercase()) {
                "dj", "segment" -> "DJ Booth"
                "track" -> "On Air"
                "system" -> "Station"
                else -> role?.replaceFirstChar { it.uppercase() } ?: "DJ Booth"
            }
        val ts = timestamp?.takeIf { it.isNotBlank() }
            ?: (t as? JsonPrimitive)?.content?.take(16).orEmpty()
        return DjTranscriptEntry(
            id = id?.takeIf { it.isNotBlank() } ?: "turn-$index-${content.hashCode()}",
            speaker = speakerLabel,
            message = content,
            timestamp = ts
        )
    }
}

@Serializable
private data class SessionEnvelopeDto(
    val session: SessionInfoDto? = null,
    @SerialName("dj_name") val djNameSnake: String? = null,
    val djName: String? = null,
    val messages: List<SessionTurnDto>? = null,
    val transcript: List<SessionTurnDto>? = null,
    val entries: List<SessionTurnDto>? = null
) {
    fun toDomain(): SubwaveSession {
        val raw = messages ?: transcript ?: entries ?: emptyList()
        return SubwaveSession(
            stationBadge = session?.show?.takeIf { it.isNotBlank() } ?: "HEBIGAT RADIO LIVE",
            djName = djNameSnake ?: djName ?: session?.show ?: "DJ Booth",
            entries = raw
                .mapIndexed { idx, dto -> dto.toDomain(idx) }
                .filter { it.message.isNotBlank() }
                .takeLast(40)
                .reversed()
        )
    }
}

@Serializable
private data class DjRequestBodyDto(
    val text: String,
    val name: String = ""
)

@Serializable
private data class RequestTrackDto(
    val title: String? = null,
    val artist: String? = null
)

@Serializable
private data class DjRequestResponseDto(
    val success: Boolean? = null,
    val accepted: Boolean? = null,
    val ok: Boolean? = null,
    val pending: Boolean? = null,
    val requestId: String? = null,
    val ack: String? = null,
    val outcome: String? = null,
    val status: String? = null,
    val message: String? = null,
    val reply: String? = null,
    val track: RequestTrackDto? = null,
    @SerialName("queue_position") val queuePositionSnake: Int? = null,
    val queuePosition: Int? = null
) {
    fun toDomain(httpSuccess: Boolean): DjRequestResult {
        val isAccepted = success ?: accepted ?: ok ?: (status == "resolved" || status == "pending" || httpSuccess)
        val matchedTrack = track?.let { t ->
            listOfNotNull(t.title?.takeIf { it.isNotBlank() }, t.artist?.takeIf { it.isNotBlank() })
                .joinToString(" — ")
        }?.takeIf { it.isNotBlank() }

        val statusText = when {
            !ack.isNullOrBlank() && matchedTrack != null -> "$ack ($matchedTrack)"
            !ack.isNullOrBlank() -> ack
            !reply.isNullOrBlank() -> reply
            !message.isNullOrBlank() -> message
            matchedTrack != null -> "Queued in the booth: $matchedTrack"
            pending == true || status == "pending" -> "Request received — DJ is digging for your track..."
            isAccepted -> "Request sent to the booth!"
            else -> "Request could not be queued."
        }

        return DjRequestResult(
            accepted = isAccepted,
            statusMessage = statusText,
            queuePosition = queuePosition ?: queuePositionSnake,
            requestId = requestId,
            pending = pending == true || status == "pending",
            status = status
        )
    }
}
