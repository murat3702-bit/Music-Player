package com.mb.music.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mb.music.app.audio.ArtLoader
import com.mb.music.app.audio.PlayerUi
import com.mb.music.app.data.TrackEntity
import com.mb.music.app.data.extraAlbumId
import com.mb.music.app.data.extraExternalUri
import com.mb.music.app.data.extraPath
import com.mb.music.app.data.extraTrackId
import com.mb.music.app.data.hasAudioPermission
import com.mb.music.app.data.requiredPermissions

@Composable
fun Root(vm: AppViewModel) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(hasAudioPermission(ctx)) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = hasAudioPermission(ctx)
        if (granted) vm.sync()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        granted = hasAudioPermission(ctx)
        if (granted) vm.sync()
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!granted) launcher.launch(requiredPermissions())
    }
    if (granted) {
        MainScaffold(vm)
    } else {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text("Müzik kütüphanesine erişim gerekli", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Cihazdaki şarkıları listelemek ve bildirim kontrollerini göstermek için izin verin.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = { launcher.launch(requiredPermissions()) }) { Text("İzin ver") }
        }
    }
}

@Composable
fun MainScaffold(vm: AppViewModel) {
    var tab by rememberSaveable { mutableStateOf("songs") }
    val ui by vm.conn.ui.collectAsStateWithLifecycle()
    val detail = vm.detail
    val scanFolders by vm.scanFolders.collectAsStateWithLifecycle()
    val showAlbums by vm.showAlbumsTab.collectAsStateWithLifecycle()
    val showArtists by vm.showArtistsTab.collectAsStateWithLifecycle()
    val showFolders by vm.showFoldersTab.collectAsStateWithLifecycle()

    // Görünür sekmeler: Şarkılar her zaman var
    val visibleTabs = buildList {
        add(Triple("songs", "Şarkılar", Icons.Rounded.MusicNote))
        if (showAlbums) add(Triple("albums", "Albümler", Icons.Rounded.Album))
        if (showArtists) add(Triple("artists", "Sanatçılar", Icons.Rounded.Person))
        if (showFolders) add(Triple("folders", "Klasörler", Icons.Rounded.Folder))
    }
    // Aktif sekme gizlenirse Şarkılar'a geç
    androidx.compose.runtime.LaunchedEffect(visibleTabs.map { it.first }, tab) {
        if (visibleTabs.none { it.first == tab }) tab = "songs"
    }
    val noFolders = scanFolders != null && scanFolders!!.isEmpty()
    androidx.compose.runtime.LaunchedEffect(noFolders) { if (noFolders) vm.detail = null }

    BackHandler(enabled = detail != null) { vm.detail = null }

    // Android 11+: .lrc dosyaları medya olmadığından "tüm dosyalara erişim" gerekir
    val appCtx = LocalContext.current
    var lrcAsked by rememberSaveable { mutableStateOf(false) }
    var allFiles by remember {
        mutableStateOf(
            android.os.Build.VERSION.SDK_INT < 30 || android.os.Environment.isExternalStorageManager()
        )
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val now = android.os.Environment.isExternalStorageManager()
            if (now && !allFiles) vm.reloadLyrics()
            allFiles = now
        }
    }
    if (!allFiles && !lrcAsked) {
        AlertDialog(
            onDismissRequest = { lrcAsked = true },
            title = { Text("Şarkı sözleri için izin") },
            text = {
                Text("Şarkı yanındaki .lrc dosyalarını okuyabilmek için \"tüm dosyalara erişim\" izni gerekir. İsterseniz atlayabilirsiniz; müzik yine çalışır.")
            },
            confirmButton = {
                TextButton(onClick = {
                    lrcAsked = true
                    val i = android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        android.net.Uri.parse("package:${appCtx.packageName}")
                    )
                    runCatching { appCtx.startActivity(i) }
                }) { Text("Ayarlara git") }
            },
            dismissButton = { TextButton(onClick = { lrcAsked = true }) { Text("Şimdi değil") } }
        )
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                if (detail == null) LibraryTopBar(vm) else DetailHeader(vm, detail)
            },
            bottomBar = {
                Column {
                    if (ui.item != null) {
                        MiniPlayer(vm, ui) { vm.showPlayer = true }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    NavigationBar {
                        visibleTabs.forEach { (id, label, icon) ->
                            NavigationBarItem(
                                selected = tab == id && detail == null,
                                onClick = { tab = id; vm.detail = null },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (scanFolders == null) {
                    // klasör listesi yükleniyor
                } else if (noFolders) {
                    NoFoldersScreen(vm)
                } else if (detail != null) {
                    DetailContent(vm, ui, detail)
                } else {
                    when (tab) {
                        "albums" -> AlbumsTab(vm)
                        "artists" -> ArtistsTab(vm)
                        "folders" -> FoldersTab(vm)
                        else -> SongsTab(vm, ui)
                    }
                }
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = vm.showPlayer,
            enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut()
        ) {
            PlayerScreen(vm, onClose = { vm.showPlayer = false })
        }

        if (vm.showEq) EqScreen(vm, onClose = { vm.showEq = false })
        if (vm.showSettings) SettingsScreen(vm, onClose = { vm.showSettings = false })
        if (vm.showCast) CastDialog(vm) { vm.showCast = false }

        val target = vm.addToPlaylistTarget
        if (target != null) AddToPlaylistDialog(vm, target) { vm.addToPlaylistTarget = null }
    }
}

@Composable
fun LibraryTopBar(vm: AppViewModel) {
    val query by vm.query.collectAsStateWithLifecycle()
    val sortKey by vm.sortKey.collectAsStateWithLifecycle()
    val asc by vm.sortAsc.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    val hostActivity = run {
        var c: android.content.Context? = LocalContext.current
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        c as? android.app.Activity
    }

    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val clearButton: (@Composable () -> Unit)? = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { vm.query.value = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Temizle")
                    }
                }
            } else null
            TextField(
                value = query,
                onValueChange = { vm.query.value = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ara…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = clearButton,
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            )
            Box {
                IconButton(onClick = { sortMenu = true }) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sırala")
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    listOf("name" to "İsim", "date" to "Tarih", "duration" to "Süre").forEach { (k, label) ->
                        val suffix = if (k == sortKey) (if (asc) "  ↑" else "  ↓") else ""
                        DropdownMenuItem(
                            text = {
                                Text(
                                    label + suffix,
                                    fontWeight = if (k == sortKey) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = { vm.setSort(k); sortMenu = false }
                        )
                    }
                }
            }
            IconButton(onClick = { vm.showEq = true }) {
                Icon(Icons.Rounded.Equalizer, contentDescription = "Ekolayzır")
            }
            Box {
                IconButton(onClick = { moreMenu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Daha fazla")
                }
                DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Kütüphaneyi yenile") },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                        onClick = { vm.sync(); moreMenu = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Yayınla") },
                        leadingIcon = { Icon(Icons.Rounded.Cast, null) },
                        onClick = { moreMenu = false; vm.showCast = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Ayarlar") },
                        leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                        onClick = { vm.showSettings = true; moreMenu = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Uygulamayı Kapat") },
                        leadingIcon = { Icon(Icons.Rounded.PowerSettingsNew, null) },
                        onClick = {
                            moreMenu = false
                            hostActivity?.let { vm.exitApp(it) }
                        }
                    )
                }
            }
        }
        if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
    }
}

