package com.musicbee.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.musicbee.mobile.data.model.EqualizerState
import com.musicbee.mobile.data.model.ReplayGainMode
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerScreen(
    eqState: EqualizerState,
    onBack: (() -> Unit)? = null,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onBandChanged: (Int, Float) -> Unit,
    onPreampChanged: (Float) -> Unit,
    onBassBoostChanged: (Float) -> Unit,
    onVirtualizerChanged: (Float) -> Unit,
    onReplayGainChanged: (ReplayGainMode) -> Unit,
    onGaplessChanged: (Boolean) -> Unit,
    onCrossfadeChanged: (Float) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("10-Band EQ & DSP") },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    Switch(
                        checked = eqState.enabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // Presets Row
            Text(
                text = "Presets (${eqState.presetName})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 8.dp)
            ) {
                items(EqualizerState.PRESETS.keys.toList()) { preset ->
                    FilterChip(
                        selected = eqState.presetName == preset,
                        onClick = { onSelectPreset(preset) },
                        label = { Text(preset) }
                    )
                }
            }

            // 10-Band Graphic Equalizer
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text(
                        text = "MusicBee 10-Band Parametric EQ (±12 dB)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    eqState.bandLevelsDb.forEachIndexed { idx, levelDb ->
                        val label = EqualizerState.BAND_LABELS.getOrElse(idx) { "" }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${label}Hz",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(42.dp)
                            )
                            Slider(
                                value = levelDb,
                                onValueChange = { onBandChanged(idx, it) },
                                valueRange = -12f..12f,
                                enabled = eqState.enabled,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = String.format(Locale.US, "%+.1f", levelDb),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(40.dp)
                            )
                        }
                    }
                }
            }

            // Preamp, Bass Boost, Virtualizer
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text("DSP Effects", style = MaterialTheme.typography.titleMedium)

                    DspSliderRow(
                        label = "Preamp",
                        valueText = String.format(Locale.US, "%+.1f dB", eqState.preampDb),
                        value = eqState.preampDb,
                        range = -6f..6f,
                        enabled = eqState.enabled,
                        onValueChange = onPreampChanged
                    )
                    DspSliderRow(
                        label = "Bass Boost",
                        valueText = "${(eqState.bassBoostStrength * 100).toInt()}%",
                        value = eqState.bassBoostStrength,
                        range = 0f..1f,
                        enabled = eqState.enabled,
                        onValueChange = onBassBoostChanged
                    )
                    DspSliderRow(
                        label = "Virtualizer / Stage",
                        valueText = "${(eqState.virtualizerStrength * 100).toInt()}%",
                        value = eqState.virtualizerStrength,
                        range = 0f..1f,
                        enabled = eqState.enabled,
                        onValueChange = onVirtualizerChanged
                    )
                }
            }

            // ReplayGain, Gapless, Crossfade
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text("Playback Engine & ReplayGain", style = MaterialTheme.typography.titleMedium)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReplayGainMode.entries.forEach { mode ->
                            FilterChip(
                                selected = eqState.replayGainMode == mode,
                                onClick = { onReplayGainChanged(mode) },
                                label = { Text("RG: ${mode.label}") }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Gapless Playback", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Seamless transitions for live albums & mixes",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = eqState.gaplessEnabled,
                            onCheckedChange = onGaplessChanged
                        )
                    }

                    DspSliderRow(
                        label = "Crossfade",
                        valueText = if (eqState.crossfadeSeconds < 0.5f) "Off" else "${eqState.crossfadeSeconds.toInt()}s",
                        value = eqState.crossfadeSeconds,
                        range = 0f..10f,
                        enabled = true,
                        onValueChange = onCrossfadeChanged
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DspSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled
        )
    }
}
