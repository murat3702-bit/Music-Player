package com.mb.music.app.data

import android.content.ContentUris
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

object MediaIds {
    const val ROOT = "root"
    const val SONGS = "songs"
    const val ALBUMS = "albums"
    const val ARTISTS = "artists"
    const val FOLDERS = "folders"
    const val FAVORITES = "favorites"
    const val PLAYLISTS = "playlists"
    const val MORE = "more"

    /** Çalınabilir parça kimliği: t|<bağlam>|<trackId> */
    fun track(ctx: String, id: Long) = "t|$ctx|$id"

    fun parseTrack(mediaId: String): Pair<String, Long>? {
        if (!mediaId.startsWith("t|")) return null
        val parts = mediaId.split("|")
        if (parts.size != 3) return null
        val id = parts[2].toLongOrNull() ?: return null
        return parts[1] to id
    }

    fun enc(s: String): String = Uri.encode(s)
    fun dec(s: String): String = Uri.decode(s)
}

object Items {
    private val ART_BASE: Uri = Uri.parse("content://media/external/audio/albumart")

    fun albumArt(albumId: Long): Uri = ContentUris.withAppendedId(ART_BASE, albumId)

    fun trackUri(id: Long): Uri =
        ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    fun browsable(
        id: String,
        title: String,
        subtitle: String? = null,
        art: Uri? = null,
        type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
    ): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setArtworkUri(art)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(type)
                .build()
        )
        .build()
}

fun TrackEntity.toMediaItem(ctx: String): MediaItem {
    val extras = Bundle().apply {
        putString("path", path)
        putLong("trackId", id)
        putLong("albumId", albumId)
        putLong("size", size)
        putString("mime", mime)
    }
    return MediaItem.Builder()
        .setMediaId(MediaIds.track(ctx, id))
        .setUri(Items.trackUri(id))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkUri(Items.albumArt(albumId))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setDurationMs(durationMs)
                .setExtras(extras)
                .build()
        )
        .build()
}

/**
 * Oturuma (kilit ekranı / bildirim kartı) kapak göndermemek için artworkUri/artworkData'yı temizler.
 * Uygulama içi kapaklar extras'taki trackId/albumId'den yüklendiği için arayüz etkilenmez;
 * Android Auto gezinme ağacındaki (children) kapak simgeleri de bu fonksiyondan geçmez.
 */
fun MediaItem.withoutArtwork(): MediaItem =
    buildUpon()
        .setMediaMetadata(
            mediaMetadata.buildUpon()
                .setArtworkUri(null)
                .setArtworkData(null, null)
                .build()
        )
        .build()

val MediaItem.extraTrackId: Long get() = mediaMetadata.extras?.getLong("trackId", -1L) ?: -1L
val MediaItem.extraAlbumId: Long get() = mediaMetadata.extras?.getLong("albumId", -1L) ?: -1L
val MediaItem.extraPath: String? get() = mediaMetadata.extras?.getString("path")
val MediaItem.extraMime: String get() = mediaMetadata.extras?.getString("mime") ?: ""
val MediaItem.extraExternalUri: String? get() = mediaMetadata.extras?.getString("externalUri")
val MediaItem.extraDisplayName: String? get() = mediaMetadata.extras?.getString("displayName")
val MediaItem.isExternal: Boolean get() = mediaMetadata.extras?.getBoolean("external", false) == true
val MediaItem.extraSize: Long get() = mediaMetadata.extras?.getLong("size", 0L) ?: 0L
