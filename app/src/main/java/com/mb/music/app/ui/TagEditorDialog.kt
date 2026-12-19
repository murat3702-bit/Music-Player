package com.mb.music.app.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.window.DialogProperties
import com.mb.music.app.tags.FileNames
import com.mb.music.app.tags.TagFields
import com.mb.music.app.tags.TagLaunch

/** "Etiketleri düzenle": çalan parçanın etiketlerini ve dosya adını (başlığa göre) günceller. */
@Composable
fun TagEditorDialog(vm: AppViewModel) {
    val ui by vm.tagUi.collectAsStateWithLifecycle()

    // Yazma izni / sistem onayı gerektiğinde ViewModel istek gönderir
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        vm.onTagAccessResult(it.resultCode == Activity.RESULT_OK)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.onTagAccessResult(it)
    }
    LaunchedEffect(Unit) {
        vm.tagLaunch.collect {
            when (it) {
                is TagLaunch.Intent -> consent.launch(IntentSenderRequest.Builder(it.sender).build())
                is TagLaunch.Permission -> permission.launch(it.name)
            }
        }
    }

    if (!ui.open) return
    var f by remember(ui.initial, ui.track?.id) { mutableStateOf(ui.initial) }
    val busy = ui.loading || ui.saving

    AlertDialog(
        onDismissRequest = { vm.closeTagEditor() },
        // Tutamacı pencerenin dışına sürüklerken yanlışlıkla kapanmasın (girilenler kaybolmasın); geri tuşu yine kapatır
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("Etiketleri düzenle") },
        text = {
            if (ui.loading) {
                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    ui.notice?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Field("Başlık", f.title, !busy, wrap = true) { f = f.copy(title = it) }
                    Text(
                        "Dosya adı: " + (FileNames.fileName(f.title, ui.ext) ?: "—"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                    )
                    val tags = !busy && ui.canWriteTags
                    Field("Sanatçı", f.artist, tags, wrap = true) { f = f.copy(artist = it) }
                    Field("Albüm", f.album, tags, wrap = true) { f = f.copy(album = it) }
                    Field("Albüm sanatçısı", f.albumArtist, tags, wrap = true) { f = f.copy(albumArtist = it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field("Yıl", f.year, tags, Modifier.weight(1f), KeyboardType.Number) { f = f.copy(year = it) }
                        Field("Şarkı #", f.trackNo, tags, Modifier.weight(1f), KeyboardType.Number) { f = f.copy(trackNo = it) }
                    }
                    Field("Tür", f.genre, tags, wrap = true) { f = f.copy(genre = it) }
                    Field("Sözler", f.lyrics, tags, singleLine = false) { f = f.copy(lyrics = it) }
                    Field("Yorum", f.comment, tags, singleLine = false) { f = f.copy(comment = it) }
                    if (ui.saving) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                        Text("Kaydediliyor…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    }
                    ui.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.saveTags(f) }, enabled = !busy) { Text("Kaydet") } },
        dismissButton = { TextButton(onClick = { vm.closeTagEditor() }, enabled = !ui.saving) { Text("İptal") } }
    )
}

/**
 * [wrap]: tek satırlık değer, ama uzunsa alt satıra sarar. Böylece yatay kaydırma olmaz; imleç/seçim tutamacı
 * metnin sonuna kadar alanın genişliği içinde sürüklenir ve üst kaydırma jestleriyle çakışmaz.
 */
@Composable
private fun Field(
    label: String,
    value: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    wrap: Boolean = false,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        // Satır sonu girilemez; yapıştırılan satır sonları boşluğa çevrilir
        value = value,
        onValueChange = { onChange(if (wrap) it.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ') else it) },
        label = { Text(label) },
        enabled = enabled,
        singleLine = singleLine && !wrap,
        minLines = if (singleLine) 1 else 3,
        maxLines = if (!singleLine) 6 else if (wrap) 4 else 1,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboard,
            imeAction = if (singleLine) ImeAction.Done else ImeAction.Default
        ),
        modifier = modifier.fillMaxWidth().padding(top = 8.dp)
    )
}
