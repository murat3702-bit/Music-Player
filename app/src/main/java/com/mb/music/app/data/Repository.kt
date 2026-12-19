package com.mb.music.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33)
        arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    else
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

fun hasAudioPermission(ctx: Context): Boolean {
    val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE
    return ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
}

class Repository(private val app: Context, val db: MusicDb, private val prefs: Prefs) {
    val dao: MusicDao = db.dao()

    private val syncMutex = Mutex()
    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()
    private var debounceJob: Job? = null
    private var observing = false

    /**
     * Etiket düzenlemesinden sonra MediaStore henüz yetişmediyse (eski başlık/yol ya da 0 süre) kütüphaneyi
     * doğru değerlerle tutar. MediaStore satırı beklenen başlık, yol ve süreye ulaşınca kayıt silinir.
     */
    private class Pin(val track: TrackEntity, val at: Long)
    private val pins = ConcurrentHashMap<Long, Pin>()

    /**
     * Düzenlenmiş parçayı Room önbelleğine anında yazar (yeni yol, başlık, süre); kimlik değiştiyse eski satır silinir.
     * Ardından yapılacak [sync] MediaStore gecikse bile bu değerleri bozmaz.
     */
    suspend fun commitEdited(oldId: Long, updated: TrackEntity) {
        pins[updated.id] = Pin(updated, System.currentTimeMillis())
        if (oldId != updated.id) {
            pins.remove(oldId)
            dao.deleteTrack(oldId)
        }
        dao.insertTracks(listOf(updated))
    }

    /** MediaStore -> Room eşitlemesi. Favoriler/listeler ayrı tablolarda olduğundan korunur. */
    suspend fun sync() {
        if (!hasAudioPermission(app)) return
        syncMutex.withLock {
            _syncing.value = true
            try {
                val uris = prefs.folderUris.first()
                val sub = prefs.includeSub.first()
                val roots = uris.mapNotNull { treeUriToPath(Uri.parse(it)) }.distinct()
                // Klasör seçilmediyse hiçbir şey taranmaz; kütüphane boşaltılır.
                val old = if (roots.isEmpty()) emptyMap() else dao.allTracks().associateBy { it.id }
                val list = if (roots.isEmpty()) emptyList()
                else withContext(Dispatchers.IO) { queryMediaStore(roots, sub, old) }
                dao.replaceTracks(list)
            } catch (e: Exception) {
                Log.e("Repository", "sync failed", e)
            } finally {
                _syncing.value = false
            }
        }
    }

    private fun escapeLike(s: String): String =
        s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    /** Yalnızca [roots] altındaki (alt klasörler açıksa onlar dahil) ses dosyalarını döndürür. */
    private fun queryMediaStore(roots: List<String>, includeSub: Boolean, old: Map<Long, TrackEntity>): List<TrackEntity> {
        val out = ArrayList<TrackEntity>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.TRACK
        )
        // Sorgu seviyesinde sınırlama (LIKE büyük/küçük harf duyarsızdır; aşağıda tam eşleşme ile doğrulanır)
        val where = StringBuilder("${MediaStore.Audio.Media.IS_MUSIC} != 0 AND (")
        val args = ArrayList<String>()
        roots.forEachIndexed { i, r ->
            if (i > 0) where.append(" OR ")
            where.append("${MediaStore.Audio.Media.DATA} LIKE ? ESCAPE '\\'")
            args.add(escapeLike(r.trimEnd('/')) + "/%")
        }
        where.append(")")
        val normRoots = roots.map { it.trimEnd('/') }

