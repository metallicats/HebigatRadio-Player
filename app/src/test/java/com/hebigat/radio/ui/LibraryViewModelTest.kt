package com.hebigat.radio.ui

import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.model.TrackSource
import com.hebigat.radio.domain.repository.LocalLibraryRepository
import com.hebigat.radio.ui.library.LibraryViewModel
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
class LibraryViewModelTest {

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
    fun scanLibrary_updatesTracksAndFolderFilter() = runTest {
        val fakeRepo = FakeLocalLibraryRepository()
        val viewModel = LibraryViewModel(fakeRepo)

        val collectJob = launch { viewModel.uiState.collect() }

        viewModel.scanLibrary()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isScanning)
        assertEquals(2, viewModel.uiState.value.tracks.size)
        assertEquals("Indexed 2 local tracks", viewModel.uiState.value.statusMessage)

        viewModel.selectFolder("Music/Jazz")
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.tracks.size)
        assertEquals("Blue in Green", viewModel.uiState.value.tracks.first().title)

        collectJob.cancel()
    }

    private class FakeLocalLibraryRepository : LocalLibraryRepository {
        private val tracksFlow = MutableStateFlow<List<Track>>(emptyList())
        private val foldersFlow = MutableStateFlow<List<String>>(emptyList())

        override fun observeTracks(): Flow<List<Track>> = tracksFlow
        override fun observeFolders(): Flow<List<String>> = foldersFlow

        override suspend fun scanLocalAudio(folderFilter: String?): Int {
            val sample = listOf(
                Track(
                    id = "local:1",
                    title = "Blue in Green",
                    artist = "Miles Davis",
                    album = "Kind of Blue",
                    durationMs = 337_000L,
                    folderPath = "Music/Jazz",
                    mimeType = "audio/flac",
                    source = TrackSource.Local("content://1", "/Music/Jazz/1.flac", 96_000, 24)
                ),
                Track(
                    id = "local:2",
                    title = "Time",
                    artist = "Pink Floyd",
                    album = "DSOTM",
                    durationMs = 413_000L,
                    folderPath = "Music/Rock",
                    mimeType = "audio/flac",
                    source = TrackSource.Local("content://2", "/Music/Rock/2.flac", 44_100, 16)
                )
            )
            tracksFlow.value = sample
            foldersFlow.value = listOf("Music/Jazz", "Music/Rock")
            return sample.size
        }
    }
}
