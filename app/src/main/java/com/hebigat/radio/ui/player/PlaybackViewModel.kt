package com.hebigat.radio.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hebigat.radio.domain.model.PlaybackUiState
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.player.PlaybackController
import com.hebigat.radio.domain.repository.UserPreferences
import com.hebigat.radio.domain.repository.UserPreferencesRepository
import com.hebigat.radio.nativeaudio.BitPerfectAudioRouter
import com.hebigat.radio.nativeaudio.UsbDacState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PlaybackViewModel(
    private val playbackController: PlaybackController,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val bitPerfectAudioRouter: BitPerfectAudioRouter
) : ViewModel() {

    val uiState: StateFlow<PlaybackUiState> = playbackController.state
    val dacState: StateFlow<UsbDacState> = bitPerfectAudioRouter.dacState
    val preferences: StateFlow<UserPreferences> = userPreferencesRepository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UserPreferences()
    )

    fun playQueue(tracks: List<Track>, startIndex: Int) {
        playbackController.playQueue(tracks, startIndex)
    }

    fun togglePlayPause() {
        playbackController.togglePlayPause()
    }

    fun seekTo(positionMs: Long) {
        playbackController.seekTo(positionMs)
    }

    fun skipNext() {
        playbackController.skipNext()
    }

    fun skipPrevious() {
        playbackController.skipPrevious()
    }

    fun setExclusiveBitPerfect(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setExclusiveBitPerfectEnabled(enabled)
        }
    }

    fun setAllowEqInBitPerfect(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAllowEqInBitPerfectMode(enabled)
        }
    }

    fun refreshUsbDac() {
        bitPerfectAudioRouter.refreshDevices()
    }

    companion object {
        fun factory(
            controller: PlaybackController,
            userPreferencesRepository: UserPreferencesRepository,
            bitPerfectAudioRouter: BitPerfectAudioRouter
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return PlaybackViewModel(
                        playbackController = controller,
                        userPreferencesRepository = userPreferencesRepository,
                        bitPerfectAudioRouter = bitPerfectAudioRouter
                    ) as T
                }
            }
        }
    }
}
