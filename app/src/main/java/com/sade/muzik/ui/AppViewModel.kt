package com.sade.muzik.ui

import android.app.Application
import android.content.Intent
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import com.sade.muzik.data.isExternal
import com.sade.muzik.data.Items
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableSharedFlow
import java.io.File
import com.sade.muzik.data.ExternalAudio
import com.sade.muzik.data.ScanFolder
import com.sade.muzik.data.extraDisplayName
import com.sade.muzik.data.extraExternalUri
import com.sade.muzik.data.scanFolderOf
import com.sade.muzik.data.treeUriToPath
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import com.sade.muzik.MusicApp
import com.sade.muzik.audio.CodecInfo
import com.sade.muzik.data.FavoriteEntity
import com.sade.muzik.data.PlaylistEntity
import com.sade.muzik.data.Repository
import com.sade.muzik.data.TrackEntity
import com.sade.muzik.data.extraMime
import com.sade.muzik.data.extraPath
import com.sade.muzik.data.extraSize
import com.sade.muzik.data.extraTrackId
import com.sade.muzik.data.toMediaItem
import com.sade.muzik.tags.Access
import com.sade.muzik.tags.TagEditor
import com.sade.muzik.tags.TagFields
import com.sade.muzik.tags.TagLaunch
import com.sade.muzik.tags.TagUi
import com.sade.muzik.lyrics.Lyrics
import com.sade.muzik.lyrics.LyricsQuery
import com.sade.muzik.lyrics.LyricsRepository
import com.sade.muzik.lyrics.LrcLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale
import kotlin.random.Random

data class AlbumItem(val id: Long, val name: String, val artist: String, val count: Int, val trackId: Long)
data class ArtistItem(val name: String, val albumCount: Int, val trackCount: Int)
data class FolderItem(val path: String, val name: String, val count: Int)
data class Detail(val ctx: String, val title: String, val subtitle: String)

sealed interface LyricsState {
    data object Loading : LyricsState
    data object None : LyricsState
    data object Offline : LyricsState
    data class Plain(val text: String) : LyricsState
    data class Lines(val lines: List<LrcLine>) : LyricsState
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val musicApp = app as MusicApp
    val repo = musicApp.repo
    private val dao = repo.dao
    val conn = musicApp.connection
    val eq = musicApp.eq
    private val prefs = musicApp.prefs
    private val collator: Collator = Collator.getInstance(Locale.getDefault())

    // ---- UI durumu ----
    var showPlayer by mutableStateOf(false)
    var showEq by mutableStateOf(false)
    var detail by mutableStateOf<Detail?>(null)
    var addToPlaylistTarget by mutableStateOf<String?>(null)
    var showSettings by mutableStateOf(false)
    var showCast by mutableStateOf(false)
    private var exiting = false
    val cast get() = musicApp.cast
    val bt get() = musicApp.bt

