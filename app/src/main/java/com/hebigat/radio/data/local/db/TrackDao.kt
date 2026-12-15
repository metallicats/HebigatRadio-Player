package com.hebigat.radio.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE sourceType = 'LOCAL' ORDER BY folderPath ASC, album ASC, title ASC")
    fun observeLocalTracks(): Flow<List<TrackEntity>>

    @Query("SELECT DISTINCT folderPath FROM tracks WHERE sourceType = 'LOCAL' AND folderPath != '' ORDER BY folderPath ASC")
    fun observeLocalFolders(): Flow<List<String>>

    @Query("SELECT * FROM tracks WHERE sourceType = 'REMOTE' ORDER BY album ASC, title ASC")
    fun observeRemoteTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
    suspend fun getTrackById(trackId: String): TrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tracks: List<TrackEntity>)

    @Query("DELETE FROM tracks WHERE sourceType = 'LOCAL'")
    suspend fun clearLocalTracks()

    @Query("DELETE FROM tracks WHERE sourceType = 'REMOTE' AND serverId = :serverId")
    suspend fun deleteServerTracks(serverId: String)

    @Query("UPDATE tracks SET cachedFilePath = :cachedPath WHERE id = :trackId")
    suspend fun updateCachedFilePath(trackId: String, cachedPath: String?)

    @Query("UPDATE tracks SET cachedFilePath = NULL WHERE sourceType = 'REMOTE'")
    suspend fun clearAllCachedFilePaths()

    @Transaction
    suspend fun replaceLocalTracks(tracks: List<TrackEntity>) {
        clearLocalTracks()
        if (tracks.isNotEmpty()) {
            upsertAll(tracks)
        }
    }

    @Transaction
    suspend fun replaceServerTracks(serverId: String, tracks: List<TrackEntity>) {
        deleteServerTracks(serverId)
        if (tracks.isNotEmpty()) {
            upsertAll(tracks)
        }
    }
}
