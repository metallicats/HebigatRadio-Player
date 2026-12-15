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

interface SubwaveRepository {
    suspend fun resolveStreamUrl(
        baseUrl: String,
        preference: StreamQualityPreference = StreamQualityPreference.AUTO_FLAC_FALLBACK
    ): Result<ResolvedStream>

    suspend fun fetchNowPlaying(baseUrl: String): Result<SubwaveNowPlaying>
    suspend fun fetchSession(baseUrl: String): Result<SubwaveSession>
    suspend fun submitDjRequest(baseUrl: String, prompt: String): Result<DjRequestResult>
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
                    httpClient.head(flacUrl).status.isSuccess()
                }.getOrDefault(false)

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
        val response = httpClient.get("$normalized/now-playing")
        require(response.status.isSuccess()) {
            "GET /now-playing failed with HTTP ${response.status.value}"
        }
        response.body<NowPlayingDto>().toDomain(normalized)
    }

    override suspend fun fetchSession(baseUrl: String): Result<SubwaveSession> = runCatching {
        val normalized = normalizeBaseUrl(baseUrl)
        val response = httpClient.get("$normalized/session")
        require(response.status.isSuccess()) {
            "GET /session failed with HTTP ${response.status.value}"
        }
        response.body<SessionDto>().toDomain()
    }

    override suspend fun submitDjRequest(
        baseUrl: String,
        prompt: String
    ): Result<DjRequestResult> = runCatching {
        val trimmed = prompt.trim()
        require(trimmed.isNotEmpty()) { "Request prompt cannot be empty." }

        val normalized = normalizeBaseUrl(baseUrl)
        val response = httpClient.post("$normalized/request") {
            contentType(ContentType.Application.Json)
            setBody(DjRequestBodyDto(prompt = trimmed))
        }
        val dto = runCatching { response.body<DjRequestResponseDto>() }
            .getOrElse { DjRequestResponseDto() }
        dto.toDomain(httpSuccess = response.status.isSuccess())
    }

    companion object {
        const val DEFAULT_SUBWAVE_URL = "https://radio.didaskitchen.com"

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
private data class NowPlayingDto(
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
            rawArtwork.startsWith("http://", true) || rawArtwork.startsWith("https://", true) -> rawArtwork
            rawArtwork.startsWith("/") -> "$baseUrl$rawArtwork"
            else -> "$baseUrl/$rawArtwork"
        }
        return SubwaveNowPlaying(
            title = title?.takeIf { it.isNotBlank() } ?: "Live Broadcast",
            artist = artist?.takeIf { it.isNotBlank() } ?: "Hebigat Radio",
            album = album.orEmpty(),
            artworkUrl = resolvedArtwork,
            stationBadge = stationNameSnake ?: stationName ?: station ?: "HEBIGAT RADIO LIVE",
            isLive = isLiveSnake ?: isLive ?: true,
            format = format
        )
    }
}

@Serializable
private data class DjTranscriptEntryDto(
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
private data class SessionDto(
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
        val raw = transcript ?: messages ?: entries ?: emptyList()
        return SubwaveSession(
            stationBadge = stationBadgeSnake ?: stationBadge ?: station ?: "HEBIGAT RADIO LIVE",
            djName = djNameSnake ?: djName ?: "AI DJ",
            entries = raw.mapIndexed { idx, dto -> dto.toDomain(idx) }.filter { it.message.isNotBlank() }
        )
    }
}

@Serializable
private data class DjRequestBodyDto(val prompt: String)

@Serializable
private data class DjRequestResponseDto(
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
