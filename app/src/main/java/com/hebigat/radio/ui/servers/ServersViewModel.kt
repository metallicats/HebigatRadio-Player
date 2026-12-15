package com.hebigat.radio.ui.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hebigat.radio.domain.model.MediaServer
import com.hebigat.radio.domain.model.ServerType
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.repository.MediaServerRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServersUiState(
    val servers: List<MediaServer> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val cachedTrackCount: Int
        get() = tracks.count { it.isCached }
}

class ServersViewModel(
    private val mediaServerRepository: MediaServerRepository
) : ViewModel() {

    private val isBusy = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ServersUiState> = combine(
        mediaServerRepository.observeServers(),
        mediaServerRepository.observeRemoteTracks(),
        isBusy,
        statusMessage,
        errorMessage
    ) { servers, tracks, busy, status, error ->
        ServersUiState(
            servers = servers,
            tracks = tracks,
            isBusy = busy,
            statusMessage = status,
            errorMessage = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ServersUiState()
    )

    fun addServer(
        name: String,
        type: ServerType,
        baseUrl: String,
        username: String,
        password: String
    ) {
        if (isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            errorMessage.value = null
            statusMessage.value = "Authenticating with ${type.name}..."

            mediaServerRepository.addAndAuthenticateServer(
                name = name,
                type = type,
                baseUrl = baseUrl,
                username = username,
                password = password
            ).onSuccess { server ->
                statusMessage.value = "Connected to ${server.name}. Syncing library..."
                mediaServerRepository.syncServerLibrary(server.id)
                    .onSuccess { count ->
                        statusMessage.value = "Synced $count tracks from ${server.name}"
                    }
                    .onFailure { syncErr ->
                        errorMessage.value = "Connected, but sync failed: ${syncErr.message}"
                    }
            }.onFailure { err ->
                statusMessage.value = null
                errorMessage.value = err.message ?: "Authentication failed"
            }

            isBusy.value = false
        }
    }

    fun syncServer(serverId: String) {
        if (isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            errorMessage.value = null
            statusMessage.value = "Syncing server library..."
            mediaServerRepository.syncServerLibrary(serverId)
                .onSuccess { count ->
                    statusMessage.value = "Synced $count remote tracks"
                }
                .onFailure { err ->
                    statusMessage.value = null
                    errorMessage.value = err.message ?: "Sync failed"
                }
            isBusy.value = false
        }
    }

    fun deleteServer(serverId: String) {
        viewModelScope.launch {
            mediaServerRepository.deleteServer(serverId)
            statusMessage.value = "Removed media server"
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val freedBytes = mediaServerRepository.clearTrackCache()
            val freedMb = freedBytes / (1024.0 * 1024.0)
            statusMessage.value = "Cleared %.1f MB of cached audio".format(freedMb)
        }
    }

    companion object {
        fun factory(repository: MediaServerRepository): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ServersViewModel(repository) as T
                }
            }
        }
    }
}
