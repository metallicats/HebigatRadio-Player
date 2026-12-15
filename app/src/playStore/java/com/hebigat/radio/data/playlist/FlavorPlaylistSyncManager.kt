package com.hebigat.radio.data.playlist

import android.content.Context
import com.hebigat.radio.domain.playlist.PlaylistSyncManager
import com.hebigat.radio.domain.playlist.PlaylistSyncState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Google Play Store compliant implementation (`playStore` flavor).
 * External YouTube / Spotify playlist extraction and downloading are strictly disabled.
 */
class FlavorPlaylistSyncManager(
    @Suppress("UNUSED_PARAMETER") context: Context
) : PlaylistSyncManager {
    override val isSupported: Boolean = false
    override val syncState: Flow<PlaylistSyncState> = flowOf(PlaylistSyncState.Idle)

    override fun enqueuePlaylistSync(playlistUrl: String, extractorEndpointUrl: String) {
        // Strictly disabled in playStore distribution per AGENTS.md policy.
    }

    override fun cancelSync() {
        // No-op in playStore distribution.
    }
}
