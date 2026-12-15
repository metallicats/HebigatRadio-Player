package com.hebigat.radio.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.hebigat.radio.domain.model.CachePolicy
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.model.TrackSource

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUri: String?,
    val folderPath: String,
    val mimeType: String,
    val sourceType: String,
    val contentUri: String,
    val filePath: String,
    val sampleRate: Int,
    val bitDepth: Int,
    val lastScannedEpochMs: Long,
    val serverId: String? = null,
    val remoteTrackId: String? = null,
    val streamUrl: String? = null,
    val cachedFilePath: String? = null,
    val cachePolicy: String = CachePolicy.PRECACHE_NEXT.name
) {
    fun toDomain(): Track {
        val trackSource: TrackSource = if (sourceType == SOURCE_REMOTE) {
            TrackSource.RemoteServer(
                serverId = serverId.orEmpty(),
                trackId = remoteTrackId.orEmpty(),
                streamUrl = streamUrl ?: contentUri,
                cachePolicy = runCatching { CachePolicy.valueOf(cachePolicy) }
                    .getOrDefault(CachePolicy.PRECACHE_NEXT)
            )
        } else {
            TrackSource.Local(
                uri = contentUri,
                filePath = filePath,
                sampleRate = sampleRate,
                bitDepth = bitDepth
            )
        }

        return Track(
            id = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUri = artworkUri,
            folderPath = folderPath,
            mimeType = mimeType,
            source = trackSource,
            isCached = !cachedFilePath.isNullOrBlank()
        )
    }

    companion object {
        const val SOURCE_LOCAL = "LOCAL"
        const val SOURCE_REMOTE = "REMOTE"
    }
}
