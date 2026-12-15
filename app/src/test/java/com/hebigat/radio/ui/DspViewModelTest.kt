package com.hebigat.radio.ui

import com.hebigat.radio.domain.model.PeqProfile
import com.hebigat.radio.domain.playlist.PlaylistSyncManager
import com.hebigat.radio.domain.playlist.PlaylistSyncState
import com.hebigat.radio.domain.repository.UserPreferences
import com.hebigat.radio.domain.repository.UserPreferencesRepository
import com.hebigat.radio.ui.dsp.DspViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DspViewModelTest {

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
    fun importAutoEq_updatesProfile_andRespectsFlavorPlaylistGating() = runTest {
        val prefsRepo = FakePrefsRepo()
        val playStoreSync = FakePlaylistSyncManager(isSupported = false)
        val playStoreVm = DspViewModel(prefsRepo, playStoreSync)

        val job1 = launch { playStoreVm.uiState.collect() }

        playStoreVm.importAutoEqProfile(
            "Planar Target",
            """
            Preamp: -4.5 dB
            Filter 1: ON LSC Fc 90 Hz Gain 4.5 dB Q 0.71
            Filter 2: ON PK Fc 2100 Hz Gain -2.0 dB Q 1.50
            """.trimIndent()
        )
        advanceUntilIdle()

        assertEquals("Planar Target", playStoreVm.uiState.value.peqProfile.name)
        assertTrue(playStoreVm.uiState.value.peqProfile.enabled)
        assertEquals(2, playStoreVm.uiState.value.peqProfile.bands.size)

        // playStore flavor must block external playlist sync
        assertFalse(playStoreVm.uiState.value.isPlaylistSyncSupported)
        playStoreVm.startPlaylistSync("https://open.spotify.com/playlist/123", "https://ext.example.com")
        advanceUntilIdle()
        assertEquals(0, playStoreSync.enqueueCount)
        job1.cancel()

        // full flavor allows external playlist sync
        val fullSync = FakePlaylistSyncManager(isSupported = true)
        val fullVm = DspViewModel(prefsRepo, fullSync)
        val job2 = launch { fullVm.uiState.collect() }
        advanceUntilIdle()

        assertTrue(fullVm.uiState.value.isPlaylistSyncSupported)
        fullVm.startPlaylistSync("https://open.spotify.com/playlist/123", "https://ext.example.com")
        advanceUntilIdle()
        assertEquals(1, fullSync.enqueueCount)
        job2.cancel()
    }

    private class FakePrefsRepo : UserPreferencesRepository {
        private val flow = MutableStateFlow(UserPreferences())
        override val preferences: Flow<UserPreferences> = flow
        override suspend fun setSelectedFolderFilter(folderPath: String?) {}
        override suspend fun setExclusiveBitPerfectEnabled(enabled: Boolean) {
            flow.value = flow.value.copy(exclusiveBitPerfectEnabled = enabled)
        }
        override suspend fun setAllowEqInBitPerfectMode(enabled: Boolean) {
            flow.value = flow.value.copy(allowEqInBitPerfectMode = enabled)
        }
        override suspend fun setSubwaveBaseUrl(url: String) {}
        override suspend fun setPeqProfile(profile: PeqProfile) {
            flow.value = flow.value.copy(peqProfile = profile)
        }
        override suspend fun setPlaylistExtractorEndpoint(url: String) {
            flow.value = flow.value.copy(playlistExtractorEndpoint = url)
        }
    }

    private class FakePlaylistSyncManager(
        override val isSupported: Boolean
    ) : PlaylistSyncManager {
        var enqueueCount = 0
        private val state = MutableStateFlow<PlaylistSyncState>(PlaylistSyncState.Idle)
        override val syncState: Flow<PlaylistSyncState> = state

        override fun enqueuePlaylistSync(playlistUrl: String, extractorEndpointUrl: String) {
            enqueueCount += 1
            state.value = PlaylistSyncState.Running("Queued")
        }

        override fun cancelSync() {
            state.value = PlaylistSyncState.Idle
        }
    }
}
