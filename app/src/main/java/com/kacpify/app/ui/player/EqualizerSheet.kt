package com.kacpify.app.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.data.local.EqPreset
import com.kacpify.app.data.local.KacpifySettings
import com.kacpify.app.data.local.SettingsStore
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.glass.LiquidGlassBottomSheet
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val EQ_BAND_LABELS = listOf("60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz")

@Composable
fun EqualizerBottomSheet(
    settings: KacpifySettings,
    settingsStore: SettingsStore,
    onDismiss: () -> Unit
) {
    val accent = LocalKacpifyAccent.current
    val scope = rememberCoroutineScope()

    LiquidGlassBottomSheet(onDismiss = onDismiss) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Audio & DSP Studio",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Black,
                            color = SpotifyTextPrimary
                        )
                        Text(
                            text = "5-Band Equalizer, Bass Boost, Spatializer, Crossfade & Pitch",
                            style = MaterialTheme.typography.bodySmall,
                            color = SpotifyTextSecondary
                        )
                    }
                    Switch(
                        checked = settings.eqEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch { settingsStore.update { it.copy(eqEnabled = enabled) } }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SpotifyPureBlack,
                            checkedTrackColor = accent
                        )
                    )
                }
            }

            // EQ Presets Row
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EqPreset.entries) { preset ->
                        val selected = settings.eqPreset == preset
                        Surface(
                            color = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, if (selected) accent else Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier.spotifyBounceClick(scaleDown = 0.93f) {
                                scope.launch {
                                    settingsStore.update {
                                        it.copy(
                                            eqEnabled = true,
                                            eqPreset = preset,
                                            eqBandLevelsMb = if (preset == EqPreset.CUSTOM) it.eqBandLevelsMb else preset.bandsMb
                                        )
                                    }
                                }
                            }
                        ) {
                            Text(
                                text = preset.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) accent else SpotifyTextPrimary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            // 5-Band EQ Sliders
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    EQ_BAND_LABELS.forEachIndexed { idx, freq ->
                        val levelMb = settings.eqBandLevelsMb.getOrElse(idx) { 0 }
                        val dbVal = levelMb / 100f
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = freq,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SpotifyTextSecondary,
                                modifier = Modifier.width(54.dp)
                            )
                            Slider(
                                value = levelMb.toFloat(),
                                onValueChange = { v ->
                                    val snapped = (v / 50f).roundToInt() * 50
                                    val nextBands = settings.eqBandLevelsMb.toMutableList().apply {
                                        while (size < 5) add(0)
                                        this[idx] = snapped.coerceIn(-1200, 1200)
                                    }
                                    scope.launch {
                                        settingsStore.update {
                                            it.copy(
                                                eqEnabled = true,
                                                eqPreset = EqPreset.CUSTOM,
                                                eqBandLevelsMb = nextBands
                                            )
                                        }
                                    }
                                },
                                valueRange = -1200f..1200f,
                                colors = SliderDefaults.colors(
                                    thumbColor = accent,
                                    activeTrackColor = accent,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "%+.1f".format(dbVal),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (settings.eqEnabled) accent else SpotifyTextSecondary,
                                modifier = Modifier.width(40.dp)
                            )
                        }
                    }
                }
            }

            // Bass Boost, Virtualizer, Loudness Enhancer
            item {
                DspSliderRow(
                    title = "Bass Boost",
                    valueLabel = "${settings.bassBoostStrength / 10}%",
                    value = settings.bassBoostStrength.toFloat(),
                    range = 0f..1000f,
                    accent = accent,
                    onChange = { v -> scope.launch { settingsStore.update { it.copy(bassBoostStrength = v.roundToInt()) } } }
                )
                DspSliderRow(
                    title = "3D Virtualizer",
                    valueLabel = "${settings.virtualizerStrength / 10}%",
                    value = settings.virtualizerStrength.toFloat(),
                    range = 0f..1000f,
                    accent = accent,
                    onChange = { v -> scope.launch { settingsStore.update { it.copy(virtualizerStrength = v.roundToInt()) } } }
                )
                DspSliderRow(
                    title = "Volume Boost (Loudness Enhancer)",
                    valueLabel = "+%.1f dB".format(settings.loudnessEnhancerMb / 100f),
                    value = settings.loudnessEnhancerMb.toFloat(),
                    range = 0f..1000f,
                    accent = accent,
                    onChange = { v -> scope.launch { settingsStore.update { it.copy(loudnessEnhancerMb = v.roundToInt()) } } }
                )
            }

            item { HorizontalDivider(color = Color.White.copy(alpha = 0.09f)) }

            // Crossfade, Speed & Pitch + Quick Nightcore/Slowed Presets
            item {
                DspSliderRow(
                    title = "Crossfade",
                    valueLabel = if (settings.crossfadeSeconds == 0) "Off" else "${settings.crossfadeSeconds}s",
                    value = settings.crossfadeSeconds.toFloat(),
                    range = 0f..12f,
                    accent = accent,
                    onChange = { v -> scope.launch { settingsStore.update { it.copy(crossfadeSeconds = v.roundToInt()) } } }
                )
                DspSliderRow(
                    title = "Playback Speed",
                    valueLabel = "%.2fx".format(settings.playbackSpeed),
                    value = settings.playbackSpeed,
                    range = 0.5f..2.0f,
                    accent = accent,
                    onChange = { v ->
                        val snapped = (v * 20f).roundToInt() / 20f
                        scope.launch { settingsStore.update { it.copy(playbackSpeed = snapped) } }
                    }
                )
                DspSliderRow(
                    title = "Playback Pitch",
                    valueLabel = "%.2fx".format(settings.playbackPitch),
                    value = settings.playbackPitch,
                    range = 0.5f..1.5f,
                    accent = accent,
                    onChange = { v ->
                        val snapped = (v * 20f).roundToInt() / 20f
                        scope.launch { settingsStore.update { it.copy(playbackPitch = snapped) } }
                    }
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple("Normal", 1.0f, 1.0f),
                        Triple("Slowed", 0.85f, 0.88f),
                        Triple("Nightcore", 1.25f, 1.22f)
                    ).forEach { (label, spd, ptc) ->
                        val active = settings.playbackSpeed == spd && settings.playbackPitch == ptc
                        Surface(
                            color = if (active) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (active) accent else Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .weight(1f)
                                .spotifyBounceClick(scaleDown = 0.94f) {
                                    scope.launch { settingsStore.update { it.copy(playbackSpeed = spd, playbackPitch = ptc) } }
                                }
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) accent else SpotifyTextPrimary
                                )
                            }
                        }
                    }
                }
            }

            item { HorizontalDivider(color = Color.White.copy(alpha = 0.09f)) }

            // DSP Switches
            item {
                DspToggleRow("Audio Normalization", "Consistent volume across quiet and loud tracks", settings.audioNormalization, accent) { v ->
                    scope.launch { settingsStore.update { it.copy(audioNormalization = v) } }
                }
                DspToggleRow("Mono Audio Downmix", "Combine left and right channels equally", settings.monoAudio, accent) { v ->
                    scope.launch { settingsStore.update { it.copy(monoAudio = v) } }
                }
                DspToggleRow("Skip Silence", "Automatically skip silent gaps inside tracks", settings.skipSilence, accent) { v ->
                    scope.launch { settingsStore.update { it.copy(skipSilence = v) } }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun DspSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = SpotifyTextPrimary)
            Text(valueLabel, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}

@Composable
private fun DspToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SpotifyTextPrimary)
            Text(subtitle, fontSize = 12.sp, color = SpotifyTextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SpotifyPureBlack,
                checkedTrackColor = accent
            )
        )
    }
}