@Composable
fun ArtImage(
    trackId: Long,
    albumId: Long,
    modifier: Modifier = Modifier,
    size: Int = 160,
    corner: Dp = 8.dp,
    externalUri: String? = null,
    active: Boolean = false,
    playing: Boolean = false
) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, trackId, albumId, size, externalUri) {
        value = ArtLoader.load(ctx, trackId, albumId, size, externalUri)
    }
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else if (!active) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                modifier = Modifier.align(Alignment.Center).fillMaxSize(0.5f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (active) {
            // Kapak varsa çubuklar okunaklı kalsın diye temaya uygun yarı saydam örtü
            if (b != null) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)))
            }
            PlayingBars(playing, Modifier.align(Alignment.Center).fillMaxSize(0.45f))
        }
    }
}

@Composable
fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun TrackRow(
    t: TrackEntity,
    current: Boolean,
    favorite: Boolean,
    vm: AppViewModel,
    playlistId: Long?,
    onClick: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Oynatma durumu yalnızca aktif satırda izlenir
        val playing = if (current) vm.conn.ui.collectAsStateWithLifecycle().value.isPlaying else false
        ArtImage(t.id, t.albumId, Modifier.size(48.dp), active = current, playing = playing)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                "${t.artist} • ${t.album}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (favorite) {
            Icon(
                Icons.Rounded.Favorite, null, Modifier.size(16.dp).padding(end = 0.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            fmtTime(t.durationMs),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Seçenekler") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(if (favorite) "Favorilerden çıkar" else "Favorilere ekle") },
                    leadingIcon = {
                        Icon(if (favorite) Icons.Rounded.FavoriteBorder else Icons.Rounded.Favorite, null)
                    },
                    onClick = { vm.toggleFavorite(t.path); menu = false }
                )
                DropdownMenuItem(
                    text = { Text("Çalma listesine ekle") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    onClick = { vm.addToPlaylistTarget = t.path; menu = false }
                )
                DropdownMenuItem(
                    text = { Text("Sıradaki olarak çal") },
                    onClick = { vm.playNext(t); menu = false }
                )
                DropdownMenuItem(
                    text = { Text("Sıraya ekle") },
                    onClick = { vm.addToQueue(t); menu = false }
                )
                if (playlistId != null) {
                    DropdownMenuItem(
                        text = { Text("Listeden çıkar") },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                        onClick = { vm.removeFromPlaylist(playlistId, t.path); menu = false }
                    )
                }
            }
        }
    }
}

