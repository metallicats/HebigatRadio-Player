package com.hebigat.radio.domain.repository

import com.hebigat.radio.domain.model.DjRequestResult
import com.hebigat.radio.domain.model.ResolvedStream
import com.hebigat.radio.domain.model.StreamQualityPreference
import com.hebigat.radio.domain.model.SubwaveNowPlaying
import com.hebigat.radio.domain.model.SubwaveSession

interface SubwaveRepository {
    suspend fun resolveStreamUrl(
        baseUrl: String,
        preference: StreamQualityPreference = StreamQualityPreference.AUTO_FLAC_FALLBACK
    ): Result<ResolvedStream>

    suspend fun fetchNowPlaying(baseUrl: String): Result<SubwaveNowPlaying>

    suspend fun fetchSession(baseUrl: String): Result<SubwaveSession>

    suspend fun submitDjRequest(baseUrl: String, prompt: String): Result<DjRequestResult>
}
