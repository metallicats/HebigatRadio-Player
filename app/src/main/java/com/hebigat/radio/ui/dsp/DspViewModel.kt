package com.hebigat.radio.ui.dsp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hebigat.radio.domain.dsp.AutoEqParser
import com.hebigat.radio.domain.model.PeqProfile
import com.hebigat.radio.domain.playlist.PlaylistSyncManager
import com.hebigat.radio.domain.playlist.PlaylistSyncState
import com.hebigat.radio.domain.repository.UserPreferencesRepository
import com.hebigat.radio.nativeaudio.NativeAudioEngineBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class DspUiState(
    val peqProfile: PeqProfile = PeqProfile(),
    val exclusiveBitPerfectEnabled: Boolean = false,
    val allowEqInBitPerfectMode: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isPlaylistSyncSupported: Boolean = false,
    val extractorEndpointUrl: String = "",
    val playlistSyncState: PlaylistSyncState = PlaylistSyncState.Idle
) {
    val isBitPerfectBypassNoticeVisible: Boolean
        get() = peqProfile.enabled && exclusiveBitPerfectEnabled && !allowEqInBitPerfectMode
}

class DspViewModel(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val playlistSyncManager: PlaylistSyncManager
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)
    private var currentProfileCache: PeqProfile = PeqProfile()

    val uiState: StateFlow<DspUiState> = combine(
        userPreferencesRepository.preferences,
        playlistSyncManager.syncState,
        statusMessage,
        errorMessage
    ) { prefs, syncState, status, error ->
        currentProfileCache = prefs.peqProfile
        DspUiState(
            peqProfile = prefs.peqProfile,
            exclusiveBitPerfectEnabled = prefs.exclusiveBitPerfectEnabled,
            allowEqInBitPerfectMode = prefs.allowEqInBitPerfectMode,
            statusMessage = status,
            errorMessage = error,
            isPlaylistSyncSupported = playlistSyncManager.isSupported,
            extractorEndpointUrl = prefs.playlistExtractorEndpoint,
            playlistSyncState = syncState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DspUiState(isPlaylistSyncSupported = playlistSyncManager.isSupported)
    )

    fun setPeqEnabled(enabled: Boolean) {
        updateProfile(currentProfileCache.copy(enabled = enabled))
    }

    fun setPreampDb(preampDb: Double) {
        val rounded = (preampDb * 10.0).roundToInt() / 10.0
        updateProfile(currentProfileCache.copy(preampDb = rounded))
    }

    fun setReplayGainDb(replayGainDb: Double) {
        val rounded = (replayGainDb * 10.0).roundToInt() / 10.0
        updateProfile(currentProfileCache.copy(replayGainDb = rounded))
    }

    fun setBandGain(bandId: Int, gainDb: Double) {
        val rounded = (gainDb * 10.0).roundToInt() / 10.0
        val updatedBands = currentProfileCache.bands.map { band ->
            if (band.id == bandId) band.copy(gainDb = rounded) else band
        }
        updateProfile(currentProfileCache.copy(bands = updatedBands))
    }

    fun setBandEnabled(bandId: Int, enabled: Boolean) {
        val updatedBands = currentProfileCache.bands.map { band ->
            if (band.id == bandId) band.copy(enabled = enabled) else band
        }
        updateProfile(currentProfileCache.copy(bands = updatedBands))
    }

    fun applyFlatPreset() {
        statusMessage.value = "Reset to Flat 5-band profile"
        errorMessage.value = null
        updateProfile(PeqProfile(name = "Flat", enabled = false))
    }

    fun applyHarmanPreset() {
        statusMessage.value = "Applied Harman Target 64-bit PEQ preset"
        errorMessage.value = null
        updateProfile(PeqProfile.harmanWarmPreset())
    }

    fun importAutoEqProfile(profileName: String, content: String) {
        AutoEqParser.parse(profileName, content)
            .onSuccess { parsed ->
                errorMessage.value = null
                statusMessage.value =
                    "Imported '${parsed.name}' (${parsed.bands.size} biquad filters, Preamp ${parsed.preampDb} dB)"
                updateProfile(parsed)
            }
            .onFailure { err ->
                statusMessage.value = null
                errorMessage.value = err.message ?: "Invalid AutoEQ .txt file"
            }
    }

    fun startPlaylistSync(playlistUrl: String, extractorEndpointUrl: String) {
        if (!playlistSyncManager.isSupported) return
        val cleanedPlaylist = playlistUrl.trim()
        if (cleanedPlaylist.isEmpty()) {
            errorMessage.value = "Enter a playlist URL to sync."
            return
        }
        viewModelScope.launch {
            errorMessage.value = null
            userPreferencesRepository.setPlaylistExtractorEndpoint(extractorEndpointUrl.trim())
            playlistSyncManager.enqueuePlaylistSync(cleanedPlaylist, extractorEndpointUrl.trim())
        }
    }

    fun cancelPlaylistSync() {
        if (!playlistSyncManager.isSupported) return
        playlistSyncManager.cancelSync()
    }

    private fun updateProfile(profile: PeqProfile) {
        currentProfileCache = profile
        NativeAudioEngineBridge.applyPeqProfile(profile)
        viewModelScope.launch {
            userPreferencesRepository.setPeqProfile(profile)
        }
    }

    companion object {
        fun factory(
            userPreferencesRepository: UserPreferencesRepository,
            playlistSyncManager: PlaylistSyncManager
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return DspViewModel(
                        userPreferencesRepository = userPreferencesRepository,
                        playlistSyncManager = playlistSyncManager
                    ) as T
                }
            }
        }
    }
}
