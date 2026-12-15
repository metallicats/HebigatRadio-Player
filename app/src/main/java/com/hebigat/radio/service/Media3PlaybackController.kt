package com.hebigat.radio.service

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.hebigat.radio.data.cache.TrackCacheResolver
import com.hebigat.radio.data.subwave.ReconnectBackoffPolicy
import com.hebigat.radio.domain.model.AudioPipelineState
import com.hebigat.radio.domain.model.PlaybackUiState
import com.hebigat.radio.domain.model.RadioConnectionState
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.model.TrackSource
import com.hebigat.radio.domain.player.PlaybackController
import com.hebigat.radio.domain.repository.UserPreferences
import com.hebigat.radio.domain.repository.UserPreferencesRepository
import com.hebigat.radio.nativeaudio.AudioRoutingPolicy
import com.hebigat.radio.nativeaudio.BitPerfectAudioRouter
import com.hebigat.radio.nativeaudio.NativeAudioEngineBridge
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

class Media3PlaybackController(
    private val context: Context,
    private val trackCacheResolver: TrackCacheResolver? = null,
    private val bitPerfectAudioRouter: BitPerfectAudioRouter? = null,
    private val userPreferencesRepository: UserPreferencesRepository? = null
) : PlaybackController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlaybackUiState())
    override val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var activeQueue: List<Track> = emptyList()
    private var activeLiveTrack: Track? = null
    private var positionJob: Job? = null
    private var reconnectJob: Job? = null
    private var precacheJob: Job? = null
    private var prefsJob: Job? = null
    private var latestPrefs: UserPreferences = UserPreferences()
    private val backoffPolicy = ReconnectBackoffPolicy()

    init {
        userPreferencesRepository?.let { repo ->
            prefsJob = scope.launch {
                repo.preferences.collect { prefs ->
                    latestPrefs = prefs
                    NativeAudioEngineBridge.applyPeqProfile(prefs.peqProfile)
                    mediaController?.let { syncFromPlayer(it) }
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (activeLiveTrack != null && player.playbackState == Player.STATE_READY) {
                backoffPolicy.reset()
                reconnectJob?.cancel()
                _state.update { it.copy(radioConnectionState = RadioConnectionState.Connected) }
            }
            syncFromPlayer(player)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val controller = mediaController ?: return
            triggerPrecache(controller.currentMediaItemIndex)
        }

        override fun onPlayerError(error: PlaybackException) {
            val liveTrack = activeLiveTrack ?: return
            scheduleLiveReconnect(liveTrack)
        }
    }

    override fun connect() {
        if (controllerFuture != null) return
        val sessionToken = SessionToken(
            context,
            ComponentName(context, HebigatMediaSessionService::class.java)
        )
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { controller ->
                    mediaController = controller
                    controller.addListener(playerListener)
                    syncFromPlayer(controller)
                    startPositionUpdates()
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    override fun release() {
        positionJob?.cancel()
        positionJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        precacheJob?.cancel()
        precacheJob = null
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }

    override fun playQueue(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        cancelLiveReconnection()
        activeLiveTrack = null
        activeQueue = tracks

        val controller = mediaController ?: return
        val mediaItems = tracks.map { it.toMediaItem() }
        controller.setMediaItems(mediaItems, safeIndex, 0L)
        controller.prepare()
        controller.play()
        _state.update { it.copy(radioConnectionState = RadioConnectionState.Idle) }
        syncFromPlayer(controller)
        triggerPrecache(safeIndex)
    }

    override fun playLiveStream(track: Track) {
        cancelLiveReconnection()
        backoffPolicy.reset()
        activeLiveTrack = track
        activeQueue = listOf(track)
        _state.update {
            it.copy(
                currentTrack = track,
                queue = activeQueue,
                currentIndex = 0,
                radioConnectionState = RadioConnectionState.Connecting
            )
        }

        val controller = mediaController ?: return
        controller.setMediaItem(track.toMediaItem())
        controller.prepare()
        controller.play()
        syncFromPlayer(controller)
    }

    override fun stopLiveStream() {
        cancelLiveReconnection()
        activeLiveTrack = null
        mediaController?.stop()
        _state.update {
            it.copy(
                isPlaying = false,
                isBuffering = false,
                radioConnectionState = RadioConnectionState.Idle
            )
        }
    }

    override fun updateLiveMetadata(
        title: String,
        artist: String,
        album: String,
        artworkUri: String?
    ) {
        val currentLive = activeLiveTrack ?: return
        val updated = currentLive.copy(
            title = title,
            artist = artist,
            album = album,
            artworkUri = artworkUri ?: currentLive.artworkUri
        )
        activeLiveTrack = updated
        activeQueue = listOf(updated)
        _state.update { current ->
            if (current.currentTrack?.isLive == true) {
                current.copy(currentTrack = updated, queue = activeQueue)
            } else {
                current
            }
        }
    }

    override fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            cancelLiveReconnection()
            controller.pause()
        } else {
            val liveTrack = activeLiveTrack
            if (liveTrack != null && controller.playbackState == Player.STATE_IDLE) {
                playLiveStream(liveTrack)
                return
            }
            controller.play()
        }
        syncFromPlayer(controller)
    }

    override fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        if (_state.value.isLive) return
        controller.seekTo(positionMs.coerceAtLeast(0L))
        syncFromPlayer(controller)
    }

    override fun skipNext() {
        val controller = mediaController ?: return
        if (_state.value.isLive) return
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
        }
        syncFromPlayer(controller)
    }

    override fun skipPrevious() {
        val controller = mediaController ?: return
        if (_state.value.isLive) return
        if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
        } else {
            controller.seekTo(0L)
        }
        syncFromPlayer(controller)
    }

    private fun scheduleLiveReconnect(liveTrack: Track) {
        reconnectJob?.cancel()
        val delayMs = backoffPolicy.nextDelayMs()
        val attempt = backoffPolicy.currentAttempt
        _state.update {
            it.copy(
                isPlaying = false,
                isBuffering = true,
                radioConnectionState = RadioConnectionState.Reconnecting(
                    attempt = attempt,
                    nextRetryMs = delayMs
                )
            )
        }
        reconnectJob = scope.launch {
            delay(delayMs)
            val controller = mediaController ?: return@launch
            if (activeLiveTrack?.id != liveTrack.id) return@launch
            _state.update { it.copy(radioConnectionState = RadioConnectionState.Connecting) }
            controller.setMediaItem(liveTrack.toMediaItem())
            controller.prepare()
            controller.play()
        }
    }

    private fun cancelLiveReconnection() {
        reconnectJob?.cancel()
        reconnectJob = null
    }

    private fun triggerPrecache(currentIndex: Int) {
        val resolver = trackCacheResolver ?: return
        if (activeLiveTrack != null || activeQueue.isEmpty()) return
        val queueSnapshot = activeQueue
        precacheJob?.cancel()
        precacheJob = scope.launch {
            resolver.precacheUpcoming(
                queue = queueSnapshot,
                currentIndex = currentIndex,
                lookahead = 2
            )
        }
    }

    private fun startPositionUpdates() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null && controller.isPlaying && activeLiveTrack == null) {
                    _state.update { current ->
                        current.copy(
                            positionMs = controller.currentPosition.coerceAtLeast(0L),
                            durationMs = controller.duration.coerceAtLeast(0L)
                        )
                    }
                }
                delay(500L)
            }
        }
    }

    private fun syncFromPlayer(player: Player) {
        val index = player.currentMediaItemIndex
        val currentTrack = activeLiveTrack ?: activeQueue.getOrNull(index)
        val isLive = currentTrack?.isLive == true ||
            (player.currentMediaItem?.mediaMetadata?.extras?.getBoolean(
                LiveSafeForwardingPlayer.EXTRA_IS_LIVE,
                false
            ) == true)

        val sampleRate = when (val src = currentTrack?.source) {
            is TrackSource.Local -> src.sampleRate
            else -> 44_100
        }
        val bitDepth = when (val src = currentTrack?.source) {
            is TrackSource.Local -> src.bitDepth
            else -> 16
        }

        val pipelineState = if (currentTrack != null) {
            val router = bitPerfectAudioRouter
            if (router != null) {
                val decision = router.applyRoutingForTrack(
                    sampleRateHz = sampleRate,
                    bitDepth = bitDepth,
                    exclusiveBitPerfectEnabled = latestPrefs.exclusiveBitPerfectEnabled,
                    allowEqOverride = latestPrefs.allowEqInBitPerfectMode
                )
                AudioRoutingPolicy.buildPipelineState(
                    sourceFormat = currentTrack.formatBadge,
                    decoderLabel = NativeAudioEngineBridge.engineVersion(),
                    dacState = router.dacState.value,
                    decision = decision,
                    peqProfile = latestPrefs.peqProfile
                )
            } else {
                AudioPipelineState(
                    sourceFormat = currentTrack.formatBadge,
                    decoder = NativeAudioEngineBridge.engineVersion(),
                    dspStatus = "Bypassed",
                    outputDevice = "Android AudioTrack",
                    hardwareSampleRateHz = sampleRate,
                    isBitPerfect = false
                )
            }
        } else {
            AudioPipelineState()
        }

        val commands = player.availableCommands
        val connectionState = if (isLive) {
            when {
                _state.value.radioConnectionState is RadioConnectionState.Reconnecting ->
                    _state.value.radioConnectionState
                player.playbackState == Player.STATE_BUFFERING ->
                    RadioConnectionState.Connecting
                player.isPlaying || player.playbackState == Player.STATE_READY ->
                    RadioConnectionState.Connected
                else -> _state.value.radioConnectionState
            }
        } else {
            RadioConnectionState.Idle
        }

        _state.value = PlaybackUiState(
            currentTrack = currentTrack,
            queue = activeQueue,
            currentIndex = index,
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = if (isLive) 0L else player.currentPosition.coerceAtLeast(0L),
            durationMs = if (isLive) 0L else player.duration.coerceAtLeast(0L),
            canSeek = !isLive && commands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM),
            canSkipNext = !isLive && player.hasNextMediaItem() &&
                commands.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM),
            canSkipPrevious = !isLive && (player.hasPreviousMediaItem() || player.currentPosition > 0L) &&
                commands.contains(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM),
            pipelineState = pipelineState,
            radioConnectionState = connectionState
        )
    }

    private fun Track.toMediaItem(): MediaItem {
        val extras = Bundle().apply {
            putBoolean(LiveSafeForwardingPlayer.EXTRA_IS_LIVE, isLive)
            putString(LiveSafeForwardingPlayer.EXTRA_FORMAT_BADGE, formatBadge)
            if (source is TrackSource.Local) {
                putInt(LiveSafeForwardingPlayer.EXTRA_SAMPLE_RATE, source.sampleRate)
                putInt(LiveSafeForwardingPlayer.EXTRA_BIT_DEPTH, source.bitDepth)
            }
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artworkUri?.let { Uri.parse(it) })
            .setExtras(extras)
            .build()

        val resolvedUri = trackCacheResolver?.resolvePlaybackUri(this) ?: source.playbackUri
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(resolvedUri)
            .setMediaMetadata(metadata)
            .build()
    }
}
