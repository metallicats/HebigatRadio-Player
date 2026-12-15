package com.hebigat.radio.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hebigat.radio.domain.model.PeqProfile
import com.hebigat.radio.domain.repository.UserPreferences
import com.hebigat.radio.domain.repository.UserPreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.hebigatDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "hebigat_preferences"
)

class UserPreferencesRepositoryImpl(
    private val context: Context
) : UserPreferencesRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val preferences: Flow<UserPreferences> = context.hebigatDataStore.data.map { prefs ->
        val decodedPeq = prefs[KEY_PEQ_PROFILE_JSON]?.let { raw ->
            runCatching { json.decodeFromString<PeqProfile>(raw) }.getOrNull()
        } ?: PeqProfile()

        UserPreferences(
            selectedFolderFilter = prefs[KEY_SELECTED_FOLDER],
            exclusiveBitPerfectEnabled = prefs[KEY_EXCLUSIVE_BIT_PERFECT] ?: false,
            allowEqInBitPerfectMode = prefs[KEY_ALLOW_EQ_IN_BIT_PERFECT] ?: false,
            subwaveBaseUrl = prefs[KEY_SUBWAVE_BASE_URL].orEmpty(),
            peqProfile = decodedPeq,
            playlistExtractorEndpoint = prefs[KEY_PLAYLIST_EXTRACTOR_URL].orEmpty()
        )
    }

    override suspend fun setSelectedFolderFilter(folderPath: String?) {
        context.hebigatDataStore.edit { prefs ->
            if (folderPath.isNullOrBlank()) {
                prefs.remove(KEY_SELECTED_FOLDER)
            } else {
                prefs[KEY_SELECTED_FOLDER] = folderPath
            }
        }
    }

    override suspend fun setExclusiveBitPerfectEnabled(enabled: Boolean) {
        context.hebigatDataStore.edit { prefs ->
            prefs[KEY_EXCLUSIVE_BIT_PERFECT] = enabled
        }
    }

    override suspend fun setAllowEqInBitPerfectMode(enabled: Boolean) {
        context.hebigatDataStore.edit { prefs ->
            prefs[KEY_ALLOW_EQ_IN_BIT_PERFECT] = enabled
        }
    }

    override suspend fun setSubwaveBaseUrl(url: String) {
        context.hebigatDataStore.edit { prefs ->
            prefs[KEY_SUBWAVE_BASE_URL] = url.trim()
        }
    }

    override suspend fun setPeqProfile(profile: PeqProfile) {
        val serialized = json.encodeToString(profile)
        context.hebigatDataStore.edit { prefs ->
            prefs[KEY_PEQ_PROFILE_JSON] = serialized
        }
    }

    override suspend fun setPlaylistExtractorEndpoint(url: String) {
        context.hebigatDataStore.edit { prefs ->
            prefs[KEY_PLAYLIST_EXTRACTOR_URL] = url.trim()
        }
    }

    companion object {
        private val KEY_SELECTED_FOLDER = stringPreferencesKey("selected_folder_filter")
        private val KEY_EXCLUSIVE_BIT_PERFECT = booleanPreferencesKey("exclusive_bit_perfect")
        private val KEY_ALLOW_EQ_IN_BIT_PERFECT = booleanPreferencesKey("allow_eq_in_bit_perfect")
        private val KEY_SUBWAVE_BASE_URL = stringPreferencesKey("subwave_base_url")
        private val KEY_PEQ_PROFILE_JSON = stringPreferencesKey("peq_profile_json")
        private val KEY_PLAYLIST_EXTRACTOR_URL = stringPreferencesKey("playlist_extractor_url")
    }
}
