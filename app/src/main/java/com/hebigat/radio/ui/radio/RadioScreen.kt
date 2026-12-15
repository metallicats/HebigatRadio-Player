package com.hebigat.radio.ui.radio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.hebigat.radio.domain.model.RadioConnectionState
import com.hebigat.radio.domain.model.StreamQualityPreference
import com.hebigat.radio.ui.components.AiDjBoothCard
import com.hebigat.radio.ui.components.SignalPathBadge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioScreen(
    uiState: RadioUiState,
    onSaveServerUrl: (String) -> Unit,
    onQualitySelected: (StreamQualityPreference) -> Unit,
    onToggleLivePlayback: () -> Unit,
    onRefresh: () -> Unit,
    onRequestInputChange: (String) -> Unit,
    onSubmitRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showServerDialog by remember { mutableStateOf(false) }

    if (showServerDialog) {
        ServerConfigDialog(
            initialUrl = uiState.serverUrl,
            onDismiss = { showServerDialog = false },
            onSave = { url ->
                onSaveServerUrl(url)
                showServerDialog = false
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("SUB/WAVE Radio") },
            actions = {
                if (uiState.isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else if (uiState.isConfigured) {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Radio Metadata"
                        )
                    }
                }
                IconButton(onClick = { showServerDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Configure SUB/WAVE URL"
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!uiState.isConfigured) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Connect to Hebigat Radio / SUB/WAVE",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Enter your SUB/WAVE instance URL to stream live Icecast audio, follow the AI DJ Booth feed, and submit song requests.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { showServerDialog = true }) {
                            Text("Configure Server URL")
                        }
                    }
                }
            } else {
                LiveHeroCard(
                    uiState = uiState,
                    onToggleLivePlayback = onToggleLivePlayback
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = uiState.qualityPreference == StreamQualityPreference.AUTO_FLAC_FALLBACK,
                        onClick = { onQualitySelected(StreamQualityPreference.AUTO_FLAC_FALLBACK) },
                        label = { Text("Auto (FLAC/MP3)") }
                    )
                    FilterChip(
                        selected = uiState.qualityPreference == StreamQualityPreference.FLAC_ONLY,
                        onClick = { onQualitySelected(StreamQualityPreference.FLAC_ONLY) },
                        label = { Text("FLAC") }
                    )
                    FilterChip(
                        selected = uiState.qualityPreference == StreamQualityPreference.MP3_ONLY,
                        onClick = { onQualitySelected(StreamQualityPreference.MP3_ONLY) },
                        label = { Text("MP3") }
                    )
                }

                if (uiState.playbackState.isLive) {
                    SignalPathBadge(pipelineState = uiState.playbackState.pipelineState)
                }

                uiState.errorMessage?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                AiDjBoothCard(
                    djName = uiState.session.djName,
                    entries = uiState.session.entries
                )

                DjRequestBar(
                    input = uiState.requestInput,
                    isSubmitting = uiState.isSubmittingRequest,
                    statusMessage = uiState.requestStatusMessage,
                    onInputChange = onRequestInputChange,
                    onSubmit = onSubmitRequest
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LiveHeroCard(
    uiState: RadioUiState,
    onToggleLivePlayback: () -> Unit
) {
    val nowPlaying = uiState.nowPlaying
    val stationBadge = nowPlaying?.stationBadge ?: uiState.session.stationBadge
    val connectionLabel = when (val conn = uiState.connectionState) {
        RadioConnectionState.Idle -> "STANDBY"
        RadioConnectionState.Connecting -> "CONNECTING..."
        RadioConnectionState.Connected -> "ON AIR"
        is RadioConnectionState.Reconnecting -> "RECONNECTING (#${conn.attempt} in ${conn.nextRetryMs / 1000}s)"
        is RadioConnectionState.Error -> "ERROR: ${conn.message}"
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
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
            if (nowPlaying?.artworkUrl != null) {
                AsyncImage(
                    model = nowPlaying.artworkUrl,
                    contentDescription = nowPlaying.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(MaterialTheme.shapes.medium)
                )
            } else {
                Surface(
                    modifier = Modifier.size(72.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Icon(
                        imageVector = Icons.Default.Radio,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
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
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = nowPlaying?.title ?: "Hebigat Radio Live",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = nowPlaying?.artist ?: uiState.serverUrl,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                uiState.activeStreamFormat?.let { fmt ->
                    Text(
                        text = fmt,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Button(onClick = onToggleLivePlayback) {
                Icon(
                    imageVector = if (uiState.isLivePlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = if (uiState.isLivePlaying) "Stop" else "Tune In"
                )
            }
        }
    }
}

@Composable
private fun DjRequestBar(
    input: String,
    isSubmitting: Boolean,
    statusMessage: String?,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "ASK THE AI DJ",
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
                            imageVector = Icons.AutoMirrored.Filled.Send,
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
private fun ServerConfigDialog(
    initialUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var draftUrl by remember(initialUrl) { mutableStateOf(initialUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("SUB/WAVE Instance URL") },
        text = {
            OutlinedTextField(
                value = draftUrl,
                onValueChange = { draftUrl = it },
                label = { Text("Base URL") },
                placeholder = { Text("https://radio.example.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(draftUrl) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
