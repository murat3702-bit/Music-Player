package com.mb.music.app.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Dosya yöneticisi / başka uygulamalardan ACTION_VIEW ile gelen tek seferlik ses dosyaları.
 * Bu öğeler kütüphaneye (Room) ve klasör ayarlarına hiçbir zaman eklenmez; yalnızca çalma sırasına girer.
 */
object ExternalAudio {
    const val ID_PREFIX = "x|"

    fun isViewIntent(intent: Intent?): Boolean =
        intent != null && intent.action == Intent.ACTION_VIEW && intent.data != null

    /** Intent'ten çalınacak URI'yi döndürür. Tek seferlik işlenmesi için action temizlenir. */
    fun consume(intent: Intent?): Uri? {
        if (!isViewIntent(intent)) return null
        if (intent!!.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        val uri = intent.data
        intent.action = null
        return uri
    }

    /** URI'den gerçek dosya yolunu (varsa) bulur; .lrc aramak için kullanılır. */
    private fun resolvePath(ctx: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        if (uri.scheme != "content") return null
        try {
            if (uri.authority == "com.android.externalstorage.documents") {
                val docId = DocumentsContract.getDocumentId(uri)
                val parts = docId.split(":", limit = 2)
                if (parts.size == 2) {
                    val base = if (parts[0].equals("primary", true))
                        android.os.Environment.getExternalStorageDirectory().absolutePath
                    else "/storage/${parts[0]}"
                    return "$base/${parts[1]}"
                }
            }
        } catch (e: Exception) {
            // devam
        }
        return try {
            ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun queryName(ctx: Context, uri: Uri): Pair<String?, Long> {
        if (uri.scheme == "file") {
            val f = File(uri.path ?: return null to 0L)
            return f.name to f.length()
        }
        return try {
            ctx.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = c.getColumnIndex(OpenableColumns.SIZE)
                    (if (n >= 0) c.getString(n) else null) to (if (s >= 0 && !c.isNull(s)) c.getLong(s) else 0L)
                } else null
            } ?: (null to 0L)
        } catch (e: Exception) {
            null to 0L
        }
    }

    /** Başlık, sanatçı, albüm, süre ve MIME bilgisini okuyup oynatılabilir bir MediaItem üretir. */
    suspend fun buildItem(ctx: Context, uri: Uri): MediaItem = withContext(Dispatchers.IO) {
        // Mümkünse izni kalıcı yap (servis ve yeniden başlatmalar için); yoksa sessizce geç
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val (displayName, size) = queryName(ctx, uri)
        val fileName = displayName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Ses dosyası"
        val path = resolvePath(ctx, uri)

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var durationMs = 0L
        var mime = ""
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            mime = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: ""
        } catch (e: Throwable) {
            // metadata okunamazsa dosya adı kullanılır
        } finally {
            runCatching { r.release() }
        }
        if (mime.isBlank()) mime = ctx.contentResolver.getType(uri) ?: ""

        val extras = Bundle().apply {
            putBoolean("external", true)
            putString("externalUri", uri.toString())
            putString("displayName", fileName)
            putString("path", path)
            putLong("trackId", -1L)
            putLong("albumId", -1L)
            putLong("size", size)
            putString("mime", mime)
        }
        MediaItem.Builder()
            .setMediaId("$ID_PREFIX$uri")
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title?.takeIf { it.isNotBlank() } ?: fileName.substringBeforeLast('.'))
                    .setArtist(artist?.takeIf { it.isNotBlank() } ?: "Bilinmeyen sanatçı")
                    .setAlbumTitle(album?.takeIf { it.isNotBlank() } ?: "Bilinmeyen albüm")
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setDurationMs(durationMs)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }
}
