package com.hebigat.radio.domain.playlist

import kotlinx.coroutines.flow.Flow

sealed interface PlaylistSyncState {
    data object Idle : PlaylistSyncState
    data class Running(val progressMessage: String) : PlaylistSyncState
    data class Succeeded(val importedCount: Int, val playlistName: String) : PlaylistSyncState
    data class Failed(val errorMessage: String) : PlaylistSyncState
}

interface PlaylistSyncManager {
    val isSupported: Boolean
    val syncState: Flow<PlaylistSyncState>
    fun enqueuePlaylistSync(playlistUrl: String, extractorEndpointUrl: String = "")
    fun cancelSync()
}
