package com.hebigat.radio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hebigat.radio.ui.dsp.DspViewModel
import com.hebigat.radio.ui.library.LibraryViewModel
import com.hebigat.radio.ui.navigation.HebigatNavHost
import com.hebigat.radio.ui.player.PlaybackViewModel
import com.hebigat.radio.ui.radio.RadioViewModel
import com.hebigat.radio.ui.servers.ServersViewModel
import com.hebigat.radio.ui.theme.HebigatTheme

class MainActivity : ComponentActivity() {

    private val appContainer
        get() = (application as HebigatApplication).container

    override fun onStart() {
        super.onStart()
        appContainer.playbackController.connect()
    }

    override fun onStop() {
        appContainer.playbackController.release()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            HebigatTheme {
                val libraryViewModel: LibraryViewModel = viewModel(
                    factory = LibraryViewModel.factory(appContainer.localLibraryRepository)
                )
                val radioViewModel: RadioViewModel = viewModel(
                    factory = RadioViewModel.factory(
                        subwaveRepository = appContainer.subwaveRepository,
                        userPreferencesRepository = appContainer.userPreferencesRepository,
                        playbackController = appContainer.playbackController
                    )
                )
                val serversViewModel: ServersViewModel = viewModel(
                    factory = ServersViewModel.factory(appContainer.mediaServerRepository)
                )
                val dspViewModel: DspViewModel = viewModel(
                    factory = DspViewModel.factory(
                        userPreferencesRepository = appContainer.userPreferencesRepository,
                        playlistSyncManager = appContainer.playlistSyncManager
                    )
                )
                val playbackViewModel: PlaybackViewModel = viewModel(
                    factory = PlaybackViewModel.factory(
                        controller = appContainer.playbackController,
                        userPreferencesRepository = appContainer.userPreferencesRepository,
                        bitPerfectAudioRouter = appContainer.bitPerfectAudioRouter
                    )
                )
                HebigatNavHost(
                    libraryViewModel = libraryViewModel,
                    radioViewModel = radioViewModel,
                    serversViewModel = serversViewModel,
                    dspViewModel = dspViewModel,
                    playbackViewModel = playbackViewModel
                )
            }
        }
    }
}
