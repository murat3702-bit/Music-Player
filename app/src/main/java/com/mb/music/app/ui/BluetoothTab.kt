package com.mb.music.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mb.music.app.audio.BluetoothRouter

/** Yayınla penceresinin Bluetooth sekmesi. */
@Composable
fun BluetoothTab(
    s: BluetoothRouter.UiState,
    busy: Boolean,
    onPermission: () -> Unit,
    onAppSettings: () -> Unit,
    onBluetoothSettings: () -> Unit,
    onSelect: (BluetoothRouter.Device) -> Unit,
    onDefault: () -> Unit
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall

    if (!s.permitted) {
        Text("Eşleşmiş cihazları görmek için “Yakındaki cihazlar” izni gerekli.")
        Spacer(Modifier.height(8.dp))
        Button(onClick = onPermission, modifier = Modifier.fillMaxWidth()) { Text("İzin ver") }
        TextButton(onClick = onAppSettings) { Text("İzin penceresi açılmıyorsa: uygulama ayarları") }
        return
    }
    if (!s.enabled) {
        Text("Bluetooth kapalı")
        Spacer(Modifier.height(8.dp))
        Button(onClick = onBluetoothSettings, modifier = Modifier.fillMaxWidth()) { Text("Bluetooth ayarlarını aç") }
        return
    }

    s.message?.let {
        Text(it, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(8.dp))
        Button(onClick = onBluetoothSettings, modifier = Modifier.fillMaxWidth()) { Text("Bluetooth ayarlarını aç") }
    }

    if (s.devices.isEmpty()) {
        Text("Eşleşmiş Bluetooth ses cihazı yok", Modifier.padding(vertical = 8.dp))
    }

    s.devices.forEach { dev ->
        val selected = dev.address == s.selected
        val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = !busy) { onSelect(dev) }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(if (selected) Icons.Rounded.BluetoothAudio else Icons.Rounded.Bluetooth, null, tint = tint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(dev.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = tint)
                Text(
                    when {
                        selected -> "Seçili çıkış"
                        dev.ready -> "Bağlı"
                        dev.connected -> "Bağlı, etkin değil"
                        else -> "Bağlı değil"
                    },
                    style = small, color = muted
                )
            }
        }
    }

    if (s.selected != null) {
        TextButton(onClick = onDefault) { Text("Sistem varsayılanına dön") }
    }
}
