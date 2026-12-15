package com.hebigat.radio.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaServerDao {
    @Query("SELECT * FROM media_servers ORDER BY name ASC")
    fun observeAll(): Flow<List<MediaServerEntity>>

    @Query("SELECT * FROM media_servers WHERE id = :serverId LIMIT 1")
    suspend fun getById(serverId: String): MediaServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(server: MediaServerEntity)

    @Query("UPDATE media_servers SET lastSyncedEpochMs = :syncedAt WHERE id = :serverId")
    suspend fun updateLastSynced(serverId: String, syncedAt: Long)

    @Query("DELETE FROM media_servers WHERE id = :serverId")
    suspend fun deleteById(serverId: String)
}