        app.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, where.toString(), args.toTypedArray(), null
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iDate = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val iData = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val rawPath = c.getString(iData) ?: continue
                val parent = File(rawPath).parent ?: continue
                val allowed = normRoots.any { r ->
                    if (includeSub) parent == r || parent.startsWith("$r/") else parent == r
                }
                if (!allowed) continue
                val path = rawPath
                val file = File(path)
                val title = c.getString(iTitle)?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
                val artist = c.getString(iArtist).clean("Bilinmeyen sanatçı")
                val album = c.getString(iAlbum).clean("Bilinmeyen albüm")
                val size = c.getLong(iSize)
                // MediaStore süresi 0 / null / gecikmeliyse: önceki geçerli süre ya da doğrudan dosyadan (MediaMetadataRetriever)
                var duration = c.getLong(iDur)
                if (duration <= 0) {
                    val prev = old[id]
                    duration = if (prev != null && prev.path == path && prev.size == size && prev.durationMs > 0) prev.durationMs
                    else AudioDuration.read(app, Items.trackUri(id), path)
                }
                var entity = TrackEntity(
                    id = id,
                    title = title,
                    artist = artist,
                    album = album,
                    albumId = c.getLong(iAlbumId),
                    durationMs = duration,
                    dateAdded = c.getLong(iDate),
                    path = path,
                    folder = file.parent ?: "",
                    mime = c.getString(iMime) ?: "",
                    size = size,
                    trackNo = c.getInt(iTrack) % 1000
                )
                pins[id]?.let { pin ->
                    val p = pin.track
                    val stale = entity.title != p.title || entity.path != p.path
                    if (!stale && entity.durationMs > 0 || System.currentTimeMillis() - pin.at > PIN_TTL_MS) {
                        pins.remove(id) // MediaStore yetişti (ya da süre doldu)
                    } else {
                        entity = entity.copy(
                            title = p.title, artist = p.artist, album = p.album, trackNo = p.trackNo,
                            durationMs = p.durationMs.takeIf { it > 0 } ?: entity.durationMs,
                            path = p.path, folder = p.folder, size = p.size.takeIf { it > 0 } ?: entity.size
                        )
                    }
                }
                out.add(entity)
            }
        }
        return out
    }

    private fun String?.clean(fallback: String): String =
        if (this.isNullOrBlank() || this == MediaStore.UNKNOWN_STRING) fallback else this

    /** Uygulama açıkken MediaStore değişikliklerini dinler. */
    fun startObserving(scope: CoroutineScope) {
        if (observing) return
        observing = true
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                debounceJob?.cancel()
                debounceJob = scope.launch {
                    delay(3000)
                    sync()
                }
            }
        }
        app.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer
        )
    }

    // ---- Bağlama göre parça listeleri ----

    suspend fun tracksFor(ctx: String): List<TrackEntity> = withContext(Dispatchers.Default) {
        val all = dao.allTracks()
        when {
            ctx == MediaIds.FAVORITES -> {
                val fav = dao.favoritePaths().toSet()
                all.filter { it.path in fav }.sortedBy { it.title.lowercase() }
            }
            ctx.startsWith("pl:") -> {
                val id = ctx.removePrefix("pl:").toLongOrNull()
                if (id == null) emptyList() else dao.playlistTracks(id)
            }
            ctx == MediaIds.SONGS -> all.sortedBy { it.title.lowercase() }
            else -> byContext(all, ctx) ?: emptyList()
        }
    }

    // ---- Android Auto içerik ağacı ----

    suspend fun children(parent: String): List<MediaItem> = withContext(Dispatchers.Default) {
        when (parent) {
            MediaIds.ROOT -> listOf(
                Items.browsable(MediaIds.SONGS, "Şarkılar"),
                Items.browsable(MediaIds.ALBUMS, "Albümler", type = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
                Items.browsable(MediaIds.ARTISTS, "Sanatçılar", type = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
                Items.browsable(MediaIds.MORE, "Daha fazla")
            )
            MediaIds.MORE -> listOf(
                Items.browsable(MediaIds.FAVORITES, "Favoriler"),
                Items.browsable(MediaIds.FOLDERS, "Klasörler"),
                Items.browsable(MediaIds.PLAYLISTS, "Çalma listeleri", type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
            )
            MediaIds.ALBUMS -> dao.allTracks().groupBy { it.albumId }.values
                .map { l ->
                    val f = l.first()
                    Items.browsable(
                        "album:${f.albumId}", f.album, f.artist, Items.albumArt(f.albumId),
                        MediaMetadata.MEDIA_TYPE_ALBUM
                    )
                }.sortedBy { it.mediaMetadata.title.toString().lowercase() }
            MediaIds.ARTISTS -> dao.allTracks().groupBy { it.artist }.entries
                .map { (name, l) ->
                    Items.browsable(
                        "artist:${MediaIds.enc(name)}", name, "${l.size} şarkı", null,
                        MediaMetadata.MEDIA_TYPE_ARTIST
                    )
                }.sortedBy { it.mediaMetadata.title.toString().lowercase() }
            MediaIds.FOLDERS -> dao.allTracks().groupBy { it.folder }.entries
                .map { (path, l) ->
                    Items.browsable(
                        "folder:${MediaIds.enc(path)}",
                        path.substringAfterLast('/').ifBlank { "/" },
                        "${l.size} şarkı"
                    )
                }.sortedBy { it.mediaMetadata.title.toString().lowercase() }
            MediaIds.PLAYLISTS -> dao.playlists().map {
                Items.browsable("pl:${it.id}", it.name, null, null, MediaMetadata.MEDIA_TYPE_PLAYLIST)
            }
            else -> tracksFor(parent).map { it.toMediaItem(parent) }
        }
    }

    suspend fun itemFor(mediaId: String): MediaItem? {
        MediaIds.parseTrack(mediaId)?.let { (ctx, id) ->
            return dao.track(id)?.toMediaItem(ctx)
        }
        return when (mediaId) {
            MediaIds.ROOT -> Items.browsable(MediaIds.ROOT, "Müzik")
            MediaIds.SONGS -> Items.browsable(MediaIds.SONGS, "Şarkılar")
            MediaIds.ALBUMS -> Items.browsable(MediaIds.ALBUMS, "Albümler")
            MediaIds.ARTISTS -> Items.browsable(MediaIds.ARTISTS, "Sanatçılar")
            MediaIds.FOLDERS -> Items.browsable(MediaIds.FOLDERS, "Klasörler")
            MediaIds.FAVORITES -> Items.browsable(MediaIds.FAVORITES, "Favoriler")
            MediaIds.PLAYLISTS -> Items.browsable(MediaIds.PLAYLISTS, "Çalma listeleri")
            MediaIds.MORE -> Items.browsable(MediaIds.MORE, "Daha fazla")
            else -> Items.browsable(mediaId, mediaId.substringAfter(':'))
        }
    }

    /** URI'si olmayan (Android Auto'dan gelen) öğeleri tam öğelere çevirir. */
    suspend fun resolve(items: List<MediaItem>): List<MediaItem> {
        val out = ArrayList<MediaItem>(items.size)
        for (item in items) {
            if (item.localConfiguration != null) {
                out.add(item)
                continue
            }
            if (item.mediaId.startsWith(ExternalAudio.ID_PREFIX)) {
                val u = item.requestMetadata.mediaUri
                    ?: Uri.parse(item.mediaId.removePrefix(ExternalAudio.ID_PREFIX))
                out.add(item.buildUpon().setUri(u).build())
                continue
            }
            val parsed = MediaIds.parseTrack(item.mediaId)
            if (parsed != null) {
                dao.track(parsed.second)?.let { out.add(it.toMediaItem(parsed.first)) }
            }
        }
        return out
    }

    /** Tek bir parça seçildiğinde bağlamındaki tüm listeyi kuyruğa yükler. */
    suspend fun expandForPlayback(item: MediaItem): Pair<List<MediaItem>, Int>? {
        val (ctx, tid) = MediaIds.parseTrack(item.mediaId) ?: return null
        val list = tracksFor(ctx)
        val idx = list.indexOfFirst { it.id == tid }
        if (idx < 0) return null
        return withContext(Dispatchers.Default) { list.map { it.toMediaItem(ctx) } to idx }
    }

    companion object {
        private const val PIN_TTL_MS = 10 * 60 * 1000L

        /** Albüm / sanatçı / klasör bağlamları. Tanınmayan bağlam için null döner. */
        fun byContext(all: List<TrackEntity>, ctx: String): List<TrackEntity>? {
            return when {
                ctx.startsWith("album:") -> {
                    val id = ctx.removePrefix("album:").toLongOrNull() ?: return null
                    all.filter { it.albumId == id }.sortedBy { it.trackNo }
                }
                ctx.startsWith("artist:") -> {
                    val name = MediaIds.dec(ctx.removePrefix("artist:"))
                    all.filter { it.artist == name }.sortedBy { it.title.lowercase() }
                }
                ctx.startsWith("folder:") -> {
                    val path = MediaIds.dec(ctx.removePrefix("folder:"))
                    all.filter { it.folder == path }.sortedBy { it.title.lowercase() }
                }
                else -> null
            }
        }
    }
}
