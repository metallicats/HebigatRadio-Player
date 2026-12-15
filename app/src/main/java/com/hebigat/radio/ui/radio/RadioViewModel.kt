package com.hebigat.radio.ui.radio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hebigat.radio.data.subwave.SubwaveRepositoryImpl
import com.hebigat.radio.domain.model.PlaybackUiState
import com.hebigat.radio.domain.model.RadioConnectionState
import com.hebigat.radio.domain.model.StreamQualityPreference
import com.hebigat.radio.domain.model.SubwaveNowPlaying
import com.hebigat.radio.domain.model.SubwaveSession
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.model.TrackSource
import com.hebigat.radio.domain.player.PlaybackController
import com.hebigat.radio.domain.repository.SubwaveRepository
import com.hebigat.radio.domain.repository.UserPreferencesRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class RadioUiState(
    val serverUrl: String = "",
    val qualityPreference: StreamQualityPreference = StreamQualityPreference.AUTO_FLAC_FALLBACK,
    val nowPlaying: SubwaveNowPlaying? = null,
    val session: SubwaveSession = SubwaveSession(),
    val requestInput: String = "",
    val isSubmittingRequest: Boolean = false,
    val requestStatusMessage: String? = null,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val activeStreamFormat: String? = null,
    val playbackState: PlaybackUiState = PlaybackUiState()
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank()

    val isLivePlaying: Boolean
        get() = playbackState.isLive && playbackState.isPlaying

    val connectionState: RadioConnectionState
        get() = playbackState.radioConnectionState
}

class RadioViewModel(
    private val subwaveRepository: SubwaveRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val playbackController: PlaybackController,
    private val enablePolling: Boolean = true
) : ViewModel() {

    private val localState = MutableStateFlow(RadioUiState())
    private var pollingJob: Job? = null

    val uiState: StateFlow<RadioUiState> = combine(
        localState,
        userPreferencesRepository.preferences,
        playbackController.state
    ) { state, prefs, playback ->
        state.copy(
            serverUrl = prefs.subwaveBaseUrl,
            playbackState = playback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RadioUiState()
    )

    init {
        viewModelScope.launch {
            userPreferencesRepository.preferences.collect { prefs ->
                val url = prefs.subwaveBaseUrl
                if (url.isNotBlank()) {
                    refreshMetadata(url)
                    if (enablePolling) {
                        startPolling(url)
                    }
                } else {
                    pollingJob?.cancel()
                }
            }
        }
    }

    fun saveServerUrl(rawUrl: String) {
        val cleaned = rawUrl.trim()
        viewModelScope.launch {
            localState.update { it.copy(errorMessage = null) }
            userPreferencesRepository.setSubwaveBaseUrl(cleaned)
        }
    }

    fun setQualityPreference(preference: StreamQualityPreference) {
        localState.update { it.copy(qualityPreference = preference) }
    }

    fun onRequestInputChanged(value: String) {
        localState.update { it.copy(requestInput = value) }
    }

    fun refreshNow() {
        val url = uiState.value.serverUrl
        if (url.isBlank()) return
        viewModelScope.launch {
            refreshMetadata(url)
        }
    }

    fun toggleLivePlayback() {
        val current = uiState.value
        if (current.isLivePlaying) {
            playbackController.stopLiveStream()
            return
        }
        val url = current.serverUrl
        if (url.isBlank()) {
            localState.update { it.copy(errorMessage = "Configure your SUB/WAVE server URL first.") }
            return
        }

        viewModelScope.launch {
            localState.update { it.copy(errorMessage = null) }
            val resolved = subwaveRepository.resolveStreamUrl(url, current.qualityPreference)
            resolved.onSuccess { stream ->
                val normalizedBase = SubwaveRepositoryImpl.normalizeBaseUrl(url)
                val np = current.nowPlaying
                val liveTrack = Track(
                    id = "subwave:$normalizedBase",
                    title = np?.title ?: "Hebigat Radio Live",
                    artist = np?.artist ?: "SUB/WAVE Broadcast",
                    album = np?.stationBadge ?: "SUB/WAVE LIVE",
                    durationMs = 0L,
                    artworkUri = np?.artworkUrl,
                    mimeType = stream.mimeType,
                    source = TrackSource.LiveRadio(
                        stationUrl = stream.streamUrl,
                        apiBaseUrl = normalizedBase,
                        isLive = true
                    )
                )
                localState.update { it.copy(activeStreamFormat = stream.formatLabel) }
                playbackController.playLiveStream(liveTrack)
                refreshMetadata(normalizedBase)
            }.onFailure { err ->
                localState.update {
                    it.copy(errorMessage = err.message ?: "Failed to resolve live stream URL.")
                }
            }
        }
    }

    fun submitDjRequest() {
        val url = uiState.value.serverUrl
        val prompt = localState.value.requestInput.trim()
        if (url.isBlank() || prompt.isEmpty() || localState.value.isSubmittingRequest) return

        viewModelScope.launch {
            localState.update {
                it.copy(
                    isSubmittingRequest = true,
                    requestStatusMessage = "Sending request to AI DJ...",
                    errorMessage = null
                )
            }
            subwaveRepository.submitDjRequest(url, prompt)
                .onSuccess { result ->
                    val queueSuffix = result.queuePosition?.let { " (Queue #$it)" }.orEmpty()
                    localState.update {
                        it.copy(
                            isSubmittingRequest = false,
                            requestInput = if (result.accepted) "" else it.requestInput,
                            requestStatusMessage = "${result.statusMessage}$queueSuffix"
                        )
                    }
                    // Immediately refresh /session per AGENTS.md spec
                    subwaveRepository.fetchSession(url).onSuccess { session ->
                        localState.update { it.copy(session = session) }
                    }
                }
                .onFailure { err ->
                    localState.update {
                        it.copy(
                            isSubmittingRequest = false,
                            requestStatusMessage = "Request failed: ${err.message ?: "Network error"}"
                        )
                    }
                }
        }
    }

    private fun startPolling(baseUrl: String) {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (isActive) {
                delay(8_000L)
                refreshMetadata(baseUrl)
            }
        }
    }

    private suspend fun refreshMetadata(baseUrl: String) {
        localState.update { it.copy(isRefreshing = true) }

        val npResult = subwaveRepository.fetchNowPlaying(baseUrl)
        val sessionResult = subwaveRepository.fetchSession(baseUrl)

        npResult.onSuccess { nowPlaying ->
            localState.update { it.copy(nowPlaying = nowPlaying, errorMessage = null) }
            if (playbackController.state.value.isLive) {
                playbackController.updateLiveMetadata(
                    title = nowPlaying.title,
                    artist = nowPlaying.artist,
                    album = nowPlaying.stationBadge,
                    artworkUri = nowPlaying.artworkUrl
                )
            }
        }.onFailure { err ->
            localState.update { it.copy(errorMessage = err.message) }
        }

        sessionResult.onSuccess { session ->
            localState.update { it.copy(session = session) }
        }

        localState.update { it.copy(isRefreshing = false) }
    }

    override fun onCleared() {
        pollingJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun factory(
            subwaveRepository: SubwaveRepository,
            userPreferencesRepository: UserPreferencesRepository,
            playbackController: PlaybackController
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return RadioViewModel(
                        subwaveRepository = subwaveRepository,
                        userPreferencesRepository = userPreferencesRepository,
                        playbackController = playbackController
                    ) as T
                }
            }
        }
    }
}