@Composable
fun SongsTab(vm: AppViewModel, ui: PlayerUi) {
    val songs by vm.songs.collectAsStateWithLifecycle()
    val filter by vm.songFilter.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val favs by vm.favorites.collectAsStateWithLifecycle()
    val all by vm.allTracks.collectAsStateWithLifecycle()
    var showNew by remember { mutableStateOf(false) }
    val curId = ui.item?.extraTrackId ?: -1L
    val playlistId = if (filter.startsWith("pl:")) filter.removePrefix("pl:").toLongOrNull() else null

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = filter == "all",
                    onClick = { vm.songFilter.value = "all" },
                    label = { Text("Tümü") }
                )
            }
            item {
                FilterChip(
                    selected = filter == "fav",
                    onClick = { vm.songFilter.value = "fav" },
                    label = { Text("Favoriler") }
                )
            }
            items(playlists, key = { it.id }) { p ->
                FilterChip(
                    selected = filter == "pl:${p.id}",
                    onClick = { vm.songFilter.value = "pl:${p.id}" },
                    label = { Text(p.name) }
                )
            }
            item {
                AssistChip(
                    onClick = { showNew = true },
                    label = { Text("Yeni liste") },
                    leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) }
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${songs.size} şarkı",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (playlistId != null) {
                TextButton(onClick = { vm.deletePlaylist(playlistId) }) { Text("Listeyi sil") }
            }
            FilledTonalButton(onClick = { vm.shuffleAll(songs) }, enabled = songs.isNotEmpty()) {
                Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Karışık çal")
            }
        }
        if (songs.isEmpty()) {
            EmptyState(if (all.isEmpty()) "Müzik bulunamadı" else "Sonuç yok")
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
                itemsIndexed(songs, key = { _, t -> t.id }) { i, t ->
                    TrackRow(
                        t = t,
                        current = t.id == curId,
                        favorite = t.path in favs,
                        vm = vm,
                        playlistId = playlistId,
                        onClick = { vm.playFrom(songs, i, if (playlistId != null) "pl:$playlistId" else "songs") }
                    )
                }
            }
        }
    }
    if (showNew) NewPlaylistDialog(onDismiss = { showNew = false }) { vm.createPlaylist(it, null) }
}

