package com.hebigat.radio.data.remote

import com.hebigat.radio.data.cache.SmartTrackCacheManager
import com.hebigat.radio.data.local.db.MediaServerDao
import com.hebigat.radio.data.local.db.MediaServerEntity
import com.hebigat.radio.data.local.db.TrackDao
import com.hebigat.radio.data.subwave.SubwaveRepositoryImpl
import com.hebigat.radio.domain.model.MediaServer
import com.hebigat.radio.domain.model.ServerType
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.repository.MediaServerRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

class MediaServerRepositoryImpl(
    private val mediaServerDao: MediaServerDao,
    private val trackDao: TrackDao,
    private val openSubsonicClient: OpenSubsonicClient,
    private val jellyfinClient: JellyfinClient,
    private val cacheManager: SmartTrackCacheManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : MediaServerRepository {

    override fun observeServers(): Flow<List<MediaServer>> {
        return mediaServerDao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override fun observeRemoteTracks(): Flow<List<Track>> {
        return trackDao.observeRemoteTracks().map { list -> list.map { it.toDomain() } }
    }

    override suspend fun addAndAuthenticateServer(
        name: String,
        type: ServerType,
        baseUrl: String,
        username: String,
        password: String
    ): Result<MediaServer> = withContext(ioDispatcher) {
        runCatching {
            val normalizedUrl = SubwaveRepositoryImpl.normalizeBaseUrl(baseUrl)
            val trimmedName = name.trim().ifBlank {
                if (type == ServerType.OPENSUBSONIC) "OpenSubsonic Server" else "Jellyfin Server"
            }
            val trimmedUser = username.trim()
            require(trimmedUser.isNotEmpty()) { "Username is required." }

            val serverId = UUID.randomUUID().toString().take(12)
            val entity = when (type) {
                ServerType.OPENSUBSONIC -> {
                    openSubsonicClient.ping(normalizedUrl, trimmedUser, password).getOrThrow()
                    MediaServerEntity(
                        id = serverId,
                        name = trimmedName,
                        serverType = type.name,
                        baseUrl = normalizedUrl,
                        username = trimmedUser,
                        authSecret = password,
                        remoteUserId = "",
                        lastSyncedEpochMs = 0L
                    )
                }
                ServerType.JELLYFIN -> {
                    val auth = jellyfinClient.authenticate(normalizedUrl, trimmedUser, password).getOrThrow()
                    MediaServerEntity(
                        id = serverId,
                        name = trimmedName,
                        serverType = type.name,
                        baseUrl = normalizedUrl,
                        username = trimmedUser,
                        authSecret = auth.accessToken,
                        remoteUserId = auth.userId,
                        lastSyncedEpochMs = 0L
                    )
                }
            }

            mediaServerDao.upsert(entity)
            entity.toDomain()
        }
    }

    override suspend fun syncServerLibrary(serverId: String): Result<Int> = withContext(ioDispatcher) {
        runCatching {
            val server = mediaServerDao.getById(serverId)
                ?: error("Media server not found.")
            val type = runCatching { ServerType.valueOf(server.serverType) }
                .getOrDefault(ServerType.OPENSUBSONIC)

            val fetched = when (type) {
                ServerType.OPENSUBSONIC -> openSubsonicClient.fetchTracks(
                    serverId = server.id,
                    baseUrl = server.baseUrl,
                    username = server.username,
                    password = server.authSecret
                ).getOrThrow()

                ServerType.JELLYFIN -> jellyfinClient.fetchTracks(
                    serverId = server.id,
                    baseUrl = server.baseUrl,
                    userId = server.remoteUserId,
                    accessToken = server.authSecret
                ).getOrThrow()
            }

            trackDao.replaceServerTracks(server.id, fetched)
            mediaServerDao.updateLastSynced(server.id, System.currentTimeMillis())
            fetched.size
        }
    }

    override suspend fun deleteServer(serverId: String) = withContext(ioDispatcher) {
        trackDao.deleteServerTracks(serverId)
        mediaServerDao.deleteById(serverId)
    }

    override suspend fun clearTrackCache(): Long = withContext(ioDispatcher) {
        val freed = cacheManager.clearCache()
        trackDao.clearAllCachedFilePaths()
        freed
    }
}
