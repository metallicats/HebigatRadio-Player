package com.hebigat.radio.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hebigat.radio.ui.components.MiniPlayerBar
import com.hebigat.radio.ui.dsp.DspScreen
import com.hebigat.radio.ui.dsp.DspViewModel
import com.hebigat.radio.ui.library.LibraryScreen
import com.hebigat.radio.ui.library.LibraryViewModel
import com.hebigat.radio.ui.player.NowPlayingScreen
import com.hebigat.radio.ui.player.PlaybackViewModel
import com.hebigat.radio.ui.radio.RadioScreen
import com.hebigat.radio.ui.radio.RadioViewModel
import com.hebigat.radio.ui.servers.ServersScreen
import com.hebigat.radio.ui.servers.ServersViewModel

private enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    LIBRARY("library", "Library", Icons.Default.LibraryMusic),
    RADIO("radio", "Radio", Icons.Default.Radio),
    SERVERS("servers", "Servers", Icons.Default.CloudQueue),
    DSP("dsp", "EQ", Icons.Default.Equalizer)
}

private const val ROUTE_NOW_PLAYING = "now_playing"

@Composable
fun HebigatNavHost(
    libraryViewModel: LibraryViewModel,
    radioViewModel: RadioViewModel,
    serversViewModel: ServersViewModel,
    dspViewModel: DspViewModel,
    playbackViewModel: PlaybackViewModel
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val radioState by radioViewModel.uiState.collectAsStateWithLifecycle()
    val serversState by serversViewModel.uiState.collectAsStateWithLifecycle()
    val dspState by dspViewModel.uiState.collectAsStateWithLifecycle()
    val playbackState by playbackViewModel.uiState.collectAsStateWithLifecycle()
    val dacState by playbackViewModel.dacState.collectAsStateWithLifecycle()
    val userPrefs by playbackViewModel.preferences.collectAsStateWithLifecycle()

    val isNowPlaying = currentRoute == ROUTE_NOW_PLAYING

    Scaffold(
        bottomBar = {
            if (!isNowPlaying) {
                Column {
                    MiniPlayerBar(
                        playbackState = playbackState,
                        onTogglePlayPause = playbackViewModel::togglePlayPause,
                        onOpenNowPlaying = { navController.navigate(ROUTE_NOW_PLAYING) }
                    )
                    NavigationBar {
                        TopLevelDestination.entries.forEach { destination ->
                            NavigationBarItem(
                                selected = currentRoute == destination.route,
                                onClick = {
                                    navController.navigate(destination.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = destination.icon,
                                        contentDescription = destination.label
                                    )
                                },
                                label = { Text(destination.label) }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.LIBRARY.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(TopLevelDestination.LIBRARY.route) {
                LibraryScreen(
                    uiState = libraryState,
                    onScanClick = libraryViewModel::scanLibrary,
                    onFolderSelected = libraryViewModel::selectFolder,
                    onTrackClick = { tracks, index ->
                        playbackViewModel.playQueue(tracks, index)
                    }
                )
            }

            composable(TopLevelDestination.RADIO.route) {
                RadioScreen(
                    uiState = radioState,
                    onSaveServerUrl = radioViewModel::saveServerUrl,
                    onQualitySelected = radioViewModel::setQualityPreference,
                    onToggleLivePlayback = radioViewModel::toggleLivePlayback,
                    onRefresh = radioViewModel::refreshNow,
                    onRequestInputChange = radioViewModel::onRequestInputChanged,
                    onSubmitRequest = radioViewModel::submitDjRequest
                )
            }

            composable(TopLevelDestination.SERVERS.route) {
                ServersScreen(
                    uiState = serversState,
                    onAddServer = serversViewModel::addServer,
                    onSyncServer = serversViewModel::syncServer,
                    onDeleteServer = serversViewModel::deleteServer,
                    onClearCache = serversViewModel::clearCache,
                    onTrackClick = { tracks, index ->
                        playbackViewModel.playQueue(tracks, index)
                    }
                )
            }

            composable(TopLevelDestination.DSP.route) {
                DspScreen(
                    uiState = dspState,
                    onTogglePeq = dspViewModel::setPeqEnabled,
                    onPreampChange = dspViewModel::setPreampDb,
                    onReplayGainChange = dspViewModel::setReplayGainDb,
                    onBandGainChange = dspViewModel::setBandGain,
                    onBandEnabledChange = dspViewModel::setBandEnabled,
                    onApplyFlat = dspViewModel::applyFlatPreset,
                    onApplyHarman = dspViewModel::applyHarmanPreset,
                    onImportAutoEq = dspViewModel::importAutoEqProfile,
                    onStartPlaylistSync = dspViewModel::startPlaylistSync,
                    onCancelPlaylistSync = dspViewModel::cancelPlaylistSync
                )
            }

            composable(ROUTE_NOW_PLAYING) {
                NowPlayingScreen(
                    playbackState = playbackState,
                    liveSession = radioState.session,
                    dacState = dacState,
                    exclusiveBitPerfectEnabled = userPrefs.exclusiveBitPerfectEnabled,
                    allowEqInBitPerfectMode = userPrefs.allowEqInBitPerfectMode,
                    onToggleExclusiveBitPerfect = playbackViewModel::setExclusiveBitPerfect,
                    onToggleAllowEqOverride = playbackViewModel::setAllowEqInBitPerfect,
                    onRefreshDac = playbackViewModel::refreshUsbDac,
                    onBack = { navController.popBackStack() },
                    onTogglePlayPause = playbackViewModel::togglePlayPause,
                    onSeekTo = playbackViewModel::seekTo,
                    onSkipNext = playbackViewModel::skipNext,
                    onSkipPrevious = playbackViewModel::skipPrevious
                )
            }
        }
    }
}

@Composable
private fun MilestonePlaceholderScreen(
    title: String,
    subtitle: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = title, style = MaterialTheme.typography.headlineSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}
