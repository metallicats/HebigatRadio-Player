package com.hebigat.radio.data.playlist

import android.content.Context
import android.os.Environment
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.hebigat.radio.HebigatApplication
import com.hebigat.radio.data.local.db.TrackEntity
import com.hebigat.radio.data.subwave.SubwaveRepositoryImpl
import com.hebigat.radio.domain.playlist.PlaylistManifestParser
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import java.io.File

/**
 * Background WorkManager worker (`full` sideload flavor only) for extracting and downloading
 * external YouTube / Spotify / M3U / JSON playlists into offline local storage + Room.
 */
class ExternalPlaylistSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val rawPlaylistUrl = inputData.getString(KEY_PLAYLIST_URL)?.trim().orEmpty()
        val rawExtractorUrl = inputData.getString(KEY_EXTRACTOR_URL)?.trim().orEmpty()
        if (rawPlaylistUrl.isEmpty()) {
            return Result.failure(workDataOf(KEY_ERROR to "Playlist URL is required."))
        }

        val container = (applicationContext as HebigatApplication).container
        val client = container.httpClient
        val trackDao = container.database.trackDao()

        return runCatching {
            setProgress(workDataOf(KEY_PROGRESS to "Extracting playlist manifest..."))

            val isYoutubeOrSpotify = rawPlaylistUrl.contains("youtube.com", true) ||
                rawPlaylistUrl.contains("youtu.be", true) ||
                rawPlaylistUrl.contains("spotify.com", true)

            val manifestResponse = if (rawExtractorUrl.isNotBlank()) {
                val baseExtractor = SubwaveRepositoryImpl.normalizeBaseUrl(rawExtractorUrl)
                client.get("$baseExtractor/extract") {
                    parameter("url", rawPlaylistUrl)
                }
            } else {
                require(!isYoutubeOrSpotify) {
                    "Configure an Extractor Bridge URL to resolve YouTube/Spotify playlist links."
                }
                client.get(rawPlaylistUrl)
            }

            require(manifestResponse.status.isSuccess()) {
                "Playlist fetch failed (HTTP ${manifestResponse.status.value})"
            }

            val manifestText = manifestResponse.body<String>()
            val playlist = PlaylistManifestParser.parse(manifestText).getOrThrow()

            val musicRoot = applicationContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: File(applicationContext.filesDir, "Music")
            val safeFolder = playlist.name.replace(Regex("[^a-zA-Z0-9 _-]"), "_").trim()
                .ifBlank { "Imported_Playlist" }
            val targetDir = File(File(musicRoot, "SyncedPlaylists"), safeFolder).apply { mkdirs() }

            val syncedEntities = mutableListOf<TrackEntity>()
            val now = System.currentTimeMillis()

            playlist.tracks.forEachIndexed { index, item ->
                if (isStopped) return@runCatching Result.failure(workDataOf(KEY_ERROR to "Cancelled"))

                setProgress(
                    workDataOf(
                        KEY_PROGRESS to "Downloading (${index + 1}/${playlist.tracks.size}): ${item.title}"
                    )
                )

                val audioResponse = client.get(item.downloadUrl)
                if (!audioResponse.status.isSuccess()) return@forEachIndexed
                val bytes = audioResponse.body<ByteArray>()
                if (bytes.isEmpty()) return@forEachIndexed

                val safeFile = "%02d_%s.%s".format(
                    index + 1,
                    item.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48),
                    item.fileExtension
                )
                val outFile = File(targetDir, safeFile)
                outFile.writeBytes(bytes)

                syncedEntities.add(
                    TrackEntity(
                        id = "playlist:$safeFolder:${index + 1}:${item.title.hashCode()}",
                        title = item.title,
                        artist = item.artist,
                        album = item.album,
                        durationMs = item.durationMs,
                        artworkUri = null,
                        folderPath = "SyncedPlaylists/$safeFolder",
                        mimeType = item.mimeType,
                        sourceType = TrackEntity.SOURCE_LOCAL,
                        contentUri = outFile.toURI().toString(),
                        filePath = outFile.absolutePath,
                        sampleRate = 44_100,
                        bitDepth = 16,
                        lastScannedEpochMs = now
                    )
                )
            }

            require(syncedEntities.isNotEmpty()) {
                "No audio tracks could be downloaded from the playlist."
            }

            trackDao.upsertAll(syncedEntities)

            Result.success(
                workDataOf(
                    KEY_IMPORTED_COUNT to syncedEntities.size,
                    KEY_PLAYLIST_NAME to playlist.name
                )
            )
        }.getOrElse { err ->
            Result.failure(
                workDataOf(KEY_ERROR to (err.message ?: "Playlist sync failed"))
            )
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "hebigat_external_playlist_sync"
        const val KEY_PLAYLIST_URL = "playlist_url"
        const val KEY_EXTRACTOR_URL = "extractor_url"
        const val KEY_PROGRESS = "progress_message"
        const val KEY_IMPORTED_COUNT = "imported_count"
        const val KEY_PLAYLIST_NAME = "playlist_name"
        const val KEY_ERROR = "error_message"
    }
}
