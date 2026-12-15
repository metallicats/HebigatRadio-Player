package com.music.bitchord.data.subwave

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.toMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class SubwaveUiState(
    val serverUrl: String = SubwaveRepositoryImpl.DEFAULT_SUBWAVE_URL,
    val qualityPreference: StreamQualityPreference = StreamQualityPreference.AUTO_FLAC_FALLBACK,
    val nowPlaying: SubwaveNowPlaying? = null,
    val session: SubwaveSession = SubwaveSession(),
    val requestInput: String = "",
    val isSubmittingRequest: Boolean = false,
    val requestStatusMessage: String? = null,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val activeStreamFormat: String? = null,
    val isLivePlaying: Boolean = false,
    val connectionState: RadioConnectionState = RadioConnectionState.Idle
)

/**
 * Singleton StateFlow holder matching ReChord's state pattern for SUB/WAVE / Hebigat Radio.
 * Routes live Icecast playback directly through ReChord's Media3 PlaybackService & Bit-Perfect DAC sink.
 */
object SubwaveRadioController {
    const val LIVE_MEDIA_ID_PREFIX = "subwave:live:"
    private const val PREFS_NAME = "hebigat_subwave_prefs"
    private const val KEY_SERVER_URL = "subwave_server_url"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repository: SubwaveRepository = SubwaveRepositoryImpl()
    private val backoffPolicy = ReconnectBackoffPolicy()

    private val _state = MutableStateFlow(SubwaveUiState())
    val state: StateFlow<SubwaveUiState> = _state.asStateFlow()

    private var prefs: SharedPreferences? = null
    private var pollingJob: Job? = null
    private var reconnectJob: Job? = null
    private var activeLiveSong: Song? = null
    private var attachedController: MediaController? = null

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val isOurLiveItem = player.currentMediaItem?.mediaId?.startsWith(LIVE_MEDIA_ID_PREFIX) == true
            if (!isOurLiveItem) {
                if (_state.value.isLivePlaying) {
                    activeLiveSong = null
                    reconnectJob?.cancel()
                    _state.update {
                        it.copy(
                            isLivePlaying = false,
                            connectionState = RadioConnectionState.Idle
                        )
                    }
                }
                return
            }

            if (player.playbackState == Player.STATE_READY) {
                backoffPolicy.reset()
                reconnectJob?.cancel()
            }

