package com.hebigat.radio.data.playlist

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.hebigat.radio.domain.playlist.PlaylistSyncManager
import com.hebigat.radio.domain.playlist.PlaylistSyncState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Full sideload flavor implementation enabling WorkManager background playlist extraction & sync.
 */
class FlavorPlaylistSyncManager(
    context: Context
) : PlaylistSyncManager {

    private val workManager = WorkManager.getInstance(context.applicationContext)

    override val isSupported: Boolean = true

    override val syncState: Flow<PlaylistSyncState> = workManager
        .getWorkInfosForUniqueWorkFlow(ExternalPlaylistSyncWorker.UNIQUE_WORK_NAME)
        .map { infos ->
            val info = infos.firstOrNull() ?: return@map PlaylistSyncState.Idle
            when (info.state) {
                WorkInfo.State.ENQUEUED,
                WorkInfo.State.BLOCKED -> PlaylistSyncState.Running("Waiting for network connection...")
                WorkInfo.State.RUNNING -> {
                    val msg = info.progress.getString(ExternalPlaylistSyncWorker.KEY_PROGRESS)
                        ?: "Syncing external playlist..."
                    PlaylistSyncState.Running(msg)
                }
                WorkInfo.State.SUCCEEDED -> {
                    val count = info.outputData.getInt(ExternalPlaylistSyncWorker.KEY_IMPORTED_COUNT, 0)
                    val name = info.outputData.getString(ExternalPlaylistSyncWorker.KEY_PLAYLIST_NAME)
                        ?: "Playlist"
                    PlaylistSyncState.Succeeded(importedCount = count, playlistName = name)
                }
                WorkInfo.State.FAILED -> {
                    val err = info.outputData.getString(ExternalPlaylistSyncWorker.KEY_ERROR)
                        ?: "Playlist sync failed"
                    PlaylistSyncState.Failed(err)
                }
                WorkInfo.State.CANCELLED -> PlaylistSyncState.Idle
            }
        }

    override fun enqueuePlaylistSync(playlistUrl: String, extractorEndpointUrl: String) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<ExternalPlaylistSyncWorker>()
            .setConstraints(constraints)
            .setInputData(
                workDataOf(
                    ExternalPlaylistSyncWorker.KEY_PLAYLIST_URL to playlistUrl.trim(),
                    ExternalPlaylistSyncWorker.KEY_EXTRACTOR_URL to extractorEndpointUrl.trim()
                )
            )
            .build()

        workManager.enqueueUniqueWork(
            ExternalPlaylistSyncWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    override fun cancelSync() {
        workManager.cancelUniqueWork(ExternalPlaylistSyncWorker.UNIQUE_WORK_NAME)
    }
}
