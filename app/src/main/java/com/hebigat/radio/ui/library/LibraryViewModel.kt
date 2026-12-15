package com.hebigat.radio.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.repository.LocalLibraryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUiState(
    val tracks: List<Track> = emptyList(),
    val folders: List<String> = emptyList(),
    val selectedFolder: String? = null,
    val isScanning: Boolean = false,
    val statusMessage: String? = null
)

class LibraryViewModel(
    private val localLibraryRepository: LocalLibraryRepository
) : ViewModel() {

    private val selectedFolder = MutableStateFlow<String?>(null)
    private val isScanning = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LibraryUiState> = combine(
        localLibraryRepository.observeTracks(),
        localLibraryRepository.observeFolders(),
        selectedFolder,
        isScanning,
        statusMessage
    ) { tracks, folders, activeFolder, scanning, message ->
        val filteredTracks = if (activeFolder.isNullOrBlank()) {
            tracks
        } else {
            tracks.filter { it.folderPath == activeFolder }
        }
        LibraryUiState(
            tracks = filteredTracks,
            folders = folders,
            selectedFolder = activeFolder,
            isScanning = scanning,
            statusMessage = message
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryUiState()
    )

    fun selectFolder(folder: String?) {
        selectedFolder.value = folder
    }

    fun scanLibrary() {
        if (isScanning.value) return
        viewModelScope.launch {
            isScanning.value = true
            statusMessage.value = "Scanning local storage..."
            runCatching {
                localLibraryRepository.scanLocalAudio(folderFilter = null)
            }.onSuccess { count ->
                statusMessage.value = "Indexed $count local tracks"
            }.onFailure { err ->
                statusMessage.value = "Scan failed: ${err.message ?: "Unknown error"}"
            }
            isScanning.value = false
        }
    }

    companion object {
        fun factory(repository: LocalLibraryRepository): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LibraryViewModel(repository) as T
                }
            }
        }
    }
}
