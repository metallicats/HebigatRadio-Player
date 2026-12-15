package com.hebigat.radio.data.subwave

import com.hebigat.radio.domain.model.DjRequestResult
import com.hebigat.radio.domain.model.ResolvedStream
import com.hebigat.radio.domain.model.StreamQualityPreference
import com.hebigat.radio.domain.model.SubwaveNowPlaying
import com.hebigat.radio.domain.model.SubwaveSession
import com.hebigat.radio.domain.repository.SubwaveRepository
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess

class SubwaveRepositoryImpl(
    private val httpClient: HttpClient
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
        val trimmedPrompt = prompt.trim()
        require(trimmedPrompt.isNotEmpty()) { "Request prompt cannot be empty." }

        val normalized = normalizeBaseUrl(baseUrl)
        val response = httpClient.post("$normalized/request") {
            contentType(ContentType.Application.Json)
            setBody(DjRequestBodyDto(prompt = trimmedPrompt))
        }
        val dto = runCatching { response.body<DjRequestResponseDto>() }
            .getOrElse { DjRequestResponseDto() }
        dto.toDomain(httpSuccess = response.status.isSuccess())
    }

    companion object {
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
