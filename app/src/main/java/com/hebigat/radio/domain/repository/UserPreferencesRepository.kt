package com.hebigat.radio.domain.repository

import com.hebigat.radio.domain.model.PeqProfile
import kotlinx.coroutines.flow.Flow

data class UserPreferences(
    val selectedFolderFilter: String? = null,
    val exclusiveBitPerfectEnabled: Boolean = false,
    val allowEqInBitPerfectMode: Boolean = false,
    val subwaveBaseUrl: String = "",
    val peqProfile: PeqProfile = PeqProfile(),
    val playlistExtractorEndpoint: String = ""
)

interface UserPreferencesRepository {
    val preferences: Flow<UserPreferences>
    suspend fun setSelectedFolderFilter(folderPath: String?)
    suspend fun setExclusiveBitPerfectEnabled(enabled: Boolean)
    suspend fun setAllowEqInBitPerfectMode(enabled: Boolean)
    suspend fun setSubwaveBaseUrl(url: String)
    suspend fun setPeqProfile(profile: PeqProfile)
    suspend fun setPlaylistExtractorEndpoint(url: String)
}
