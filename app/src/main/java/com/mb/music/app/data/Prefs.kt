package com.mb.music.app.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

object PrefKeys {
    val THEME = stringPreferencesKey("theme")
    val SORT = stringPreferencesKey("sort")
    val SORT_ASC = booleanPreferencesKey("sort_asc")
    val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
    val EQ_PRESET = stringPreferencesKey("eq_preset")
    val EQ_LEVELS = stringPreferencesKey("eq_levels")
    val EQ_BASS = intPreferencesKey("eq_bass")
    val EQ_VIRT = intPreferencesKey("eq_virt")
    val BALANCE = floatPreferencesKey("balance")
    val APP_VOLUME = floatPreferencesKey("app_volume")
    val LOUDNESS_EQ = booleanPreferencesKey("loudness_eq")

    // Taranacak klasörler (SAF ağaç URI'leri)
    val SCAN_FOLDERS = stringSetPreferencesKey("scan_folders")
    val SCAN_SUBFOLDERS = booleanPreferencesKey("scan_subfolders")

    // Sekme görünürlüğü
    val TAB_ALBUMS = booleanPreferencesKey("tab_albums")
    val TAB_ARTISTS = booleanPreferencesKey("tab_artists")
    val TAB_FOLDERS = booleanPreferencesKey("tab_folders")
}

/** Kullanıcının seçtiği tek bir klasör. [path] çözümlenemezse null (desteklenmeyen konum). */
data class ScanFolder(val uri: String, val path: String?, val label: String)

/**
 * ACTION_OPEN_DOCUMENT_TREE ile gelen dahili depolama / SD kart ağaç URI'sini dosya yoluna çevirir.
 * Yalnızca ExternalStorageProvider desteklenir; bulut vb. sağlayıcılar için null döner.
 */
fun treeUriToPath(uri: Uri): String? {
    if (uri.authority != "com.android.externalstorage.documents") return null
    val docId = try {
        DocumentsContract.getTreeDocumentId(uri)
    } catch (e: Exception) {
        return null
    }
    val parts = docId.split(":", limit = 2)
    val volume = parts[0]
    val rel = parts.getOrElse(1) { "" }.trim('/')
    val base = when {
        volume.equals("primary", ignoreCase = true) -> Environment.getExternalStorageDirectory().absolutePath
        volume.isBlank() || volume == "home" || volume == "raw" -> return null
        else -> "/storage/$volume"
    }
    return if (rel.isEmpty()) base else "$base/$rel"
}

fun scanFolderOf(uriString: String): ScanFolder {
    val path = treeUriToPath(Uri.parse(uriString))
    val label = path?.let { p ->
        val internal = Environment.getExternalStorageDirectory().absolutePath
        if (p == internal) "Dahili depolama" else p.removePrefix("$internal/")
    } ?: Uri.decode(uriString.substringAfterLast("/tree/"))
    return ScanFolder(uriString, path, label)
}

class Prefs(private val ctx: Context) {
    val theme: Flow<String> = ctx.dataStore.data.map { it[PrefKeys.THEME] ?: "system" }
    val sort: Flow<String> = ctx.dataStore.data.map { it[PrefKeys.SORT] ?: "name" }
    val sortAsc: Flow<Boolean> = ctx.dataStore.data.map { it[PrefKeys.SORT_ASC] ?: true }

    val folderUris: Flow<Set<String>> = ctx.dataStore.data.map { it[PrefKeys.SCAN_FOLDERS] ?: emptySet() }
    val includeSub: Flow<Boolean> = ctx.dataStore.data.map { it[PrefKeys.SCAN_SUBFOLDERS] ?: true }

    val tabAlbums: Flow<Boolean> = ctx.dataStore.data.map { it[PrefKeys.TAB_ALBUMS] ?: true }
    val tabArtists: Flow<Boolean> = ctx.dataStore.data.map { it[PrefKeys.TAB_ARTISTS] ?: true }
    val tabFolders: Flow<Boolean> = ctx.dataStore.data.map { it[PrefKeys.TAB_FOLDERS] ?: true }

    suspend fun setTheme(value: String) {
        ctx.dataStore.edit { it[PrefKeys.THEME] = value }
    }

    suspend fun setSort(key: String, asc: Boolean) {
        ctx.dataStore.edit {
            it[PrefKeys.SORT] = key
            it[PrefKeys.SORT_ASC] = asc
        }
    }

    suspend fun addFolder(uri: String) {
        ctx.dataStore.edit { it[PrefKeys.SCAN_FOLDERS] = (it[PrefKeys.SCAN_FOLDERS] ?: emptySet()) + uri }
    }

    suspend fun removeFolder(uri: String) {
        ctx.dataStore.edit { it[PrefKeys.SCAN_FOLDERS] = (it[PrefKeys.SCAN_FOLDERS] ?: emptySet()) - uri }
    }

    suspend fun setIncludeSub(value: Boolean) {
        ctx.dataStore.edit { it[PrefKeys.SCAN_SUBFOLDERS] = value }
    }

    /** which: "albums" | "artists" | "folders" */
    suspend fun setTabVisible(which: String, visible: Boolean) {
        val key = when (which) {
            "albums" -> PrefKeys.TAB_ALBUMS
            "artists" -> PrefKeys.TAB_ARTISTS
            else -> PrefKeys.TAB_FOLDERS
        }
        ctx.dataStore.edit { it[key] = visible }
    }
}
