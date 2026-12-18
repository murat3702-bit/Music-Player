package com.sade.muzik.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import android.content.Context
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tracks", indices = [Index("path"), Index("albumId")])
data class TrackEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val dateAdded: Long,
    val path: String,
    val folder: String,
    val mime: String,
    val size: Long,
    val trackNo: Int
)

/** Favoriler yola (path) göre tutulur: MediaStore ID'leri değişse bile kaybolmaz. */
@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val path: String)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

@Entity(tableName = "playlist_tracks", primaryKeys = ["playlistId", "path"])
data class PlaylistTrackEntity(
    val playlistId: Long,
    val path: String,
    val position: Int
)

@Dao
abstract class MusicDao {
    @Query("SELECT * FROM tracks")
    abstract fun observeTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks")
    abstract suspend fun allTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :id")
    abstract suspend fun track(id: Long): TrackEntity?

    @Query(
        "UPDATE tracks SET title = :title, artist = :artist, album = :album, trackNo = :trackNo, " +
            "path = :path, folder = :folder, size = :size WHERE id = :id"
    )
    abstract suspend fun updateTrackInfo(
        id: Long, title: String, artist: String, album: String, trackNo: Int,
        path: String, folder: String, size: Long
    )

    // Dosya yeniden adlandırılınca yola bağlı kayıtlar da taşınır
    @Query("UPDATE OR REPLACE favorites SET path = :newPath WHERE path = :oldPath")
    abstract suspend fun renameFavorite(oldPath: String, newPath: String)

    @Query("UPDATE OR REPLACE playlist_tracks SET path = :newPath WHERE path = :oldPath")
    abstract suspend fun renamePlaylistPath(oldPath: String, newPath: String)

    @Query("SELECT id FROM tracks WHERE albumId = :albumId LIMIT 1")
    abstract suspend fun firstTrackIdOfAlbum(albumId: Long): Long?

    @Query("DELETE FROM tracks")
    abstract suspend fun clearTracks()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertTracks(list: List<TrackEntity>)

    @Transaction
    open suspend fun replaceTracks(list: List<TrackEntity>) {
        clearTracks()
        insertTracks(list)
    }

    // Favoriler
    @Query("SELECT path FROM favorites")
    abstract fun observeFavoritePaths(): Flow<List<String>>

    @Query("SELECT path FROM favorites")
    abstract suspend fun favoritePaths(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun addFavorite(f: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE path = :path")
    abstract suspend fun removeFavorite(path: String)

    // Çalma listeleri
    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    abstract fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    abstract suspend fun playlists(): List<PlaylistEntity>

    @Insert
    abstract suspend fun insertPlaylist(p: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertPlaylistTrack(e: PlaylistTrackEntity)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :id")
    abstract suspend fun nextPosition(id: Long): Int

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id AND path = :path")
    abstract suspend fun removeFromPlaylist(id: Long, path: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id")
    abstract suspend fun clearPlaylistTracks(id: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    abstract suspend fun deletePlaylistRow(id: Long)

    @Transaction
    open suspend fun deletePlaylist(id: Long) {
        clearPlaylistTracks(id)
        deletePlaylistRow(id)
    }

    @Query(
        "SELECT t.* FROM tracks t INNER JOIN playlist_tracks p ON t.path = p.path " +
            "WHERE p.playlistId = :id ORDER BY p.position"
    )
    abstract fun observePlaylistTracks(id: Long): Flow<List<TrackEntity>>

    @Query(
        "SELECT t.* FROM tracks t INNER JOIN playlist_tracks p ON t.path = p.path " +
            "WHERE p.playlistId = :id ORDER BY p.position"
    )
    abstract suspend fun playlistTracks(id: Long): List<TrackEntity>
}

@Database(
    entities = [TrackEntity::class, FavoriteEntity::class, PlaylistEntity::class, PlaylistTrackEntity::class],
    version = 1,
    exportSchema = false
)
abstract class MusicDb : RoomDatabase() {
    abstract fun dao(): MusicDao

    companion object {
        fun build(ctx: Context): MusicDb =
            Room.databaseBuilder(ctx.applicationContext, MusicDb::class.java, "music.db").build()
    }
}
