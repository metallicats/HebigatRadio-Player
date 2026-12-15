package com.hebigat.radio.domain.repository

import com.hebigat.radio.domain.model.MediaServer
import com.hebigat.radio.domain.model.ServerType
import com.hebigat.radio.domain.model.Track
import kotlinx.coroutines.flow.Flow

interface MediaServerRepository {
    fun observeServers(): Flow<List<MediaServer>>
    fun observeRemoteTracks(): Flow<List<Track>>

    suspend fun addAndAuthenticateServer(
        name: String,
        type: ServerType,
        baseUrl: String,
        username: String,
        password: String
    ): Result<MediaServer>

    suspend fun syncServerLibrary(serverId: String): Result<Int>

    suspend fun deleteServer(serverId: String)

    suspend fun clearTrackCache(): Long
}
