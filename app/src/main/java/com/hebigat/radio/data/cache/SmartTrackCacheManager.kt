package com.hebigat.radio.data.cache

import com.hebigat.radio.domain.model.CachePolicy
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.model.TrackSource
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

interface TrackCacheResolver {
    fun resolvePlaybackUri(track: Track): String
    suspend fun precacheUpcoming(queue: List<Track>, currentIndex: Int, lookahead: Int = 2)
}

/**
 * Symfonium-style smart offline cache manager.
 * Automatically pre-caches the next [lookahead] (default 2) remote tracks in the active queue,
 * serves cached files locally when available, and evicts oldest files above [maxCacheBytes].
 */
class SmartTrackCacheManager(
    private val cacheRootDir: File,
    private val httpClient: HttpClient,
    private val onTrackCached: suspend (trackId: String, cachedPath: String?) -> Unit = { _, _ -> },
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : TrackCacheResolver {

    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val evictionMutex = Mutex()

    private fun ensureCacheDir(): File {
        if (!cacheRootDir.exists()) {
            cacheRootDir.mkdirs()
        }
        return cacheRootDir
    }

    fun cacheFileFor(track: Track): File? {
        val src = track.source as? TrackSource.RemoteServer ?: return null
        val safeName = "${src.serverId}_${src.trackId}".replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(ensureCacheDir(), "$safeName.audio")
    }

    override fun resolvePlaybackUri(track: Track): String {
        val file = cacheFileFor(track)
        return if (file != null && file.exists() && file.length() > 0L) {
            file.setLastModified(System.currentTimeMillis())
            file.toURI().toString()
        } else {
            track.source.playbackUri
        }
    }

    override suspend fun precacheUpcoming(
        queue: List<Track>,
        currentIndex: Int,
        lookahead: Int
    ) = withContext(ioDispatcher) {
        if (queue.isEmpty() || currentIndex < 0 || lookahead <= 0) return@withContext

        val start = currentIndex + 1
        val endExclusive = (start + lookahead).coerceAtMost(queue.size)
        if (start >= endExclusive) return@withContext

        for (i in start until endExclusive) {
            val candidate = queue[i]
            val src = candidate.source as? TrackSource.RemoteServer ?: continue
            if (src.cachePolicy == CachePolicy.NONE) continue
            cacheTrackIfNeeded(candidate, src)
        }
    }

    private suspend fun cacheTrackIfNeeded(
        track: Track,
        source: TrackSource.RemoteServer
    ) {
        val targetFile = cacheFileFor(track) ?: return
        if (targetFile.exists() && targetFile.length() > 0L) {
            onTrackCached(track.id, targetFile.absolutePath)
            return
        }
        if (!inFlight.add(track.id)) return

        try {
            val response = httpClient.get(source.streamUrl)
            if (!response.status.isSuccess()) return
            val bytes = response.body<ByteArray>()
            if (bytes.isEmpty()) return

            val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
            tempFile.writeBytes(bytes)
            if (targetFile.exists()) targetFile.delete()
            tempFile.renameTo(targetFile)

            onTrackCached(track.id, targetFile.absolutePath)
            enforceCacheLimit()
        } catch (_: Exception) {
            // Non-fatal: track will still stream directly over HTTP when played.
        } finally {
            inFlight.remove(track.id)
        }
    }

    suspend fun clearCache(): Long = withContext(ioDispatcher) {
        evictionMutex.withLock {
            val dir = ensureCacheDir()
            var freedBytes = 0L
            dir.listFiles()?.forEach { file ->
                freedBytes += file.length()
                file.delete()
            }
            freedBytes
        }
    }

    private suspend fun enforceCacheLimit() {
        evictionMutex.withLock {
            val dir = ensureCacheDir()
            val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }
                ?: return
            var totalBytes = files.sumOf { it.length() }
            for (file in files) {
                if (totalBytes <= maxCacheBytes) break
                totalBytes -= file.length()
                file.delete()
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_CACHE_BYTES: Long = 512L * 1024L * 1024L // 512 MB
    }
}