@Composable
fun AlbumsTab(vm: AppViewModel) {
    val albums by vm.albums.collectAsStateWithLifecycle()
    if (albums.isEmpty()) {
        EmptyState("Albüm bulunamadı")
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(8.dp)
    ) {
        items(albums, key = { it.id }) { a ->
            Column(
                Modifier.clickable { vm.detail = Detail("album:${a.id}", a.name, a.artist) }.padding(8.dp)
            ) {
                ArtImage(a.trackId, a.id, Modifier.fillMaxWidth().aspectRatio(1f), size = 400, corner = 12.dp)
                Spacer(Modifier.height(6.dp))
                Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    "${a.artist} • ${a.count}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun ArtistsTab(vm: AppViewModel) {
    val artists by vm.artists.collectAsStateWithLifecycle()
    if (artists.isEmpty()) {
        EmptyState("Sanatçı bulunamadı")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(artists, key = { it.name }) { a ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    vm.detail = Detail(
                        "artist:${com.mb.music.app.data.MediaIds.enc(a.name)}", a.name,
                        "${a.albumCount} albüm • ${a.trackCount} şarkı"
                    )
                }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        a.name.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${a.albumCount} albüm • ${a.trackCount} şarkı",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun FoldersTab(vm: AppViewModel) {
    val folders by vm.folders.collectAsStateWithLifecycle()
    if (folders.isEmpty()) {
        EmptyState("Klasör bulunamadı")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(folders, key = { it.path }) { f ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    vm.detail = Detail("folder:${com.mb.music.app.data.MediaIds.enc(f.path)}", f.name, f.path)
                }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Folder, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        f.path,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "${f.count}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun DetailHeader(vm: AppViewModel, d: Detail) {
    val tracks by vm.detailTracks.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { vm.detail = null }) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Geri")
        }
        Column(Modifier.weight(1f)) {
            Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(
                d.subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        FilledTonalButton(onClick = { vm.shuffleAll(tracks, d.ctx) }, enabled = tracks.isNotEmpty()) {
            Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Karışık")
        }
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
fun DetailContent(vm: AppViewModel, ui: PlayerUi, d: Detail) {
    val tracks by vm.detailTracks.collectAsStateWithLifecycle()
    val favs by vm.favorites.collectAsStateWithLifecycle()
    val curId = ui.item?.extraTrackId ?: -1L
    if (tracks.isEmpty()) {
        EmptyState("Şarkı yok")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
            TrackRow(
                t = t,
                current = t.id == curId,
                favorite = t.path in favs,
                vm = vm,
                playlistId = null,
                onClick = { vm.playFrom(tracks, i, d.ctx) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MiniPlayer(vm: AppViewModel, ui: PlayerUi, onOpen: () -> Unit) {
    val pos by vm.conn.position.collectAsStateWithLifecycle()
    val item = ui.item ?: return
    val progress = if (ui.durationMs > 0) (pos.toFloat() / ui.durationMs).coerceIn(0f, 1f) else 0f
    // Listeden ve gezinme çubuğundan ayrılan kart: farklı ton, ince kenarlık, hafif yükselti
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 6.dp
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(
                    item.extraTrackId, item.extraAlbumId, Modifier.size(44.dp), size = 120,
                    externalUri = item.extraExternalUri
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.currentTitle(), maxLines = 1, softWrap = false,
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                    )
                    Text(
                        item.currentArtist(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { vm.conn.togglePlay() }) {
                    Icon(if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Oynat/Duraklat")
                }
                IconButton(onClick = { vm.conn.next() }) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Sonraki")
                }
            }
            // İlerleme çizgisi: 5 dp, yuvarlak uçlu; kartın alt köşelerine taşmaması için içeride
            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 5.dp).height(5.dp)) {
                Box(
                    Modifier.fillMaxWidth(progress).height(5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

@Composable
fun NewPlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yeni çalma listesi") },
        text = {
            TextField(value = name, onValueChange = { name = it }, singleLine = true, placeholder = { Text("Liste adı") })
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onCreate(name); onDismiss() }
            ) { Text("Oluştur") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}

@Composable
fun AddToPlaylistDialog(vm: AppViewModel, path: String, onDismiss: () -> Unit) {
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Çalma listesine ekle") },
        text = {
            Column {
                playlists.forEach { p ->
                    Text(
                        p.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { vm.addToPlaylist(p.id, path); onDismiss() }
                            .padding(vertical = 12.dp)
                    )
                }
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    placeholder = { Text("Yeni liste adı") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { vm.createPlaylist(name, path); onDismiss() }
            ) { Text("Oluştur ve ekle") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Kapat") } }
    )
}
