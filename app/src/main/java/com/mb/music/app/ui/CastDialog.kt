package com.mb.music.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Uygulama içi yayın penceresi: aynı ağdaki DLNA/UPnP oynatıcıları listeler, yeniden tarar,
 * bulunamazsa IP adresiyle bağlanmayı sunar ve bağlantı durumunu açıkça gösterir.
 * Sistem ayarları yalnızca Bluetooth sekmesinde kullanıcı düğmeye dokununca açılır.
 */
@Composable
fun CastDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val s by vm.cast.state.collectAsStateWithLifecycle()
    var showIp by remember { mutableStateOf(false) }
    var ip by remember { mutableStateOf("") }
    var sawScan by remember { mutableStateOf(false) }
    val bt by vm.bt.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(if (vm.bt.state.value.selected != null) 1 else 0) }
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.bt.refresh()
    }
    fun openSettings(intent: Intent) {
        runCatching { context.startActivity(intent) }
    }

    // Her sekme yalnızca görünürken çalışır: DLNA taraması veya Bluetooth listesi
    DisposableEffect(tab) {
        if (tab == 0) vm.cast.startScan() else vm.bt.open()
        onDispose { if (tab == 0) vm.cast.stopScan() else vm.bt.close() }
    }

    // İzin / Bluetooth ayarlarından dönünce listeyi tazele
    LifecycleResumeEffect(tab) {
        if (tab == 1) vm.bt.refresh()
        onPauseOrDispose { }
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
            Column(Modifier.fillMaxWidth()) {
              TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                  listOf("Ağ (TV/DLNA)", "Bluetooth").forEachIndexed { i, label ->
                      Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label, maxLines = 1) })
                  }
              }
              Spacer(Modifier.height(12.dp))
              Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
               if (tab == 1) {
                BluetoothTab(
                    s = bt,
                    busy = busy,
                    onPermission = { permission.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                    onAppSettings = {
                        openSettings(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                        )
                    },
                    onBluetoothSettings = { openSettings(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                    onSelect = { dev ->
                        // Ağ yayını açıkken yerel ses kısıktır: Bluetooth'a geçince yayın durdurulur
                        if (vm.bt.select(dev) && s.connected != null) vm.cast.disconnect()
                    },
                    onDefault = { vm.bt.clear() }
                )
               } else {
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
              }
            }
        },
        confirmButton = {
            if (tab == 0) {
                TextButton(onClick = { vm.cast.startScan() }, enabled = !s.scanning && !busy) { Text("Yeniden tara") }
            } else {
                TextButton(onClick = { openSettings(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) {
                    Text("Bluetooth ayarları")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Kapat") } }
    )
}