            val conn = when {
                _state.value.connectionState is RadioConnectionState.Reconnecting ->
                    _state.value.connectionState
                player.playbackState == Player.STATE_BUFFERING -> RadioConnectionState.Connecting
                player.isPlaying || player.playbackState == Player.STATE_READY -> RadioConnectionState.Connected
                else -> RadioConnectionState.Idle
            }
            _state.update {
                it.copy(
                    isLivePlaying = player.isPlaying,
                    connectionState = conn
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val liveSong = activeLiveSong ?: return
            val controller = attachedController ?: return
            if (controller.currentMediaItem?.mediaId?.startsWith(LIVE_MEDIA_ID_PREFIX) != true) return
            scheduleReconnect(controller, liveSong)
        }
    }

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        val rawSaved = p.getString(KEY_SERVER_URL, SubwaveRepositoryImpl.DEFAULT_SUBWAVE_URL)
            ?.takeIf { it.isNotBlank() }
            ?: SubwaveRepositoryImpl.DEFAULT_SUBWAVE_URL
        // Migrate legacy radio.didaskitchen.com URL to radio.hebigat.com
        val savedUrl = if (rawSaved.trimEnd('/').equals(SubwaveRepositoryImpl.LEGACY_SUBWAVE_URL, ignoreCase = true)) {
            p.edit().putString(KEY_SERVER_URL, SubwaveRepositoryImpl.DEFAULT_SUBWAVE_URL).apply()
            SubwaveRepositoryImpl.DEFAULT_SUBWAVE_URL
        } else {
            rawSaved
        }
        _state.update { it.copy(serverUrl = savedUrl) }
        refreshNow()
        startPolling()
    }

    fun attachController(controller: MediaController?) {
        if (attachedController === controller) return
        attachedController?.removeListener(playerListener)
        attachedController = controller
        controller?.addListener(playerListener)
    }

    fun saveServerUrl(rawUrl: String) {
        val cleaned = rawUrl.trim().ifBlank { SubwaveRepositoryImpl.DEFAULT_SUBWAVE_URL }
        prefs?.edit()?.putString(KEY_SERVER_URL, cleaned)?.apply()
        _state.update { it.copy(serverUrl = cleaned, errorMessage = null) }
        refreshNow()
    }

    fun setQualityPreference(preference: StreamQualityPreference) {
        _state.update { it.copy(qualityPreference = preference) }
    }

    fun onRequestInputChanged(value: String) {
        _state.update { it.copy(requestInput = value) }
    }

    fun refreshNow() {
        val url = _state.value.serverUrl
        if (url.isBlank()) return
        scope.launch { refreshMetadata(url) }
    }

    fun ensureConnectedAndPlay(controller: MediaController?) {
        val ctrl = controller ?: attachedController ?: return
        attachController(ctrl)
        if (_state.value.isLivePlaying || _state.value.connectionState is RadioConnectionState.Connecting) {
            return
        }
        toggleLivePlayback(ctrl)
    }

    fun toggleLivePlayback(controller: MediaController?) {
        val ctrl = controller ?: attachedController ?: return
        attachController(ctrl)

        if (_state.value.isLivePlaying) {
            reconnectJob?.cancel()
            activeLiveSong = null
            ctrl.pause()
            _state.update {
                it.copy(
                    isLivePlaying = false,
                    connectionState = RadioConnectionState.Idle
                )
            }
            return
        }

        val url = _state.value.serverUrl
        if (url.isBlank()) {
            _state.update { it.copy(errorMessage = "Configure your SUB/WAVE server URL first.") }
            return
        }

        scope.launch {
            _state.update {
                it.copy(
                    errorMessage = null,
                    connectionState = RadioConnectionState.Connecting
                )
            }
            repository.resolveStreamUrl(url, _state.value.qualityPreference)
                .onSuccess { stream ->
                    val normalized = SubwaveRepositoryImpl.normalizeBaseUrl(url)
                    val np = _state.value.nowPlaying
                    val liveSong = Song(
                        videoId = "$LIVE_MEDIA_ID_PREFIX$normalized",
                        title = np?.title ?: "Hebigat Radio Live",
                        artist = np?.artist ?: "SUB/WAVE Broadcast",
                        thumbnailUrl = np?.artworkUrl,
                        albumName = np?.stationBadge ?: "HEBIGAT RADIO LIVE",
                        radioName = np?.stationBadge ?: "HEBIGAT RADIO LIVE",
                        localUri = stream.streamUrl
                    )
                    backoffPolicy.reset()
                    reconnectJob?.cancel()
                    activeLiveSong = liveSong
                    _state.update { it.copy(activeStreamFormat = stream.formatLabel) }
                    ctrl.setMediaItem(liveSong.toMediaItem())
                    ctrl.prepare()
                    ctrl.play()
                    refreshMetadata(normalized)
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            connectionState = RadioConnectionState.Error(err.message ?: "Stream error"),
                            errorMessage = err.message ?: "Failed to resolve live stream URL."
                        )
                    }
                }
        }
    }

    fun submitDjRequest() {
        val current = _state.value
        val prompt = current.requestInput.trim()
        val url = current.serverUrl
        if (url.isBlank() || prompt.isEmpty() || current.isSubmittingRequest) return

        scope.launch {
            _state.update {
                it.copy(
                    isSubmittingRequest = true,
                    requestStatusMessage = "Sending request to booth...",
                    errorMessage = null
                )
            }
            repository.submitDjRequest(url, prompt)
                .onSuccess { result ->
                    val queueSuffix = result.queuePosition?.let { " (Queue #$it)" }.orEmpty()
                    _state.update {
                        it.copy(
                            isSubmittingRequest = false,
                            requestInput = if (result.accepted) "" else it.requestInput,
                            requestStatusMessage = "${result.statusMessage}$queueSuffix"
                        )
                    }
                    repository.fetchSession(url).onSuccess { session ->
                        _state.update { it.copy(session = session) }
                    }
                    // Poll async booth resolution if server returned a requestId
                    val reqId = result.requestId
                    if (result.accepted && !reqId.isNullOrBlank()) {
                        pollRequestStatus(url, reqId)
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isSubmittingRequest = false,
                            requestStatusMessage = "Request failed: ${err.message ?: "Network error"}"
                        )
                    }
                }
        }
    }

    private fun pollRequestStatus(baseUrl: String, requestId: String) {
        scope.launch {
            repeat(20) {
                delay(1_500L)
                val poll = repository.pollDjRequest(baseUrl, requestId).getOrNull() ?: return@repeat
                when (poll.status) {
                    "resolved" -> {
                        val queueSuffix = poll.queuePosition?.let { " (Queue #$it)" }.orEmpty()
                        _state.update { it.copy(requestStatusMessage = "${poll.statusMessage}$queueSuffix") }
                        repository.fetchSession(baseUrl).onSuccess { session ->
                            _state.update { it.copy(session = session) }
                        }
                        return@launch
                    }
                    "failed" -> {
                        _state.update { it.copy(requestStatusMessage = poll.statusMessage) }
                        return@launch
                    }
                    "unknown" -> return@launch
                }
            }
        }
    }

    private fun scheduleReconnect(controller: MediaController, liveSong: Song) {
        reconnectJob?.cancel()
        val delayMs = backoffPolicy.nextDelayMs()
        val attempt = backoffPolicy.currentAttempt
        _state.update {
            it.copy(
                isLivePlaying = false,
                connectionState = RadioConnectionState.Reconnecting(attempt, delayMs)
            )
        }
        reconnectJob = scope.launch {
            delay(delayMs)
            if (activeLiveSong?.videoId != liveSong.videoId) return@launch
            _state.update { it.copy(connectionState = RadioConnectionState.Connecting) }
            controller.setMediaItem(liveSong.toMediaItem())
            controller.prepare()
            controller.play()
        }
    }

    private fun startPolling() {
        pollingJob?.cancel()
        pollingJob = scope.launch {
            while (isActive) {
                delay(8_000L)
                val url = _state.value.serverUrl
                if (url.isNotBlank()) {
                    refreshMetadata(url)
                }
            }
        }
    }

    private suspend fun refreshMetadata(baseUrl: String) {
        _state.update { it.copy(isRefreshing = true) }
        val npResult = repository.fetchNowPlaying(baseUrl)
        val sessionResult = repository.fetchSession(baseUrl)

        npResult.onSuccess { np ->
            _state.update { it.copy(nowPlaying = np, errorMessage = null) }
            activeLiveSong = activeLiveSong?.copy(
                title = np.title,
                artist = np.artist,
                thumbnailUrl = np.artworkUrl ?: activeLiveSong?.thumbnailUrl,
                albumName = np.stationBadge,
                radioName = np.stationBadge
            )
        }.onFailure { err ->
            _state.update { it.copy(errorMessage = err.message) }
        }

        sessionResult.onSuccess { session ->
            _state.update { it.copy(session = session) }
        }

        _state.update { it.copy(isRefreshing = false) }
    }
}
