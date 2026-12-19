package com.mb.music.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mb.music.app.audio.EqualizerManager

private fun hzLabel(hz: Int): String =
    if (hz >= 1000) {
        val k = hz / 1000f
        (if (k % 1f == 0f) k.toInt().toString() else String.format(java.util.Locale.US, "%.1f", k)) + "k"
    } else hz.toString()

/** Dikey kaydırıcı: yatay Slider'ı 270° döndürüp ölçüleri değiştirir. */
@Composable
private fun VerticalSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = range,
        enabled = enabled,
        modifier = modifier
            .layout { measurable, constraints ->
                val p = measurable.measure(
                    Constraints(
                        minWidth = constraints.minHeight,
                        maxWidth = constraints.maxHeight,
                        minHeight = constraints.minWidth,
                        maxHeight = constraints.maxWidth
                    )
                )
                layout(p.height, p.width) {
                    p.place(-(p.width - p.height) / 2, (p.width - p.height) / 2)
                }
            }
            .rotate(-90f)
    )
}

@Composable
fun EqScreen(vm: AppViewModel, onClose: () -> Unit) {
    val s by vm.eq.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onClose)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Geri")
                }
                Text("Ekolayzır", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Switch(checked = s.enabled, onCheckedChange = { vm.eq.setEnabled(it) })
                Spacer(Modifier.width(16.dp))
            }

            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                // Ses ve Denge: ekolayzır anahtarından bağımsız, her zaman etkin
                Text("Ses ve Denge", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Knob(
                            value = s.balance,
                            range = -1f..1f,
                            label = String.format(java.util.Locale("tr", "TR"), "%.2f", s.balance),
                            description = "Denge",
                            onChange = { vm.eq.setBalance(it) },
                            bipolar = true
                        )
                        Text("L   Denge   R", style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { vm.eq.setBalance(0f) }, enabled = s.balance != 0f) { Text("Ortala") }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val percent = kotlin.math.round(s.volume * 100f).toInt()
                        Knob(
                            value = s.volume,
                            range = 0f..1f,
                            label = "%$percent",
                            description = "Ses",
                            onChange = { vm.eq.setVolume(it) }
                        )
                        Text("Ses", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (s.freqsHz.isEmpty()) {
                    Text(
                        "Ekolayzır, bir şarkı çalmaya başladığında hazır olur.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }

                Text("Profil", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    items(EqualizerManager.PRESETS) { name ->
                        FilterChip(
                            selected = s.preset == name,
                            onClick = { vm.eq.setPreset(name) },
                            label = { Text(name) },
                            enabled = s.freqsHz.isNotEmpty()
                        )
                    }
                }

                if (s.freqsHz.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().height(240.dp).padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        s.freqsHz.forEachIndexed { i, hz ->
                            val level = s.levels.getOrElse(i) { 0 }
                            Column(
                                Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    String.format(java.util.Locale.US, "%+.0f", level / 100f),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    VerticalSlider(
                                        value = level.toFloat(),
                                        onValueChange = { vm.eq.setBand(i, it.toInt()) },
                                        range = s.minLevel.toFloat()..s.maxLevel.toFloat(),
                                        enabled = s.enabled,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Text(hzLabel(hz), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Text(
                        "dB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Spacer(Modifier.height(16.dp))
                Text("Bas güçlendirme", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(
                    value = s.bass.toFloat(),
                    onValueChange = { vm.eq.setBass(it.toInt()) },
                    valueRange = 0f..1000f,
                    enabled = s.enabled && s.bassSupported
                )
                if (s.freqsHz.isNotEmpty() && !s.bassSupported) {
                    Text("Bu cihaz bas güçlendirmeyi desteklemiyor.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Spacer(Modifier.height(8.dp))
                Text("Sanallaştırıcı", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(
                    value = s.virt.toFloat(),
                    onValueChange = { vm.eq.setVirtualizer(it.toInt()) },
                    valueRange = 0f..1000f,
                    enabled = s.enabled && s.virtSupported
                )
                if (s.freqsHz.isNotEmpty() && !s.virtSupported) {
                    Text("Bu cihaz sanallaştırıcıyı desteklemiyor.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
