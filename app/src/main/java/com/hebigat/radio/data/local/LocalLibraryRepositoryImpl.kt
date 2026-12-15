package com.hebigat.radio.data.local

import com.hebigat.radio.data.local.db.TrackDao
import com.hebigat.radio.data.local.scanner.LocalAudioScanner
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.repository.LocalLibraryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class LocalLibraryRepositoryImpl(
    private val trackDao: TrackDao,
    private val scanner: LocalAudioScanner,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : LocalLibraryRepository {

    override fun observeTracks(): Flow<List<Track>> {
        return trackDao.observeLocalTracks().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun observeFolders(): Flow<List<String>> {
        return trackDao.observeLocalFolders()
    }

    override suspend fun scanLocalAudio(folderFilter: String?): Int = withContext(ioDispatcher) {
        val scanned = scanner.scan(folderFilter)
        trackDao.replaceLocalTracks(scanned)
        scanned.size
    }
}
