package com.hebigat.radio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hebigat.radio.domain.model.AudioPipelineState
import com.hebigat.radio.nativeaudio.NativeAudioEngineBridge
import com.hebigat.radio.nativeaudio.UsbDacState

@Composable
fun AudioEngineDialog(
    pipelineState: AudioPipelineState,
    dacState: UsbDacState,
    exclusiveBitPerfectEnabled: Boolean,
    allowEqInBitPerfectMode: Boolean,
    onToggleExclusiveBitPerfect: (Boolean) -> Unit,
    onToggleAllowEqOverride: (Boolean) -> Unit,
    onRefreshDac: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Audio Engine & USB DAC") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SignalPathBadge(pipelineState = pipelineState)

                Text(
                    text = "Engine: ${NativeAudioEngineBridge.engineVersion()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (dacState.isConnected) {
                        "USB DAC: ${dacState.deviceName} (${dacState.routingMode.name})"
                    } else {
                        "USB DAC: Not detected"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (dacState.isConnected) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Exclusive Bit-Perfect Mode",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Bypass Android mixer & match USB DAC sample rate (44.1-384 kHz)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = exclusiveBitPerfectEnabled,
                        onCheckedChange = onToggleExclusiveBitPerfect
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Override EQ Bypass",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Allow software DSP/PEQ even when Bit-Perfect is active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = allowEqInBitPerfectMode,
                        onCheckedChange = onToggleAllowEqOverride,
                        enabled = exclusiveBitPerfectEnabled
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
        dismissButton = {
            TextButton(onClick = onRefreshDac) {
                Text("Scan USB DAC")
            }
        }
    )
}