    // ---- Taranacak klasörler ----
    /** null = henüz yüklenmedi (boş ekran gösterme). */
    val scanFolders: StateFlow<List<ScanFolder>?> = prefs.folderUris
        .map { set -> set.map { scanFolderOf(it) }.sortedBy { it.label.lowercase() } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val includeSub: StateFlow<Boolean> = prefs.includeSub.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    // ---- Sekme görünürlüğü ----
    val showAlbumsTab: StateFlow<Boolean> = prefs.tabAlbums.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val showArtistsTab: StateFlow<Boolean> = prefs.tabArtists.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val showFoldersTab: StateFlow<Boolean> = prefs.tabFolders.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    // ---- Ayarlar ----
    val theme: StateFlow<String> = prefs.theme.stateIn(viewModelScope, SharingStarted.Eagerly, "system")
    val sortKey: StateFlow<String> = prefs.sort.stateIn(viewModelScope, SharingStarted.Eagerly, "name")
    val sortAsc: StateFlow<Boolean> = prefs.sortAsc.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val query = MutableStateFlow("")
    val songFilter = MutableStateFlow("all") // all | fav | pl:<id>

    // ---- Veri ----
    val allTracks: StateFlow<List<TrackEntity>> =
        dao.observeTracks().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val favorites: StateFlow<Set<String>> =
        dao.observeFavoritePaths().map { it.toSet() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val playlists: StateFlow<List<PlaylistEntity>> =
        dao.observePlaylists().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val syncing: StateFlow<Boolean> = repo.syncing

    private val baseSongs = songFilter.flatMapLatest { f ->
        when {
            f == "fav" -> combine(allTracks, favorites) { t, fv -> t.filter { it.path in fv } }
            f.startsWith("pl:") -> dao.observePlaylistTracks(f.removePrefix("pl:").toLongOrNull() ?: -1L)
            else -> allTracks
        }
    }

    val songs: StateFlow<List<TrackEntity>> =
        combine(baseSongs, query, sortKey, sortAsc) { list, q, key, asc ->
            sortTracks(filterTracks(list, q), key, asc)
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val albums: StateFlow<List<AlbumItem>> = combine(allTracks, query) { list, q ->
        list.groupBy { it.albumId }.values.map { l ->
            val f = l.first()
            AlbumItem(f.albumId, f.album, f.artist, l.size, f.id)
        }.filter { q.isBlank() || it.name.contains(q, true) || it.artist.contains(q, true) }
            .sortedWith { a, b -> collator.compare(a.name, b.name) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val artists: StateFlow<List<ArtistItem>> = combine(allTracks, query) { list, q ->
        list.groupBy { it.artist }.map { (name, l) ->
            ArtistItem(name, l.map { it.albumId }.distinct().size, l.size)
        }.filter { q.isBlank() || it.name.contains(q, true) }
            .sortedWith { a, b -> collator.compare(a.name, b.name) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val folders: StateFlow<List<FolderItem>> = combine(allTracks, query) { list, q ->
        list.groupBy { it.folder }.map { (path, l) ->
            FolderItem(path, path.substringAfterLast('/').ifBlank { "/" }, l.size)
        }.filter { q.isBlank() || it.name.contains(q, true) || it.path.contains(q, true) }
            .sortedWith { a, b -> collator.compare(a.name, b.name) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val detailTracks: StateFlow<List<TrackEntity>> = snapshotFlow { detail }
        .flatMapLatest { d ->
            if (d == null) flowOf(emptyList())
            else allTracks.map { Repository.byContext(it, d.ctx) ?: emptyList() }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ---- Şarkı sözü & codec etiketi ----
    private val lyricsReload = MutableStateFlow(0)
    private val lyricsVisible = MutableStateFlow(false)
    private val lyricsRepo = LyricsRepository(app)
    private var retryRequested = false
    val lyrics = MutableStateFlow<LyricsState>(LyricsState.None)
    val codec = MutableStateFlow("")

    init {
        conn.connect()
        // Kütüphane değiştikçe (klasör ekleme/çıkarma, yenileme) çalma sırasını seçili klasörlerle sınırla
        viewModelScope.launch {
            dao.observeTracks().map { l -> l.map { it.path }.toSet() }
                .distinctUntilChanged()
                .collectLatest { allowed -> conn.pruneQueue(allowed) }
        }
        viewModelScope.launch {
            val items = conn.ui.map { it.item }.distinctUntilChanged { a, b ->
                a?.mediaId == b?.mediaId && a?.currentTitle() == b?.currentTitle() &&
                    a?.currentArtist() == b?.currentArtist()
            }
            var shown: Pair<String?, Int>? = null
            combine(items, lyricsReload, lyricsVisible) { item, reload, visible -> Triple(item, reload, visible) }
                .collectLatest { (item, reload, visible) ->
                    loadLyrics(item, reload, visible, shown)
                    shown = item?.mediaId to reload
                }
        }
        viewModelScope.launch {
            conn.ui.map { it.item }.distinctUntilChanged { a, b -> a?.mediaId == b?.mediaId }
                .collectLatest { item ->
                    codec.value = ""
                    val extUri = item?.extraExternalUri
                    if (item != null && (item.extraTrackId > 0 || extUri != null)) {
                        codec.value = CodecInfo.label(
                            getApplication<Application>(), item.extraTrackId,
                            item.extraPath ?: item.extraDisplayName ?: "",
                            item.extraMime, item.extraSize, item.mediaMetadata.durationMs ?: 0L,
                            uri = extUri?.let { Uri.parse(it) }
                        )
                    }
                }
        }
    }

    /**
     * Dışarıdan (dosya yöneticisi vb.) açılan tek seferlik ses dosyasını çalar.
     * Kütüphaneye, veritabanına veya klasör ayarlarına dokunmaz.
     */
    fun playExternal(uri: Uri) {
        viewModelScope.launch {
            val item = ExternalAudio.buildItem(getApplication<Application>(), uri)
            conn.playQueue(listOf(item), 0)
            showPlayer = true
        }
    }

    /** Oynatmayı ve medya servisini tamamen kapatır, ardından uygulamayı görev listesinden kaldırır. */
    fun exitApp(activity: android.app.Activity) {
        if (exiting) return
        exiting = true
        viewModelScope.launch {
            cast.shutdown() // TV/DLNA yayını durdurulana kadar (en çok 2 sn) beklenir
            bt.clear()
            conn.exitPlayback()
            activity.finishAndRemoveTask()
        }
    }

    /**
     * Yerel kaynaklar her parçada okunur; ağa yalnızca söz görünümü açıkken çıkılır.
     * [shown] bir önceki (parça, yenileme) çiftidir: aynıysa ekrandaki söz korunur.
     */
    private suspend fun loadLyrics(item: MediaItem?, reload: Int, visible: Boolean, shown: Pair<String?, Int>?) {
        if (item == null) {
            lyrics.value = LyricsState.None
            return
        }
        val same = shown == (item.mediaId to reload)
        if (same && (lyrics.value is LyricsState.Lines || lyrics.value is LyricsState.Plain)) return
        if (!same) lyrics.value = LyricsState.Loading

        val q = LyricsQuery(
            path = item.extraPath,
            uri = item.extraExternalUri?.let { Uri.parse(it) }
                ?: item.extraTrackId.takeIf { it > 0 }?.let {
                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it)
                },
            title = item.currentTitle(),
            artist = item.currentArtist(),
            durationMs = item.mediaMetadata.durationMs ?: 0L,
            fileName = item.extraDisplayName
        )
        if (retryRequested) {
            retryRequested = false
            lyricsRepo.forgetMiss(q)
        }
        var result = lyricsRepo.local(q) ?: lyricsRepo.cached(q)
        if (result == null && visible) {
            lyrics.value = LyricsState.Loading
            // Parça değişirse bekleme iptal edilir; istek arka planda bitip önbelleğe yazar
            val artists = dao.observeTracks().first().map { it.artist }.distinct()
            result = viewModelScope.async(Dispatchers.IO) { lyricsRepo.online(q.copy(knownArtists = artists)) }.await()
        }
        lyrics.value = when (result) {
            is Lyrics.Synced -> LyricsState.Lines(result.lines)
            is Lyrics.Plain -> LyricsState.Plain(result.text)
            Lyrics.Offline -> LyricsState.Offline
            else -> LyricsState.None
        }
    }

    fun setLyricsVisible(visible: Boolean) {
        lyricsVisible.value = visible
    }

    fun retryLyrics() {
        retryRequested = true
        lyrics.value = LyricsState.Loading
        lyricsReload.value = lyricsReload.value + 1
    }

    // ---- Etiketleri düzenle ----

    private val tagEditor = TagEditor(app)
    val tagUi = MutableStateFlow(TagUi())
    val tagLaunch = MutableSharedFlow<TagLaunch>(extraBufferCapacity = 1)
    private var pendingEdit: TagFields? = null

    private fun toast(text: String) = Toast.makeText(musicApp, text, Toast.LENGTH_LONG).show()

    fun openTagEditor() {
        val item = conn.ui.value.item ?: return
        val id = item.extraTrackId
        if (item.isExternal || id <= 0) {
            toast("Dışarıdan açılan dosyaların etiketleri düzenlenemez.")
            return
        }
        if (cast.state.value.connected != null) {
            toast("Ağ yayını sırasında etiket düzenlenemez. Önce yayını durdurun.")
            return
        }
        tagUi.value = TagUi(open = true, loading = true)
        viewModelScope.launch {
            val track = dao.track(id)
            if (track == null) {
                tagUi.value = TagUi()
                toast("Parça kütüphanede bulunamadı.")
                return@launch
            }
            val ext = File(track.path).extension
            val supported = tagEditor.canWriteTags(ext)
            val read = withContext(Dispatchers.IO) { tagEditor.read(Items.trackUri(id), ext) }
            val initial = (read ?: TagFields()).let {
                // Etikette başlık yoksa görünen ad (dosya adı) gösterilir
                it.copy(
                    title = it.title.ifBlank { track.title },
                    artist = if (read == null) track.artist.takeUnless { a -> a == "Bilinmeyen sanatçı" }.orEmpty() else it.artist,
                    album = if (read == null) track.album.takeUnless { a -> a == "Bilinmeyen albüm" }.orEmpty() else it.album,
                    trackNo = if (read == null) track.trackNo.takeIf { n -> n > 0 }?.toString().orEmpty() else it.trackNo
                )
            }
            tagUi.value = TagUi(
                open = true, track = track, initial = initial, ext = ext,
                canWriteTags = supported && read != null,
                notice = when {
                    !supported -> ".$ext biçiminde etiket yazılamaz; yalnızca dosya adı başlığa göre değiştirilir."
                    read == null -> "Dosyadaki etiketler okunamadı; yalnızca dosya adı başlığa göre değiştirilir."
                    else -> null
                }
            )
        }
    }

    fun closeTagEditor() {
        if (tagUi.value.saving) return
        tagUi.value = TagUi()
    }

    fun saveTags(edited: TagFields) {
        val st = tagUi.value
        if (st.track == null || st.saving) return
        val e = edited.copy(
            title = edited.title.trim(), artist = edited.artist.trim(), album = edited.album.trim(),
            albumArtist = edited.albumArtist.trim(), year = edited.year.trim(), trackNo = edited.trackNo.trim(),
            genre = edited.genre.trim(), lyrics = edited.lyrics.trim(), comment = edited.comment.trim()
        )
        val problem = when {
            e.title.isBlank() -> "Başlık boş olamaz."
            e.year.isNotEmpty() && !Regex("\\d{4}(-\\d{2}(-\\d{2})?)?").matches(e.year) -> "Yıl 2024 ya da 2024-05-17 biçiminde olmalı."
            e.trackNo.isNotEmpty() && !Regex("\\d{1,4}").matches(e.trackNo) -> "Şarkı numarası yalnızca rakam olmalı."
            else -> null
        }
        if (problem != null) {
            tagUi.value = st.copy(error = problem)
            return
        }
        // MP3'te değişiklik olmasa da "Kaydet" etiketleri UTF-16 ile yeniden yazar (bozuk görünen Türkçe karakterleri onarır)
        if (e == st.initial && !(st.canWriteTags && st.ext.equals("mp3", ignoreCase = true))) {
            closeTagEditor()
            return
        }
        pendingEdit = if (st.canWriteTags) e else st.initial.copy(title = e.title)
        tagUi.value = st.copy(saving = true, error = null)
        viewModelScope.launch {
            val track = st.track
            try {
                when (val a = withContext(Dispatchers.IO) { tagEditor.access(Items.trackUri(track.id)) }) {
                    Access.Granted -> doSaveTags()
                    is Access.NeedsIntent -> tagLaunch.tryEmit(TagLaunch.Intent(a.sender))
                    is Access.NeedsPermission -> tagLaunch.tryEmit(TagLaunch.Permission(a.permission))
                }
            } catch (ex: Exception) {
                tagUi.update { it.copy(saving = false, error = "Yazma erişimi alınamadı: ${ex.message}") }
            }
        }
    }

    /** Sistem izin / onay penceresinin sonucu. */
    fun onTagAccessResult(granted: Boolean) {
        if (!granted) {
            tagUi.update { it.copy(saving = false, error = "Dosyayı değiştirme izni verilmedi.") }
            return
        }
        viewModelScope.launch { doSaveTags() }
    }

    private suspend fun doSaveTags() {
        val st = tagUi.value
        val track = st.track ?: return
        val edited = pendingEdit ?: return
        val uri = Items.trackUri(track.id)
        // Dosyanın üzerine yazılırken oynatıcı onu okumasın
        val snap = conn.releaseTrack(track.id)
        var current = track
        var error: String? = null
        var note: String? = null
        var wrote = false
        try {
            val res = withContext(Dispatchers.IO) { tagEditor.apply(track, uri, edited, st.initial) }
            wrote = res.tagsWritten
            val file = File(res.newPath)
            current = track.copy(
                title = if (res.tagsWritten) edited.title else track.title,
                artist = if (res.tagsWritten) edited.artist.ifBlank { "Bilinmeyen sanatçı" } else track.artist,
                album = if (res.tagsWritten) edited.album.ifBlank { "Bilinmeyen albüm" } else track.album,
                trackNo = if (res.tagsWritten) (edited.trackNo.toIntOrNull() ?: 0) % 1000 else track.trackNo,
                path = res.newPath,
                folder = file.parent ?: track.folder,
                size = file.length().takeIf { it > 0 } ?: track.size
            )
            dao.updateTrackInfo(
                current.id, current.title, current.artist, current.album, current.trackNo,
                current.path, current.folder, current.size
            )
            if (res.newPath != track.path) {
                // Favoriler ve çalma listeleri yola göre tutulur: yeni yola taşınır
                dao.renameFavorite(track.path, res.newPath)
                dao.renamePlaylistPath(track.path, res.newPath)
            }
            note = res.note
        } catch (ex: Exception) {
            error = ex.message ?: ex.javaClass.simpleName
        } finally {
            // Hata olsa da çalma kaldığı yerden sürer
            conn.refreshTrack(current, snap)
        }
        if (error != null) {
            tagUi.update { it.copy(saving = false, error = "Kaydedilemedi: $error") }
            return
        }
        tagUi.value = TagUi()
        toast(note ?: "Etiketler kaydedildi")
        reloadLyrics() // gömülü söz değişmiş olabilir
        repo.sync()    // MediaStore'daki yeni bilgiyle kütüphane listesi tazelenir
        if (wrote) {
            // MediaStore bazen dosyayı kaydın hemen ardından yeniden tarayıp eski başlığı geri yazar: bir süre sonra yeniden denetlenir
            delay(2500)
            val ok = withContext(Dispatchers.IO) { runCatching { tagEditor.syncMediaStore(uri, edited) }.getOrDefault(false) }
            repo.sync()
            if (!ok) toast("Dosyadaki etiket güncellendi, ancak Android'in medya veritabanı listedeki başlığı değiştirmedi.")
        }
    }

    fun reloadLyrics() {
        lyricsReload.value = lyricsReload.value + 1
    }

    private fun filterTracks(list: List<TrackEntity>, q: String): List<TrackEntity> =
        if (q.isBlank()) list else list.filter {
            it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true)
        }

    private fun sortTracks(list: List<TrackEntity>, key: String, asc: Boolean): List<TrackEntity> {
        val cmp: Comparator<TrackEntity> = when (key) {
            "date" -> compareBy { it.dateAdded }
            "duration" -> compareBy { it.durationMs }
            else -> Comparator { a, b -> collator.compare(a.title, b.title) }
        }
        return list.sortedWith(if (asc) cmp else cmp.reversed())
    }

    // ---- Eylemler ----
    fun sync() {
        viewModelScope.launch { repo.sync() }
    }

    fun setSort(key: String) {
        val asc = if (key == sortKey.value) !sortAsc.value else true
        viewModelScope.launch { prefs.setSort(key, asc) }
    }

    /** Seçilen klasörü kalıcı izinle kaydeder. Başarılıysa true döner. */
    fun addFolder(uri: Uri): Boolean {
        val app = getApplication<Application>()
        if (treeUriToPath(uri) == null) {
            Toast.makeText(app, "Bu konum desteklenmiyor. Dahili depolama veya SD kart içinden bir klasör seçin.", Toast.LENGTH_LONG).show()
            return false
        }
        runCatching {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        viewModelScope.launch {
            prefs.addFolder(uri.toString())
            repo.sync()
        }
        return true
    }

    fun removeFolder(f: ScanFolder) {
        val app = getApplication<Application>()
        runCatching {
            app.contentResolver.releasePersistableUriPermission(
                Uri.parse(f.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        viewModelScope.launch {
            prefs.removeFolder(f.uri)
            repo.sync()
        }
    }

    fun setIncludeSub(value: Boolean) {
        viewModelScope.launch {
            prefs.setIncludeSub(value)
            repo.sync()
        }
    }

    fun setTabVisible(which: String, visible: Boolean) {
        viewModelScope.launch { prefs.setTabVisible(which, visible) }
    }

    fun setTheme(mode: String) {
        viewModelScope.launch { prefs.setTheme(mode) }
    }

    fun playFrom(list: List<TrackEntity>, index: Int, ctx: String = "songs") {
        viewModelScope.launch {
            val items = withContext(Dispatchers.Default) { list.map { it.toMediaItem(ctx) } }
            conn.playQueue(items, index)
        }
    }

    fun shuffleAll(list: List<TrackEntity>, ctx: String = "songs") {
        if (list.isEmpty()) return
        viewModelScope.launch {
            val items = withContext(Dispatchers.Default) { list.map { it.toMediaItem(ctx) } }
            conn.playQueue(items, Random.nextInt(items.size), shuffle = true)
        }
    }

    fun playNext(t: TrackEntity) = conn.addNext(t.toMediaItem("songs"))
    fun addToQueue(t: TrackEntity) = conn.addToQueue(t.toMediaItem("songs"))

    fun toggleFavorite(path: String?) {
        if (path == null) return
        viewModelScope.launch {
            if (path in favorites.value) dao.removeFavorite(path) else dao.addFavorite(FavoriteEntity(path))
        }
    }

    fun createPlaylist(name: String, thenAdd: String?) {
        val n = name.trim()
        if (n.isEmpty()) return
        viewModelScope.launch {
            val id = dao.insertPlaylist(PlaylistEntity(name = n))
            if (thenAdd != null) addToPlaylist(id, thenAdd)
        }
    }

    fun addToPlaylist(playlistId: Long, path: String) {
        viewModelScope.launch {
            dao.insertPlaylistTrack(
                com.sade.muzik.data.PlaylistTrackEntity(playlistId, path, dao.nextPosition(playlistId))
            )
        }
    }

    fun removeFromPlaylist(playlistId: Long, path: String) {
        viewModelScope.launch { dao.removeFromPlaylist(playlistId, path) }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch {
            dao.deletePlaylist(id)
            if (songFilter.value == "pl:$id") songFilter.value = "all"
        }
    }
}

fun MediaItem.currentTitle(): String = mediaMetadata.title?.toString() ?: ""
fun MediaItem.currentArtist(): String = mediaMetadata.artist?.toString() ?: ""

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val m = s / 60
    val h = m / 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m % 60, s % 60)
    else String.format(Locale.US, "%d:%02d", m, s % 60)
}
