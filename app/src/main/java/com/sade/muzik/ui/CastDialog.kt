package com.sade.muzik.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Uygulama içi yayın penceresi: aynı ağdaki DLNA/UPnP oynatıcıları listeler, yeniden tarar,
 * bulunamazsa IP adresiyle bağlanmayı sunar ve bağlantı durumunu açıkça gösterir.
 * Sistemin ses seviyesi / ayarlar ekranını hiçbir zaman açmaz.
 */
@Composable
fun CastDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val s by vm.cast.state.collectAsStateWithLifecycle()
    var showIp by remember { mutableStateOf(false) }
    var ip by remember { mutableStateOf("") }
    var sawScan by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        vm.cast.startScan()
        onDispose { vm.cast.stopScan() }
    }

    // Tarama bitti ve hiç cihaz yoksa IP girişini kendiliğinden aç
    LaunchedEffect(s.scanning) {
        if (s.scanning) {
            sawScan = true
        } else if (sawScan && s.devices.isEmpty() && s.connected == null && s.lanAvailable) {
            showIp = true
        }
    }

    val others = s.devices.filter { it.id != s.connected?.id }
    val busy = s.connecting != null || s.probing

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yayınla") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    "Aynı Wi-Fi ağındaki DLNA/UPnP cihazları",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))

                s.connected?.let { dev ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.CastConnected, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                dev.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                s.status ?: "Yayın sürüyor",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { vm.cast.disconnect() }) { Text("Durdur") }
                    }
                }

                if (s.connected == null && s.status != null) {
                    Text(
                        s.status!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }

                s.error?.let { err ->
                    Text(
                        err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }

                if (s.scanning || busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }

                others.forEach { dev ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = !busy) { vm.cast.connect(dev) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Cast, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                dev.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            val sub = listOfNotNull(dev.model, dev.host).joinToString(" • ")
                            Text(
                                sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (!s.scanning && others.isEmpty() && s.connected == null && !busy) {
                    Text(
                        if (s.lanAvailable) "Ağda yayınlanacak cihaz bulunamadı" else "Wi-Fi ağına bağlı değilsiniz",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                    )
                    if (s.lanAvailable) {
                        Text(
                            "• Telefon ve TV aynı Wi-Fi ağında olmalı\n" +
                                "• TV'de DLNA / Medya oynatıcı (Renderer, Ev ağı) özelliği açık olmalı\n" +
                                "• Yönlendiricide “AP / istemci izolasyonu” kapalı olmalı\n" +
                                "• Bulunamazsa aşağıdan TV'nin IP adresini girin",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { showIp = !showIp }) {
                    Text(if (showIp) "IP girişini gizle" else "IP adresi ile bağlan")
                }
                if (showIp) {
                    val connectNow = {
                        if (ip.isNotBlank() && !busy) vm.cast.connectByIp(ip)
                    }
                    OutlinedTextField(
                        value = ip,
                        onValueChange = { ip = it },
                        label = { Text("IP adresi (örn. 192.168.1.20)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { connectNow() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { connectNow() },
                        enabled = ip.isNotBlank() && !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (s.probing) "Aranıyor…" else "Bağlan") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.cast.startScan() }, enabled = !s.scanning && !busy) { Text("Yeniden tara") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Kapat") } }
    )
}
