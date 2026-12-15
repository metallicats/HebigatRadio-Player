package com.hebigat.radio.ui

import com.hebigat.radio.domain.model.DjRequestResult
import com.hebigat.radio.domain.model.DjTranscriptEntry
import com.hebigat.radio.domain.model.PlaybackUiState
import com.hebigat.radio.domain.model.ResolvedStream
import com.hebigat.radio.domain.model.StreamQualityPreference
import com.hebigat.radio.domain.model.SubwaveNowPlaying
import com.hebigat.radio.domain.model.SubwaveSession
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.player.PlaybackController
import com.hebigat.radio.domain.repository.SubwaveRepository
import com.hebigat.radio.domain.repository.UserPreferences
import com.hebigat.radio.domain.repository.UserPreferencesRepository
import com.hebigat.radio.ui.radio.RadioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RadioViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun configureUrl_startLivePlayback_andSubmitDjRequest_refreshesSession() = runTest {
        val fakeSubwave = FakeSubwaveRepository()
        val fakePrefs = FakeUserPreferencesRepository()
        val fakePlayer = FakePlaybackController()

        val vm = RadioViewModel(
            subwaveRepository = fakeSubwave,
            userPreferencesRepository = fakePrefs,
            playbackController = fakePlayer,
            enablePolling = false
        )

        val collectJob = launch { vm.uiState.collect() }

        vm.saveServerUrl("https://radio.example.com")
        advanceUntilIdle()

        assertEquals("https://radio.example.com", vm.uiState.value.serverUrl)
        assertEquals("Late Night Groove", vm.uiState.value.nowPlaying?.title)

        vm.toggleLivePlayback()
        advanceUntilIdle()

        assertTrue(fakePlayer.lastLiveTrack?.isLive == true)
        assertEquals("https://radio.example.com/stream.flac", fakePlayer.lastLiveTrack?.source?.playbackUri)

        val sessionCountBeforeRequest = fakeSubwave.sessionFetchCount
        vm.onRequestInputChanged("Play something upbeat from the 90s")
        vm.submitDjRequest()
        advanceUntilIdle()

        assertEquals("", vm.uiState.value.requestInput)
        assertTrue(vm.uiState.value.requestStatusMessage?.contains("Got it!") == true)
        assertEquals(sessionCountBeforeRequest + 1, fakeSubwave.sessionFetchCount)

        collectJob.cancel()
    }

    private class FakeSubwaveRepository : SubwaveRepository {
        var sessionFetchCount = 0

        override suspend fun resolveStreamUrl(
            baseUrl: String,
            preference: StreamQualityPreference
        ): Result<ResolvedStream> = Result.success(
            ResolvedStream(
                streamUrl = "$baseUrl/stream.flac",
                mimeType = "audio/flac",
                formatLabel = "FLAC LIVE"
            )
        )

        override suspend fun fetchNowPlaying(baseUrl: String): Result<SubwaveNowPlaying> = Result.success(
            SubwaveNowPlaying(
                title = "Late Night Groove",
                artist = "Hebigat Collective",
                stationBadge = "HEBIGAT LIVE"
            )
        )

        override suspend fun fetchSession(baseUrl: String): Result<SubwaveSession> {
            sessionFetchCount += 1
            return Result.success(
                SubwaveSession(
                    stationBadge = "HEBIGAT LIVE",
                    djName = "DJ Hebigat",
                    entries = listOf(
                        DjTranscriptEntry("1", "DJ Hebigat", "Welcome to the live session!", "16:00")
                    )
                )
            )
        }

        override suspend fun submitDjRequest(baseUrl: String, prompt: String): Result<DjRequestResult> {
            return Result.success(
                DjRequestResult(accepted = true, statusMessage = "Got it! Queuing 90s vibes.", queuePosition = 1)
            )
        }
    }

    private class FakeUserPreferencesRepository : UserPreferencesRepository {
        private val flow = MutableStateFlow(UserPreferences())
        override val preferences: Flow<UserPreferences> = flow
        override suspend fun setSelectedFolderFilter(folderPath: String?) {
            flow.value = flow.value.copy(selectedFolderFilter = folderPath)
        }
        override suspend fun setExclusiveBitPerfectEnabled(enabled: Boolean) {
            flow.value = flow.value.copy(exclusiveBitPerfectEnabled = enabled)
        }
        override suspend fun setAllowEqInBitPerfectMode(enabled: Boolean) {
            flow.value = flow.value.copy(allowEqInBitPerfectMode = enabled)
        }
        override suspend fun setSubwaveBaseUrl(url: String) {
            flow.value = flow.value.copy(subwaveBaseUrl = url)
        }
        override suspend fun setPeqProfile(profile: com.hebigat.radio.domain.model.PeqProfile) {
            flow.value = flow.value.copy(peqProfile = profile)
        }
        override suspend fun setPlaylistExtractorEndpoint(url: String) {
            flow.value = flow.value.copy(playlistExtractorEndpoint = url)
        }
    }

    private class FakePlaybackController : PlaybackController {
        private val _state = MutableStateFlow(PlaybackUiState())
        override val state: StateFlow<PlaybackUiState> = _state
        var lastLiveTrack: Track? = null

        override fun connect() {}
        override fun release() {}
        override fun playQueue(tracks: List<Track>, startIndex: Int) {}
        override fun playLiveStream(track: Track) {
            lastLiveTrack = track
            _state.value = _state.value.copy(currentTrack = track, isPlaying = true)
        }
        override fun stopLiveStream() {
            _state.value = _state.value.copy(isPlaying = false)
        }
        override fun updateLiveMetadata(title: String, artist: String, album: String, artworkUri: String?) {}
        override fun togglePlayPause() {}
        override fun seekTo(positionMs: Long) {}
        override fun skipNext() {}
        override fun skipPrevious() {}
    }
}
