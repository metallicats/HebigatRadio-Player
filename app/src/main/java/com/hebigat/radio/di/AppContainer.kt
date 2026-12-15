package com.hebigat.radio.di

import android.content.Context
import com.hebigat.radio.data.cache.SmartTrackCacheManager
import com.hebigat.radio.data.local.LocalLibraryRepositoryImpl
import com.hebigat.radio.data.local.db.HebigatDatabase
import com.hebigat.radio.data.local.scanner.LocalAudioScanner
import com.hebigat.radio.data.playlist.FlavorPlaylistSyncManager
import com.hebigat.radio.data.preferences.UserPreferencesRepositoryImpl
import com.hebigat.radio.data.remote.JellyfinClient
import com.hebigat.radio.data.remote.MediaServerRepositoryImpl
import com.hebigat.radio.data.remote.OpenSubsonicClient
import com.hebigat.radio.data.subwave.SubwaveRepositoryImpl
import com.hebigat.radio.domain.player.PlaybackController
import com.hebigat.radio.domain.playlist.PlaylistSyncManager
import com.hebigat.radio.domain.repository.LocalLibraryRepository
import com.hebigat.radio.domain.repository.MediaServerRepository
import com.hebigat.radio.domain.repository.SubwaveRepository
import com.hebigat.radio.domain.repository.UserPreferencesRepository
import com.hebigat.radio.nativeaudio.BitPerfectAudioRouter
import com.hebigat.radio.service.Media3PlaybackController
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import java.io.File

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: HebigatDatabase by lazy {
        HebigatDatabase.build(appContext)
    }

    private val localAudioScanner: LocalAudioScanner by lazy {
        LocalAudioScanner(appContext)
    }

    val localLibraryRepository: LocalLibraryRepository by lazy {
        LocalLibraryRepositoryImpl(
            trackDao = database.trackDao(),
            scanner = localAudioScanner
        )
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepositoryImpl(appContext)
    }

    val httpClient: HttpClient by lazy {
        HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        isLenient = true
                        explicitNulls = false
                    }
                )
            }
        }
    }

    val subwaveRepository: SubwaveRepository by lazy {
        SubwaveRepositoryImpl(httpClient)
    }

    private val openSubsonicClient: OpenSubsonicClient by lazy {
        OpenSubsonicClient(httpClient)
    }

    private val jellyfinClient: JellyfinClient by lazy {
        JellyfinClient(httpClient)
    }

    val smartTrackCacheManager: SmartTrackCacheManager by lazy {
        SmartTrackCacheManager(
            cacheRootDir = File(appContext.cacheDir, "track_cache"),
            httpClient = httpClient,
            onTrackCached = { trackId, cachedPath ->
                database.trackDao().updateCachedFilePath(trackId, cachedPath)
            }
        )
    }

    val mediaServerRepository: MediaServerRepository by lazy {
        MediaServerRepositoryImpl(
            mediaServerDao = database.mediaServerDao(),
            trackDao = database.trackDao(),
            openSubsonicClient = openSubsonicClient,
            jellyfinClient = jellyfinClient,
            cacheManager = smartTrackCacheManager
        )
    }

    val bitPerfectAudioRouter: BitPerfectAudioRouter by lazy {
        BitPerfectAudioRouter(appContext)
    }

    val playlistSyncManager: PlaylistSyncManager by lazy {
        FlavorPlaylistSyncManager(appContext)
    }

    val playbackController: PlaybackController by lazy {
        Media3PlaybackController(
            context = appContext,
            trackCacheResolver = smartTrackCacheManager,
            bitPerfectAudioRouter = bitPerfectAudioRouter,
            userPreferencesRepository = userPreferencesRepository
        )
    }
}
