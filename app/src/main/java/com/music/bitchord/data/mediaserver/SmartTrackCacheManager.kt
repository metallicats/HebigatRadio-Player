package com.music.bitchord.data.mediaserver

import com.music.bitchord.data.subwave.SubwaveRepositoryImpl
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Symfonium-style smart offline cache manager for Navidrome / OpenSubsonic / Jellyfin tracks.
 * Pre-caches the next [lookahead] (default 2) tracks in the active queue and enforces a 512 MB LRU cap.
 */
class SmartTrackCacheManager(
    private val cacheRootDir: File,
    private val httpClient: HttpClient = SubwaveRepositoryImpl.defaultHttpClient(),
    private val onTrackCached: (trackId: String) -> Unit = {},
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val evictionMutex = Mutex()

    private fun ensureCacheDir(): File {
        if (!cacheRootDir.exists()) cacheRootDir.mkdirs()
        return cacheRootDir
    }

    fun cacheFileFor(track: RemoteServerTrack): File {
        val safeName = "${track.serverId}_${track.remoteTrackId}".replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(ensureCacheDir(), "$safeName.audio")
    }

    fun isCached(track: RemoteServerTrack): Boolean {
        val f = cacheFileFor(track)
        return f.exists() && f.length() > 0L
    }

    fun resolvePlaybackUri(track: RemoteServerTrack): String {
        val f = cacheFileFor(track)
        return if (f.exists() && f.length() > 0L) {
            f.setLastModified(System.currentTimeMillis())
            f.toURI().toString()
        } else {
            track.streamUrl
        }
    }

    suspend fun precacheUpcoming(
        queue: List<RemoteServerTrack>,
        currentIndex: Int,
        lookahead: Int = 2
    ) = withContext(ioDispatcher) {
        if (queue.isEmpty() || currentIndex < 0 || lookahead <= 0) return@withContext
        val start = currentIndex + 1
        val endExclusive = (start + lookahead).coerceAtMost(queue.size)
        if (start >= endExclusive) return@withContext

        for (i in start until endExclusive) {
            cacheTrackIfNeeded(queue[i])
        }
    }

    private suspend fun cacheTrackIfNeeded(track: RemoteServerTrack) {
        val target = cacheFileFor(track)
        if (target.exists() && target.length() > 0L) {
            onTrackCached(track.id)
            return
        }
        if (!inFlight.add(track.id)) return

        try {
            val response = httpClient.get(track.streamUrl)
            if (!response.status.isSuccess()) return
            val bytes = response.body<ByteArray>()
            if (bytes.isEmpty()) return

            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeBytes(bytes)
            if (target.exists()) target.delete()
            tmp.renameTo(target)

            onTrackCached(track.id)
            enforceCacheLimit()
        } catch (_: Exception) {
            // Non-fatal: track falls back to direct HTTP lossless streaming.
        } finally {
            inFlight.remove(track.id)
        }
    }

    suspend fun clearCache(): Long = withContext(ioDispatcher) {
        evictionMutex.withLock {
            val dir = ensureCacheDir()
            var freed = 0L
            dir.listFiles()?.forEach { file ->
                freed += file.length()
                file.delete()
            }
            freed
        }
    }

    private suspend fun enforceCacheLimit() {
        evictionMutex.withLock {
            val dir = ensureCacheDir()
            val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }
                ?: return
            var total = files.sumOf { it.length() }
            for (file in files) {
                if (total <= maxCacheBytes) break
                total -= file.length()
                file.delete()
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_CACHE_BYTES: Long = 512L * 1024L * 1024L
    }
}
