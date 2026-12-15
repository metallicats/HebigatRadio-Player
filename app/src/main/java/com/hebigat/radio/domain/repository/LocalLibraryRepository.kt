package com.hebigat.radio.domain.repository

import com.hebigat.radio.domain.model.Track
import kotlinx.coroutines.flow.Flow

interface LocalLibraryRepository {
    fun observeTracks(): Flow<List<Track>>
    fun observeFolders(): Flow<List<String>>
    suspend fun scanLocalAudio(folderFilter: String? = null): Int
}
