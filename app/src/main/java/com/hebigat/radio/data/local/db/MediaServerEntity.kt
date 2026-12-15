package com.hebigat.radio.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.hebigat.radio.domain.model.MediaServer
import com.hebigat.radio.domain.model.ServerType

@Entity(tableName = "media_servers")
data class MediaServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val serverType: String,
    val baseUrl: String,
    val username: String,
    val authSecret: String,
    val remoteUserId: String,
    val lastSyncedEpochMs: Long
) {
    fun toDomain(): MediaServer = MediaServer(
        id = id,
        name = name,
        type = runCatching { ServerType.valueOf(serverType) }.getOrDefault(ServerType.OPENSUBSONIC),
        baseUrl = baseUrl,
        username = username,
        lastSyncedEpochMs = lastSyncedEpochMs
    )
}
