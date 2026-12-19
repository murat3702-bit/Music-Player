package com.mb.music.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.palette.graphics.Palette
import com.mb.music.app.audio.ArtLoader
import com.mb.music.app.audio.SleepTimer
import com.mb.music.app.data.extraAlbumId
import com.mb.music.app.data.extraExternalUri
import com.mb.music.app.data.extraPath
import com.mb.music.app.data.extraTrackId

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlayerScreen(vm: AppViewModel, onClose: () -> Unit) {
    val ui by vm.conn.ui.collectAsStateWithLifecycle()
    val pos by vm.conn.position.collectAsStateWithLifecycle()
    val codec by vm.codec.collectAsStateWithLifecycle()
    val favs by vm.favorites.collectAsStateWithLifecycle()
    val sleepLeft by SleepTimer.remaining.collectAsStateWithLifecycle()
    val castState by vm.cast.state.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val item = ui.item

    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableStateOf(0f) }

    BackHandler {
        if (showQueue) showQueue = false else if (showLyrics) showLyrics = false else onClose()
    }

    val trackId = item?.extraTrackId ?: -1L
    val albumId = item?.extraAlbumId ?: -1L
    val externalUri = item?.extraExternalUri
    val accent by produceState<Color?>(null, trackId, albumId, externalUri) {
        value = null
        val bmp = ArtLoader.load(ctx, trackId, albumId, 256, externalUri)
        if (bmp != null) {
            val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                Palette.from(bmp).maximumColorCount(16).generate()
            }
            val rgb = p.getVibrantColor(p.getMutedColor(p.getDominantColor(0)))
            if (rgb != 0) value = Color(rgb)
        }
    }
    val base = MaterialTheme.colorScheme.background
    val tint = accent ?: MaterialTheme.colorScheme.primary
    val top = lerp(base, tint, 0.22f)

    Surface(Modifier.fillMaxSize(), color = base) {
        Box(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, base)))
        ) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Kapat", modifier = Modifier.size(32.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Text("Şimdi çalıyor", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { vm.showCast = true }) {
                        Icon(
                            Icons.Rounded.Cast, contentDescription = "Yayınla",
                            tint = if (castState.connected != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { vm.showEq = true }) {
                        Icon(Icons.Rounded.Equalizer, contentDescription = "Ekolayzır")
                    }
                    IconButton(onClick = { (ctx as? android.app.Activity)?.let { vm.exitApp(it) } }) {
                        Icon(Icons.Rounded.PowerSettingsNew, contentDescription = "Uygulamayı Kapat")
                    }
                }

                castState.connected?.let { dev ->
                    Text(
                        "Yayın: ${dev.name}" + (castState.status?.let { " • $it" } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Kapak <-> Şarkı sözleri
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Crossfade(targetState = showLyrics, label = "lyrics") { lyr ->
                        if (lyr) {
                            LyricsView(vm, pos, onToggle = { showLyrics = false })
                        } else {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                ArtImage(
                                    trackId, albumId,
                                    Modifier.fillMaxWidth().aspectRatio(1f).clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { showLyrics = true },
                                    size = 800, corner = 20.dp,
                                    externalUri = externalUri
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            item?.currentTitle() ?: "", maxLines = 1, softWrap = false,
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                        )
                        Text(
                            item?.currentArtist() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val path = item?.extraPath
                    val fav = path != null && path in favs
                    IconButton(onClick = { vm.toggleFavorite(path) }) {
                        Icon(
                            if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favori",
                            tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (codec.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        codec,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                val dur = ui.durationMs.coerceAtLeast(1L)
                val shown = if (dragging) dragValue else pos.toFloat().coerceIn(0f, dur.toFloat())
                Slider(
                    value = shown,
                    onValueChange = { dragging = true; dragValue = it },
                    onValueChangeFinished = { vm.conn.seekTo(dragValue.toLong()); dragging = false },
                    valueRange = 0f..dur.toFloat(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(fmtTime(shown.toLong()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(fmtTime(ui.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { vm.conn.toggleShuffle() }) {
                        Icon(
                            Icons.Rounded.Shuffle, contentDescription = "Karıştır",
                            tint = if (ui.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { vm.conn.previous() }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Önceki", modifier = Modifier.size(36.dp))
                    }
                    Box(
                        Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                            .clickable { vm.conn.togglePlay() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Oynat/Duraklat",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                    IconButton(onClick = { vm.conn.next() }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Sonraki", modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = { vm.conn.cycleRepeat() }) {
                        Icon(
                            if (ui.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = "Tekrarla",
                            tint = if (ui.repeat != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showLyrics = !showLyrics }) {
                        Icon(
                            Icons.Rounded.Lyrics, contentDescription = "Şarkı sözleri",
                            tint = if (showLyrics) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { vm.showEq = true }) {
                        Icon(Icons.Rounded.Equalizer, contentDescription = "Ekolayzır", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { sleepMenu = true }) {
                                Icon(
                                    Icons.Rounded.Bedtime, contentDescription = "Uyku zamanlayıcısı",
                                    tint = if (sleepLeft != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            sleepLeft?.let {
                                Text(fmtTime(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                            listOf(5, 10, 15, 30, 45, 60).forEach { m ->
                                DropdownMenuItem(
                                    text = { Text("$m dakika") },
                                    onClick = { SleepTimer.start(m); sleepMenu = false }
                                )
                            }
                            if (sleepLeft != null) {
                                DropdownMenuItem(
                                    text = { Text("Zamanlayıcıyı iptal et") },
                                    onClick = { SleepTimer.cancel(); sleepMenu = false }
                                )
                            }
                        }
                    }
                    IconButton(onClick = { showQueue = true }) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Çalma sırası", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.openTagEditor() }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Etiketleri düzenle", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (showQueue) QueueSheet(vm, ui) { showQueue = false }
    TagEditorDialog(vm)
}

@Composable
fun LyricsView(vm: AppViewModel, posMs: Long, onToggle: () -> Unit) {
    val state by vm.lyrics.collectAsStateWithLifecycle()
    // Çevrimiçi arama yalnızca bu görünüm açıkken yapılır
    DisposableEffect(Unit) {
        vm.setLyricsVisible(true)
        onDispose { vm.setLyricsVisible(false) }
    }
    when (val s = state) {
        is LyricsState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        is LyricsState.None, is LyricsState.Offline -> Box(
            Modifier.fillMaxSize().clickable(onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Şarkı sözü bulunamadı", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                if (s is LyricsState.Offline) {
                    Text("İnternet bağlantısı kurulamadı", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { vm.retryLyrics() }) { Text("Yeniden dene") }
            }
        }
        is LyricsState.Plain -> key(s.text) {
            // Zamanlamasız söz: elle kaydırılır, dokununca kapağa döner
            Text(
                s.text,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxSize()
                    .clickable(onClick = onToggle)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 24.dp, horizontal = 8.dp)
            )
        }
        is LyricsState.Lines -> {
            val lines = s.lines
            val listState = rememberLazyListState()
            var active = -1
            for (i in lines.indices) {
                if (lines[i].timeMs <= posMs + 150) active = i else break
            }
            var viewportH by remember { mutableStateOf(0) }
            LaunchedEffect(active, viewportH) {
                if (active >= 0 && viewportH > 0) {
                    listState.animateScrollToItem(active, scrollOffset = -(viewportH / 3))
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().onSizeChanged { viewportH = it.height },
                contentPadding = PaddingValues(vertical = 120.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                itemsIndexed(lines) { i, line ->
                    val isActive = i == active
                    val size by animateFloatAsState(if (isActive) 24f else 18f, label = "sz")
                    val alpha by animateFloatAsState(if (isActive) 1f else 0.45f, label = "al")
                    Text(
                        text = line.text.ifBlank { "♪" },
                        fontSize = size.sp,
                        lineHeight = (size * 1.35f).sp,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                        modifier = Modifier.fillMaxWidth()
                            .clickable { vm.conn.seekTo(line.timeMs) }
                            .padding(vertical = 10.dp, horizontal = 8.dp)
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(vm: AppViewModel, ui: com.mb.music.app.audio.PlayerUi, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Çalma sırası (${ui.queue.size})",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
        val state = rememberLazyListState()
        LaunchedEffect(Unit) { if (ui.index > 0) state.scrollToItem(ui.index) }
        LazyColumn(state = state, modifier = Modifier.fillMaxWidth().height(420.dp)) {
            itemsIndexed(ui.queue, key = { i, it -> "$i-${it.mediaId}" }) { i, it ->
                val current = i == ui.index
                Row(
                    Modifier.fillMaxWidth().clickable { vm.conn.playIndex(i) }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtImage(
                        it.extraTrackId, it.extraAlbumId, Modifier.size(40.dp), size = 100, corner = 6.dp,
                        externalUri = it.extraExternalUri
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            it.currentTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal
                        )
                        Text(
                            it.currentArtist(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { vm.conn.removeAt(i) }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Sıradan çıkar")
                    }
                }
            }
        }
    }
}
