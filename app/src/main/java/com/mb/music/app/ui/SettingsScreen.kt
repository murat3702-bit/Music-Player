package com.mb.music.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Android'in klasör seçme penceresini açan fonksiyonu döndürür. */
@Composable
fun rememberFolderPicker(vm: AppViewModel): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) vm.addFolder(uri)
    }
    return { launcher.launch(null) }
}

/** Hiç klasör seçilmemişken tüm sekmelerde gösterilen yönlendirme ekranı. */
@Composable
fun NoFoldersScreen(vm: AppViewModel) {
    val pick = rememberFolderPicker(vm)
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Henüz klasör seçilmedi", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Müzik listesi yalnızca seçtiğiniz klasörlerden oluşturulur. Başlamak için müziklerinizin bulunduğu bir klasör ekleyin.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = pick) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Klasör ekle")
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp)
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val folders by vm.scanFolders.collectAsStateWithLifecycle()
    val includeSub by vm.includeSub.collectAsStateWithLifecycle()
    val showAlbums by vm.showAlbumsTab.collectAsStateWithLifecycle()
    val showArtists by vm.showArtistsTab.collectAsStateWithLifecycle()
    val showFolders by vm.showFoldersTab.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val eqState by vm.eq.state.collectAsStateWithLifecycle()
    val pick = rememberFolderPicker(vm)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Geri")
                }
                Text("Ayarlar", style = MaterialTheme.typography.titleLarge)
            }

            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                SectionTitle("Taranacak klasörler")
                Text(
                    "Yalnızca burada eklediğiniz klasörlerdeki müzikler kütüphaneye alınır.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                val list = folders.orEmpty()
                if (folders != null && list.isEmpty()) {
                    Text(
                        "Henüz klasör eklenmedi.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                list.forEach { f ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            if (f.path != null) {
                                Text(
                                    f.path, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(onClick = { vm.removeFolder(f) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Klasörü çıkar")
                        }
                    }
                }
                OutlinedButton(onClick = pick, modifier = Modifier.padding(top = 8.dp)) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Klasör ekle")
                }
                Spacer(Modifier.height(8.dp))
                SwitchRow(
                    title = "Alt klasörleri dahil et",
                    subtitle = "Kapalıysa yalnızca seçilen klasörün doğrudan içindeki dosyalar alınır.",
                    checked = includeSub,
                    onChange = { vm.setIncludeSub(it) }
                )

                HorizontalDivider(Modifier.padding(top = 12.dp))
                SectionTitle("Sekme görünürlüğü")
                SwitchRow("Şarkılar", "Her zaman görünür", checked = true, enabled = false, onChange = {})
                SwitchRow("Albümler", null, showAlbums) { vm.setTabVisible("albums", it) }
                SwitchRow("Sanatçılar", null, showArtists) { vm.setTabVisible("artists", it) }
                SwitchRow("Klasörler", null, showFolders) { vm.setTabVisible("folders", it) }

                HorizontalDivider(Modifier.padding(top = 12.dp))
                SectionTitle("Ses")
                SwitchRow(
                    title = "Ses yüksekliğini eşitle",
                    subtitle = "ReplayGain etiketi olan parçalar parça başına dengelenir; etiketsiz parçalara sabit +3 dB uygulanır.",
                    checked = eqState.loudness,
                    onChange = { vm.eq.setLoudnessEqualizer(it) }
                )

                HorizontalDivider(Modifier.padding(top = 12.dp))
                SectionTitle("Tema")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf("system" to "Sistem", "light" to "Açık", "dark" to "Koyu", "amoled" to "Saf siyah")
                    ) { (k, label) ->
                        FilterChip(selected = theme == k, onClick = { vm.setTheme(k) }, label = { Text(label) })
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}
