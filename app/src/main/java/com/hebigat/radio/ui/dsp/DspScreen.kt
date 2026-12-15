package com.hebigat.radio.ui.dsp

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hebigat.radio.domain.model.PeqBand
import com.hebigat.radio.domain.playlist.PlaylistSyncState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DspScreen(
    uiState: DspUiState,
    onTogglePeq: (Boolean) -> Unit,
    onPreampChange: (Double) -> Unit,
    onReplayGainChange: (Double) -> Unit,
    onBandGainChange: (Int, Double) -> Unit,
    onBandEnabledChange: (Int, Boolean) -> Unit,
    onApplyFlat: () -> Unit,
    onApplyHarman: () -> Unit,
    onImportAutoEq: (String, String) -> Unit,
    onStartPlaylistSync: (String, String) -> Unit,
    onCancelPlaylistSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showPasteDialog by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val fileName = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }?.substringBeforeLast('.') ?: "AutoEQ Profile"

            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                it.readText()
            }.orEmpty()
            onImportAutoEq(fileName, text)
        }
    }

    if (showPasteDialog) {
        PasteAutoEqDialog(
            onDismiss = { showPasteDialog = false },
            onImport = { name, text ->
                onImportAutoEq(name, text)
                showPasteDialog = false
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(if (uiState.isPlaylistSyncSupported) "Parametric EQ & Sync" else "Parametric EQ")
            },
            actions = {
                IconButton(onClick = { showPasteDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.ContentPaste,
                        contentDescription = "Paste AutoEQ .txt"
                    )
                }
                IconButton(onClick = { filePickerLauncher.launch(arrayOf("text/plain", "*/*")) }) {
                    Icon(
                        imageVector = Icons.Default.FileOpen,
                        contentDescription = "Import AutoEQ .txt File"
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            uiState.statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            uiState.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (uiState.isBitPerfectBypassNoticeVisible) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Exclusive Bit-Perfect Mode is ON: PEQ automatically bypasses when a USB DAC is active unless 'Override EQ Bypass' is enabled.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Master PEQ & Gain Controls Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "64-Bit Biquad PEQ • ${uiState.peqProfile.name}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${uiState.peqProfile.bands.size} bands configured",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Switch(
                            checked = uiState.peqProfile.enabled,
                            onCheckedChange = onTogglePeq
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = uiState.peqProfile.name == "Flat",
                            onClick = onApplyFlat,
                            label = { Text("Flat") }
                        )
                        FilterChip(
                            selected = uiState.peqProfile.name == "Harman Target",
                            onClick = onApplyHarman,
                            label = { Text("Harman Target") }
                        )
                        FilterChip(
                            selected = false,
                            onClick = { showPasteDialog = true },
                            label = { Text("Import AutoEQ") }
                        )
                    }

                    GainSliderRow(
                        label = "Preamp",
                        valueDb = uiState.peqProfile.preampDb,
                        range = -15f..15f,
                        onValueChange = onPreampChange
                    )

                    GainSliderRow(
                        label = "ReplayGain Trim",
                        valueDb = uiState.peqProfile.replayGainDb,
                        range = -12f..12f,
                        onValueChange = onReplayGainChange
                    )
                }
            }

            // Individual Biquad Filter Bands
            uiState.peqProfile.bands.forEach { band ->
                BiquadBandCard(
                    band = band,
                    peqEnabled = uiState.peqProfile.enabled,
                    onGainChange = { onBandGainChange(band.id, it) },
                    onEnabledChange = { onBandEnabledChange(band.id, it) }
                )
            }

            // Strictly flavor-gated: ONLY rendered in `full` sideload builds (never in `playStore`)
            if (uiState.isPlaylistSyncSupported) {
                ExternalPlaylistSyncCard(
                    initialExtractorUrl = uiState.extractorEndpointUrl,
                    syncState = uiState.playlistSyncState,
                    onStartSync = onStartPlaylistSync,
                    onCancelSync = onCancelPlaylistSync
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GainSliderRow(
    label: String,
    valueDb: Double,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Double) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall)
            Text(
                text = "%+.1f dB".format(valueDb),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = valueDb.toFloat().coerceIn(range.start, range.endInclusive),
            onValueChange = { onValueChange(it.toDouble()) },
            valueRange = range
        )
    }
}

@Composable
private fun BiquadBandCard(
    band: PeqBand,
    peqEnabled: Boolean,
    onGainChange: (Double) -> Unit,
    onEnabledChange: (Boolean) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Filter ${band.id} • ${band.type.shortLabel} • ${band.frequencyHz.toInt()} Hz • Q ${"%.2f".format(band.q)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (band.enabled && peqEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "%+.1f dB".format(band.gainDb),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Switch(
                        checked = band.enabled,
                        onCheckedChange = onEnabledChange
                    )
                }
            }
            Slider(
                value = band.gainDb.toFloat().coerceIn(-15f, 15f),
                onValueChange = { onGainChange(it.toDouble()) },
                valueRange = -15f..15f,
                enabled = band.enabled
            )
        }
    }
}

@Composable
private fun ExternalPlaylistSyncCard(
    initialExtractorUrl: String,
    syncState: PlaylistSyncState,
    onStartSync: (String, String) -> Unit,
    onCancelSync: () -> Unit
) {
    var playlistUrl by remember { mutableStateOf("") }
    var extractorUrl by remember(initialExtractorUrl) { mutableStateOf(initialExtractorUrl) }
    val isRunning = syncState is PlaylistSyncState.Running

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "PLAYLIST EXTRACTION & SYNC (FULL BUILD)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            OutlinedTextField(
                value = playlistUrl,
                onValueChange = { playlistUrl = it },
                label = { Text("YouTube / Spotify / M3U Playlist URL") },
                placeholder = { Text("https://open.spotify.com/playlist/...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isRunning
            )
            OutlinedTextField(
                value = extractorUrl,
                onValueChange = { extractorUrl = it },
                label = { Text("Extractor Bridge URL (Optional for M3U/JSON)") },
                placeholder = { Text("https://extractor.example.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isRunning
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onStartSync(playlistUrl, extractorUrl) },
                    enabled = playlistUrl.isNotBlank() && !isRunning
                ) {
                    Text("Sync in Background")
                }
                if (isRunning) {
                    OutlinedButton(onClick = onCancelSync) {
                        Text("Cancel")
                    }
                }
            }

            when (syncState) {
                PlaylistSyncState.Idle -> Unit
                is PlaylistSyncState.Running -> Text(
                    text = syncState.progressMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                is PlaylistSyncState.Succeeded -> Text(
                    text = "Synced ${syncState.importedCount} tracks from '${syncState.playlistName}' into Library.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
                is PlaylistSyncState.Failed -> Text(
                    text = "Sync failed: ${syncState.errorMessage}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun PasteAutoEqDialog(
    onDismiss: () -> Unit,
    onImport: (String, String) -> Unit
) {
    var profileName by remember { mutableStateOf("Custom AutoEQ") }
    var content by remember {
        mutableStateOf(
            """
            Preamp: -6.2 dB
            Filter 1: ON LSC Fc 105 Hz Gain 6.5 dB Q 0.70
            Filter 2: ON PK Fc 1850 Hz Gain -3.4 dB Q 1.85
            Filter 3: ON HSC Fc 10000 Hz Gain 2.0 dB Q 0.71
            """.trimIndent()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import AutoEQ Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    label = { Text("Profile Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("AutoEQ .txt Content") },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onImport(profileName, content) },
                enabled = content.isNotBlank()
            ) {
                Text("Apply PEQ")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
