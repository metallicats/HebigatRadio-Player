package com.music.bitchord.data.mediaserver

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.music.bitchord.data.subwave.SubwaveRepositoryImpl
import com.music.bitchord.playback.toMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

data class MediaServersUiState(
    val servers: List<MediaServerConfig> = emptyList(),
    val tracks: List<RemoteServerTrack> = emptyList(),
    val searchQuery: String = "",
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val cachedCount: Int
        get() = tracks.count { it.isCached }

    val filteredTracks: List<RemoteServerTrack>
        get() {
            val q = searchQuery.trim()
            if (q.isEmpty()) return tracks
            return tracks.filter {
                it.title.contains(q, true) ||
                    it.artist.contains(q, true) ||
                    it.album.contains(q, true)
            }
        }
}

/**
 * Singleton StateFlow manager for OpenSubsonic (Navidrome) & Jellyfin servers.
 * Persists server configs & synced catalog locally, plays queues through ReChord's Media3 + Bit-Perfect
 * pipeline, and automatically pre-caches the next 2 tracks in the queue.
 */
object MediaServerController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val openSubsonicClient = OpenSubsonicClient()
    private val jellyfinClient = JellyfinClient()

    private val _state = MutableStateFlow(MediaServersUiState())
    val state: StateFlow<MediaServersUiState> = _state.asStateFlow()

    private var serversFile: File? = null
    private var tracksFile: File? = null
    private var cacheManager: SmartTrackCacheManager? = null
    private var activeQueue: List<RemoteServerTrack> = emptyList()
    private var precacheJob: Job? = null
    private var attachedController: MediaController? = null

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val ctrl = attachedController ?: return
            if (activeQueue.isNotEmpty() && mediaItem?.mediaId?.startsWith("remote:") == true) {
                triggerPrecache(ctrl.currentMediaItemIndex)
            }
        }
    }

    fun init(context: Context) {
        if (cacheManager != null) return
        val appCtx = context.applicationContext
        val dir = File(appCtx.filesDir, "hebigat_media_servers").apply { mkdirs() }
        serversFile = File(dir, "servers.json")
        tracksFile = File(dir, "tracks.json")
        cacheManager = SmartTrackCacheManager(
            cacheRootDir = File(appCtx.cacheDir, "hebigat_server_cache"),
            onTrackCached = { trackId -> markTrackCached(trackId) }
        )

        scope.launch {
            val loadedServers = withContext(Dispatchers.IO) { readServers() }
            val loadedTracks = withContext(Dispatchers.IO) { readTracks() }
            val mgr = cacheManager
            val tracksWithCacheState = loadedTracks.map { t ->
                t.copy(isCached = mgr?.isCached(t) == true)
            }
            _state.update {
                it.copy(servers = loadedServers, tracks = tracksWithCacheState)
            }
        }
    }

    fun attachController(controller: MediaController?) {
        if (attachedController === controller) return
        attachedController?.removeListener(playerListener)
        attachedController = controller
        controller?.addListener(playerListener)
    }

    fun onSearchQueryChanged(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun addServer(
        name: String,
        type: MediaServerType,
        baseUrl: String,
        username: String,
        password: String
    ) {
        if (_state.value.isBusy) return
        scope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    errorMessage = null,
                    statusMessage = "Authenticating with ${type.label}..."
                )
            }
            runCatching {
                val normalized = SubwaveRepositoryImpl.normalizeBaseUrl(baseUrl)
                val trimmedUser = username.trim()
                require(trimmedUser.isNotEmpty()) { "Username is required." }
                val trimmedName = name.trim().ifBlank { type.label }
                val id = UUID.randomUUID().toString().take(12)

                when (type) {
                    MediaServerType.OPENSUBSONIC -> {
                        openSubsonicClient.ping(normalized, trimmedUser, password).getOrThrow()
                        MediaServerConfig(
                            id = id,
                            name = trimmedName,
                            type = type,
                            baseUrl = normalized,
                            username = trimmedUser,
                            authSecret = password
                        )
                    }
                    MediaServerType.JELLYFIN -> {
                        val auth = jellyfinClient.authenticate(normalized, trimmedUser, password).getOrThrow()
                        MediaServerConfig(
                            id = id,
                            name = trimmedName,
                            type = type,
                            baseUrl = normalized,
                            username = trimmedUser,
                            authSecret = auth.accessToken,
                            remoteUserId = auth.userId
                        )
                    }
                }
            }.onSuccess { server ->
                val updatedServers = _state.value.servers + server
                _state.update {
                    it.copy(
                        servers = updatedServers,
                        statusMessage = "Connected to ${server.name}. Syncing library..."
                    )
                }
                withContext(Dispatchers.IO) { writeServers(updatedServers) }
                syncServerInternal(server)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = null,
                        errorMessage = err.message ?: "Authentication failed"
                    )
                }
            }
        }
    }

    fun syncServer(serverId: String) {
        if (_state.value.isBusy) return
        val server = _state.value.servers.firstOrNull { it.id == serverId } ?: return
        scope.launch {
            _state.update {
                it.copy(isBusy = true, errorMessage = null, statusMessage = "Syncing ${server.name}...")
            }
            syncServerInternal(server)
        }
    }

    fun deleteServer(serverId: String) {
        scope.launch {
            val remainingServers = _state.value.servers.filterNot { it.id == serverId }
            val remainingTracks = _state.value.tracks.filterNot { it.serverId == serverId }
            _state.update {
                it.copy(
                    servers = remainingServers,
                    tracks = remainingTracks,
                    statusMessage = "Removed media server"
                )
            }
            withContext(Dispatchers.IO) {
                writeServers(remainingServers)
                writeTracks(remainingTracks)
            }
        }
    }

    fun clearCache() {
        scope.launch {
            val freed = cacheManager?.clearCache() ?: 0L
            val clearedTracks = _state.value.tracks.map { it.copy(isCached = false) }
            val freedMb = freed / (1024.0 * 1024.0)
            _state.update {
                it.copy(
                    tracks = clearedTracks,
                    statusMessage = "Cleared %.1f MB of cached audio".format(freedMb)
                )
            }
        }
    }

    fun playTracks(
        controller: MediaController?,
        tracks: List<RemoteServerTrack>,
        startIndex: Int
    ) {
        val ctrl = controller ?: attachedController ?: return
        if (tracks.isEmpty()) return
        attachController(ctrl)

        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        activeQueue = tracks
        val mgr = cacheManager
        val mediaItems = tracks.map { track ->
            val uri = mgr?.resolvePlaybackUri(track) ?: track.streamUrl
            track.toSong(uri).toMediaItem()
        }

        ctrl.setMediaItems(mediaItems, safeIndex, 0L)
        ctrl.prepare()
        ctrl.play()
        triggerPrecache(safeIndex)
    }

    private fun triggerPrecache(currentIndex: Int) {
        val mgr = cacheManager ?: return
        val snapshot = activeQueue
        if (snapshot.isEmpty()) return
        precacheJob?.cancel()
        precacheJob = scope.launch {
            mgr.precacheUpcoming(snapshot, currentIndex = currentIndex, lookahead = 2)
        }
    }

    private fun markTrackCached(trackId: String) {
        _state.update { current ->
            current.copy(
                tracks = current.tracks.map { t ->
                    if (t.id == trackId) t.copy(isCached = true) else t
                }
            )
        }
    }

    private suspend fun syncServerInternal(server: MediaServerConfig) {
        val fetchedResult = when (server.type) {
            MediaServerType.OPENSUBSONIC -> openSubsonicClient.fetchTracks(
                serverId = server.id,
                baseUrl = server.baseUrl,
                username = server.username,
                password = server.authSecret
            )
            MediaServerType.JELLYFIN -> jellyfinClient.fetchTracks(
                serverId = server.id,
                baseUrl = server.baseUrl,
                userId = server.remoteUserId,
                accessToken = server.authSecret
            )
        }

        fetchedResult.onSuccess { fetched ->
            val mgr = cacheManager
            val withCache = fetched.map { it.copy(isCached = mgr?.isCached(it) == true) }
            val mergedTracks = _state.value.tracks.filterNot { it.serverId == server.id } + withCache
            val updatedServers = _state.value.servers.map {
                if (it.id == server.id) it.copy(lastSyncedEpochMs = System.currentTimeMillis()) else it
            }
            _state.update {
                it.copy(
                    servers = updatedServers,
                    tracks = mergedTracks,
                    isBusy = false,
                    statusMessage = "Synced ${fetched.size} tracks from ${server.name}"
                )
            }
            withContext(Dispatchers.IO) {
                writeServers(updatedServers)
                writeTracks(mergedTracks)
            }
        }.onFailure { err ->
            _state.update {
                it.copy(
                    isBusy = false,
                    statusMessage = null,
                    errorMessage = "Sync failed: ${err.message ?: "Unknown error"}"
                )
            }
        }
    }

    private fun readServers(): List<MediaServerConfig> = runCatching {
        val f = serversFile ?: return emptyList()
        if (!f.exists()) return emptyList()
        json.decodeFromString<List<MediaServerConfig>>(f.readText())
    }.getOrDefault(emptyList())

    private fun writeServers(servers: List<MediaServerConfig>) {
        runCatching { serversFile?.writeText(json.encodeToString(servers)) }
    }

    private fun readTracks(): List<RemoteServerTrack> = runCatching {
        val f = tracksFile ?: return emptyList()
        if (!f.exists()) return emptyList()
        json.decodeFromString<List<RemoteServerTrack>>(f.readText())
    }.getOrDefault(emptyList())

    private fun writeTracks(tracks: List<RemoteServerTrack>) {
        runCatching { tracksFile?.writeText(json.encodeToString(tracks)) }
    }
}
