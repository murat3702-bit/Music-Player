package com.sade.muzik.ui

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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sade.muzik.tags.FileNames
import com.sade.muzik.tags.TagFields
import com.sade.muzik.tags.TagLaunch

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
                    Field("Başlık", f.title, !busy) { f = f.copy(title = it) }
                    Text(
                        "Dosya adı: " + (FileNames.fileName(f.title, ui.ext) ?: "—"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                    )
                    val tags = !busy && ui.canWriteTags
                    Field("Sanatçı", f.artist, tags) { f = f.copy(artist = it) }
                    Field("Albüm", f.album, tags) { f = f.copy(album = it) }
                    Field("Albüm sanatçısı", f.albumArtist, tags) { f = f.copy(albumArtist = it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field("Yıl", f.year, tags, Modifier.weight(1f), KeyboardType.Number) { f = f.copy(year = it) }
                        Field("Şarkı #", f.trackNo, tags, Modifier.weight(1f), KeyboardType.Number) { f = f.copy(trackNo = it) }
                    }
                    Field("Tür", f.genre, tags) { f = f.copy(genre = it) }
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

@Composable
private fun Field(
    label: String,
    value: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        maxLines = if (singleLine) 1 else 6,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = modifier.fillMaxWidth().padding(top = 8.dp)
    )
}
