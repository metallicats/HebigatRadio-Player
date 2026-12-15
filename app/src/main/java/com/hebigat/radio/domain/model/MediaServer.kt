package com.hebigat.radio.domain.model

enum class ServerType {
    OPENSUBSONIC,
    JELLYFIN
}

data class MediaServer(
    val id: String,
    val name: String,
    val type: ServerType,
    val baseUrl: String,
    val username: String,
    val lastSyncedEpochMs: Long = 0L
)
