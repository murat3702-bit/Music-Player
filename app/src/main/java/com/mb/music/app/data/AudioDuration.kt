package com.mb.music.app.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * Süreyi doğrudan dosyanın kendisinden okur (MediaMetadataRetriever). MediaStore'un süresi 0, null ya da
 * gecikmeli geldiğinde (etiket yazımı / yeniden adlandırma sonrası) ve yazılan dosyanın bozulmadığını
 * doğrulamak için kullanılır. Okunamazsa 0 döner.
 */
object AudioDuration {
    /** Önce [uri], olmazsa [path] denenir. */
    fun read(ctx: Context, uri: Uri?, path: String?): Long {
        if (uri != null) {
            val d = fromSource { it.setDataSource(ctx, uri) }
            if (d > 0) return d
        }
        if (!path.isNullOrBlank()) return fromSource { it.setDataSource(path) }
        return 0L
    }

    private inline fun fromSource(setSource: (MediaMetadataRetriever) -> Unit): Long {
        val r = MediaMetadataRetriever()
        return try {
            setSource(r)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Throwable) {
            0L
        } finally {
            runCatching { r.release() }
        }
    }
}
