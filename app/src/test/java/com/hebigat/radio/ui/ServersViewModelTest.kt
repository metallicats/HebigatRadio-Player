package com.hebigat.radio.ui

import com.hebigat.radio.domain.model.MediaServer
import com.hebigat.radio.domain.model.ServerType
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.model.TrackSource
import com.hebigat.radio.domain.repository.MediaServerRepository
import com.hebigat.radio.ui.servers.ServersViewModel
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServersViewModelTest {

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
    fun addServer_authenticatesAndSyncsTracks() = runTest {
        val fakeRepo = FakeMediaServerRepository()
        val vm = ServersViewModel(fakeRepo)

        val collectJob = launch { vm.uiState.collect() }

        vm.addServer(
            name = "Home Navidrome",
            type = ServerType.OPENSUBSONIC,
            baseUrl = "https://navi.example.com",
            username = "alice",
            password = "secret"
        )
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isBusy)
        assertEquals(1, vm.uiState.value.servers.size)
        assertEquals(1, vm.uiState.value.tracks.size)
        assertEquals("Synced 1 tracks from Home Navidrome", vm.uiState.value.statusMessage)

        collectJob.cancel()
    }

    private class FakeMediaServerRepository : MediaServerRepository {
        private val serversFlow = MutableStateFlow<List<MediaServer>>(emptyList())
        private val tracksFlow = MutableStateFlow<List<Track>>(emptyList())

        override fun observeServers(): Flow<List<MediaServer>> = serversFlow
        override fun observeRemoteTracks(): Flow<List<Track>> = tracksFlow

        override suspend fun addAndAuthenticateServer(
            name: String,
            type: ServerType,
            baseUrl: String,
            username: String,
            password: String
        ): Result<MediaServer> {
            val server = MediaServer("srv-1", name, type, baseUrl, username)
            serversFlow.value = listOf(server)
            return Result.success(server)
        }

        override suspend fun syncServerLibrary(serverId: String): Result<Int> {
            tracksFlow.value = listOf(
                Track(
                    id = "remote:srv-1:1",
                    title = "Paranoid Android",
                    artist = "Radiohead",
                    album = "OK Computer",
                    durationMs = 387_000L,
                    mimeType = "audio/flac",
                    source = TrackSource.RemoteServer("srv-1", "1", "https://navi.example.com/stream/1")
                )
            )
            return Result.success(1)
        }

        override suspend fun deleteServer(serverId: String) {
            serversFlow.value = emptyList()
            tracksFlow.value = emptyList()
        }

        override suspend fun clearTrackCache(): Long = 0L
    }
}
