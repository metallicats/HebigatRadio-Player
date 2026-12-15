package com.music.bitchord.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.music.bitchord.data.dlna.DlnaCastController
import com.music.bitchord.data.dlna.DlnaUiState
import com.music.bitchord.data.dlna.UpnpDevice
import com.music.bitchord.data.subwave.DjTranscriptEntry
import com.music.bitchord.data.subwave.RadioConnectionState
import com.music.bitchord.data.subwave.StreamQualityPreference
import com.music.bitchord.data.subwave.SubwaveRadioController
import com.music.bitchord.data.subwave.SubwaveUiState

@Composable
fun SubwaveRadioScreen(
    controller: MediaController?,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(context) {
        SubwaveRadioController.init(context)
    }
    LaunchedEffect(controller) {
        SubwaveRadioController.attachController(controller)
    }

    val uiState by SubwaveRadioController.state.collectAsStateWithLifecycle()
    val dlnaState by DlnaCastController.state.collectAsStateWithLifecycle()
    var showServerDialog by remember { mutableStateOf(false) }
    var showCastDialog by remember { mutableStateOf(false) }

    if (showServerDialog) {
        SubwaveServerDialog(
            initialUrl = uiState.serverUrl,
            onDismiss = { showServerDialog = false },
            onSave = { url ->
                SubwaveRadioController.saveServerUrl(url)
                showServerDialog = false
            }
        )
    }

    if (showCastDialog) {
        DlnaDevicePickerDialog(
            dlnaState = dlnaState,
            onRescan = { DlnaCastController.startScan(context) },
            onSelectDevice = { device ->
                DlnaCastController.castRadioToDevice(
                    context = context,
                    device = device,
                    radioBaseUrl = uiState.serverUrl,
                    nowPlaying = uiState.nowPlaying,
                    localController = controller
                )
                showCastDialog = false
            },
            onStopCasting = {
                DlnaCastController.stopCasting(context)
                showCastDialog = false
            },
            onDismiss = {
                DlnaCastController.stopScan()
                showCastDialog = false
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Hebigat Radio",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = uiState.serverUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        showCastDialog = true
                        DlnaCastController.startScan(context)
                    }
                ) {
                    val isCasting = dlnaState.activeDevice != null
                    Icon(
                        imageVector = if (isCasting) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                        contentDescription = if (isCasting) "Casting to AVR" else "Cast Lossless FLAC to AVR",
                        tint = if (isCasting) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
                if (uiState.isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    IconButton(onClick = SubwaveRadioController::refreshNow) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Radio")
                    }
                }
                IconButton(onClick = { showServerDialog = true }) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Configure SUB/WAVE URL")
                }
            }
        }

        SubwaveHeroCard(
            uiState = uiState,
            onTogglePlay = {
                if (dlnaState.activeDevice != null) {
                    DlnaCastController.stopCasting(context)
                }
                SubwaveRadioController.toggleLivePlayback(controller)
            }
        )

        if (dlnaState.activeDevice != null || dlnaState.isConnecting) {
            DlnaCastingControlCard(
                dlnaState = dlnaState,
                onVolumeChange = DlnaCastController::setVolume,
                onStopCasting = { DlnaCastController.stopCasting(context) }
            )
        }

        dlnaState.errorMessage?.let { castError ->
            Text(
                text = castError,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StreamQualityPreference.entries.forEach { pref ->
                FilterChip(
                    selected = uiState.qualityPreference == pref,
                    onClick = { SubwaveRadioController.setQualityPreference(pref) },
                    label = { Text(pref.label) }
                )
            }
        }

        uiState.errorMessage?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        SubwaveAiDjBoothCard(
            djName = uiState.session.djName,
            entries = uiState.session.entries
        )

        SubwaveDjRequestBar(
            input = uiState.requestInput,
            isSubmitting = uiState.isSubmittingRequest,
            statusMessage = uiState.requestStatusMessage,
            onInputChange = SubwaveRadioController::onRequestInputChanged,
            onSubmit = SubwaveRadioController::submitDjRequest
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SubwaveHeroCard(
    uiState: SubwaveUiState,
    onTogglePlay: () -> Unit
) {
    val np = uiState.nowPlaying
    val stationBadge = np?.stationBadge ?: uiState.session.stationBadge
    val connectionLabel = when (val conn = uiState.connectionState) {
        RadioConnectionState.Idle -> "STANDBY"
        RadioConnectionState.Connecting -> "CONNECTING..."
        RadioConnectionState.Connected -> "ON AIR"
        is RadioConnectionState.Reconnecting -> "RECONNECTING (#${conn.attempt} in ${conn.nextRetryMs / 1000}s)"
        is RadioConnectionState.Error -> "ERROR: ${conn.message}"
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (np?.artworkUrl != null) {
                AsyncImage(
                    model = np.artworkUrl,
                    contentDescription = np.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(MaterialTheme.shapes.medium)
                )
            } else {
                Surface(
                    modifier = Modifier.size(72.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radio,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "$stationBadge • $connectionLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = np?.title ?: "Hebigat Radio Live",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = np?.artist ?: "SUB/WAVE Lossless Stream",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                uiState.activeStreamFormat?.let { fmt ->
                    Text(
                        text = "$fmt • Bit-Perfect DAC Ready",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            Button(onClick = onTogglePlay) {
                Icon(
                    imageVector = if (uiState.isLivePlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = if (uiState.isLivePlaying) "Stop" else "Tune In"
                )
            }
        }
    }
}

@Composable
fun SubwaveAiDjBoothCard(
    djName: String,
    entries: List<DjTranscriptEntry>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "AI DJ Booth",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "AI DJ BOOTH • ${djName.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            if (entries.isEmpty()) {
                Text(
                    text = "Waiting for live commentary from /session...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 80.dp, max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(entries, key = { it.id }) { entry ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = entry.speaker,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (entry.timestamp.isNotBlank()) {
                                        Text(
                                            text = entry.timestamp,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = entry.message,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubwaveDjRequestBar(
    input: String,
    isSubmitting: Boolean,
    statusMessage: String?,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "SEND REQUEST TO BOOTH",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    placeholder = { Text("Play something upbeat from the 90s...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    enabled = !isSubmitting
                )
                IconButton(
                    onClick = onSubmit,
                    enabled = input.isNotBlank() && !isSubmitting
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send DJ Request"
                        )
                    }
                }
            }
            statusMessage?.let { status ->
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }
}

@Composable
private fun SubwaveServerDialog(
    initialUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var draft by remember(initialUrl) { mutableStateOf(initialUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("SUB/WAVE Instance URL") },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text("Base URL") },
                placeholder = { Text("https://radio.hebigat.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun DlnaCastingControlCard(
    dlnaState: DlnaUiState,
    onVolumeChange: (Float) -> Unit,
    onStopCasting: () -> Unit
) {
    val device = dlnaState.activeDevice
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (dlnaState.isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CastConnected,
                            contentDescription = "Casting",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = if (dlnaState.isConnecting) {
                                "CONNECTING TO AVR..."
                            } else {
                                "CASTING LOSSLESS FLAC • ${device?.friendlyName ?: "AVR"}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "DLNA/UPnP native FLAC relay active",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedButton(onClick = onStopCasting) {
                    Text("Stop")
                }
            }

            if (device != null && dlnaState.hasVolumeControl) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VolumeUp,
                        contentDescription = "AVR Volume",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = dlnaState.volume,
                        onValueChange = onVolumeChange,
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${(dlnaState.volume * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun DlnaDevicePickerDialog(
    dlnaState: DlnaUiState,
    onRescan: () -> Unit,
    onSelectDevice: (UpnpDevice) -> Unit,
    onStopCasting: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cast Lossless FLAC (DLNA)")
                if (dlnaState.isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (dlnaState.devices.isEmpty()) {
                    Text(
                        text = if (dlnaState.isScanning) {
                            "Searching Wi-Fi for DLNA/UPnP AVRs (Denon, Marantz, Yamaha, HEOS)..."
                        } else {
                            "No DLNA/UPnP receivers found on this Wi-Fi network. Make sure your AVR is powered on and on the same subnet."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    dlnaState.devices.forEach { device ->
                        val isActive = dlnaState.activeDevice?.id == device.id
                        Surface(
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectDevice(device) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speaker,
                                    contentDescription = null,
                                    tint = if (isActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = device.friendlyName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    device.modelName?.let { model ->
                                        Text(
                                            text = if (isActive) "$model • Casting FLAC" else model,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (dlnaState.activeDevice != null) {
                    TextButton(onClick = onStopCasting) { Text("Disconnect") }
                }
                TextButton(onClick = onRescan) { Text("Rescan") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
