package com.music.bitchord.data.dlna

import android.content.Context
import androidx.media3.session.MediaController
import com.music.bitchord.data.subwave.SubwaveNowPlaying
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI

data class DlnaUiState(
    val isScanning: Boolean = false,
    val devices: List<UpnpDevice> = emptyList(),
    val activeDevice: UpnpDevice? = null,
    val isConnecting: Boolean = false,
    val relayUrl: String? = null,
    val volume: Float = 0.5f,
    val hasVolumeControl: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Singleton controller managing DLNA/UPnP AVR discovery, on-phone lossless FLAC
 * remuxing relay ([RelayServer] + [RelayForegroundService]), and AVR playback/volume control.
 */
object DlnaCastController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val upnpClient = UpnpClient()

    private val _state = MutableStateFlow(DlnaUiState())
    val state: StateFlow<DlnaUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var volumeJob: Job? = null

    fun startScan(context: Context) {
        scanJob?.cancel()
        val appContext = context.applicationContext
        _state.update { it.copy(isScanning = true, errorMessage = null) }

        scanJob = scope.launch {
            val seenLocations = mutableSetOf<String>()
            try {
                SsdpDiscovery.discover(appContext) { location, _ ->
                    if (seenLocations.add(location)) {
                        launch(Dispatchers.IO) {
                            val device = upnpClient.fetchDeviceDescription(location)
                            if (device != null) {
                                _state.update { current ->
                                    if (current.devices.any { it.id == device.id }) {
                                        current
                                    } else {
                                        current.copy(devices = current.devices + device)
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                _state.update { it.copy(isScanning = false) }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _state.update { it.copy(isScanning = false) }
    }

    fun castRadioToDevice(
        context: Context,
        device: UpnpDevice,
        radioBaseUrl: String,
        nowPlaying: SubwaveNowPlaying?,
        localController: MediaController?
    ) {
        val appContext = context.applicationContext
        stopScan()
        _state.update { it.copy(isConnecting = true, errorMessage = null) }

        scope.launch {
            try {
                // Pause local phone playback so audio routes exclusively to the AVR.
                if (localController?.isPlaying == true) {
                    localController.pause()
                }

                val rendererHost = URI(device.location).host
                    ?: throw IllegalStateException("Could not determine AVR host address")
                val phoneIp = SsdpDiscovery.localIpv4Toward(rendererHost)
                    ?: throw IllegalStateException("Could not find phone Wi-Fi IP toward $rendererHost")

                val upstreamFlacUrl = "${radioBaseUrl.trimEnd('/')}/stream.flac"
                val port = RelayServer.start(appContext, upstreamFlacUrl)
                runCatching { RelayForegroundService.start(appContext, device.friendlyName) }
                val relayUrl = "http://$phoneIp:$port/hebigat-live.flac"

                val meta = DlnaMeta(
                    title = nowPlaying?.title?.ifBlank { "Hebigat Radio" } ?: "Hebigat Radio",
                    artist = nowPlaying?.artist?.ifBlank { "Live Broadcast" } ?: "Live Broadcast",
                    album = nowPlaying?.stationBadge?.ifBlank { "Hebigat Radio" } ?: "Hebigat Radio"
                )

                upnpClient.setTransportUri(
                    device = device,
                    streamUrl = relayUrl,
                    meta = meta,
                    mimeType = "audio/flac"
                )
                upnpClient.play(device)

                val initialVolume = upnpClient.getVolume(device)
                _state.update {
                    it.copy(
                        activeDevice = device,
                        isConnecting = false,
                        relayUrl = relayUrl,
                        volume = initialVolume ?: it.volume,
                        hasVolumeControl = device.renderingControlUrl.isNotBlank(),
                        errorMessage = null
                    )
                }
            } catch (e: Exception) {
                RelayServer.stop()
                runCatching { RelayForegroundService.stop(appContext) }
                _state.update {
                    it.copy(
                        activeDevice = null,
                        isConnecting = false,
                        relayUrl = null,
                        errorMessage = "Cast failed: ${e.message ?: "Could not reach ${device.friendlyName}"}"
                    )
                }
            }
        }
    }

    fun setVolume(volume0to1: Float) {
        val device = _state.value.activeDevice ?: return
        val clamped = volume0to1.coerceIn(0f, 1f)
        _state.update { it.copy(volume = clamped) }
        volumeJob?.cancel()
        volumeJob = scope.launch {
            runCatching { upnpClient.setVolume(device, clamped) }
        }
    }

    fun stopCasting(context: Context) {
        val appContext = context.applicationContext
        val device = _state.value.activeDevice
        _state.update {
            it.copy(
                activeDevice = null,
                isConnecting = false,
                relayUrl = null,
                errorMessage = null
            )
        }
        scope.launch {
            if (device != null) {
                runCatching { upnpClient.stop(device) }
            }
            RelayServer.stop()
            runCatching { RelayForegroundService.stop(appContext) }
        }
    }
}
