package com.mb.music.app.audio

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.ListenableFuture
import com.mb.music.app.MusicApp
import com.mb.music.app.data.Items
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.withContext

object ArtLoader {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun load(
        ctx: Context, trackId: Long, albumId: Long, size: Int = 512, externalUri: String? = null
    ): Bitmap? =
        withContext(Dispatchers.IO) {
            // Harici dosyada kaynak doğrudan verilen URI'dir; kütüphane parçasında MediaStore URI'si
            val srcUri: Uri? = externalUri?.let { Uri.parse(it) }
                ?: if (trackId > 0) Items.trackUri(trackId) else null
            val key = (when {
                externalUri != null -> "x$externalUri"
                albumId > 0 -> "a$albumId"
                else -> "t$trackId"
            }) + "-$size"
            cache.get(key)?.let { return@withContext it }
            var bmp: Bitmap? = null

            if (srcUri != null && Build.VERSION.SDK_INT >= 29) {
                bmp = try {
                    ctx.contentResolver.loadThumbnail(srcUri, Size(size, size), null)
                } catch (e: Throwable) {
                    null
                }
            }
            if (bmp == null && srcUri != null) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(ctx, srcUri)
                    val data = r.embeddedPicture
                    if (data != null) bmp = decodeScaled(data, size)
                } catch (e: Throwable) {
                    // yoksay
                } finally {
                    runCatching { r.release() }
                }
            }
            if (bmp == null && albumId > 0) {
                bmp = try {
                    ctx.contentResolver.openInputStream(Items.albumArt(albumId))?.use {
                        BitmapFactory.decodeStream(it)
                    }
                } catch (e: Throwable) {
                    null
                }
            }
            val result = bmp?.let { b ->
                if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
            }
            if (result != null) cache.put(key, result)
            result
        }

    private fun decodeScaled(data: ByteArray, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(data, 0, data.size, opts)
    }
}

/** Bildirim / kilit ekranı için kapak yükleyici. */
@UnstableApi
class ArtBitmapLoader(private val ctx: Context) : BitmapLoader {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun supportsMimeType(mimeType: String): Boolean = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = scope.future {
        BitmapFactory.decodeByteArray(data, 0, data.size) ?: error("decode edilemedi")
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = scope.future {
        val albumId = runCatching { ContentUris.parseId(uri) }.getOrDefault(-1L)
        val repo = (ctx.applicationContext as MusicApp).repo
        val trackId = repo.dao.firstTrackIdOfAlbum(albumId) ?: -1L
        ArtLoader.load(ctx, trackId, albumId, 512) ?: error("kapak yok")
    }

    /**
     * Kilit ekranı / bildirim kartı için bilerek kapak üretilmez (null): oturum metadata'sında
     * görsel olmayınca sistem kartı kapaksız, tam genişlikli metin düzeniyle çizer.
     * Uygulama içi kapaklar ArtLoader ile doğrudan arayüzde yüklenir.
     */
    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? = null
}
