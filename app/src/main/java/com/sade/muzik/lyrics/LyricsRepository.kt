package com.sade.muzik.lyrics

import android.content.Context
import android.net.Uri
import com.sade.muzik.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LyricsQuery(
    val path: String?,
    val uri: Uri?,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val fileName: String? = null,
    /** Kütüphanedeki sanatçılar: etiketsiz adlardan sanatçıyı ayırmak için (yalnızca ağ aramasında). */
    val knownArtists: List<String> = emptyList()
)

sealed interface Lyrics {
    data class Synced(val lines: List<LrcLine>) : Lyrics
    data class Plain(val text: String) : Lyrics
    data object NotFound : Lyrics
}

/**
 * Söz kaynakları, öncelik sırasıyla: yerel .lrc → gömülü etiket → önbellek → LRCLIB (lrclib.net).
 * Ağa yalnızca [online] çağrısında çıkılır.
 */
class LyricsRepository(private val ctx: Context) {
    private val cacheDir get() = File(ctx.filesDir, "lyrics").apply { mkdirs() }

    /** Yerel .lrc veya gömülü etiket; yoksa null. */
    suspend fun local(q: LyricsQuery): Lyrics? = withContext(Dispatchers.IO) {
        Lrc.load(q.path)?.let { return@withContext Lyrics.Synced(it) }
        embedded(q)?.let { fromText(it) }
    }

    private fun embedded(q: LyricsQuery): String? = runCatching {
        val file = q.path?.takeIf { !it.startsWith("content:") }?.let { File(it) }
        val stream = if (file != null && file.canRead()) {
            file.inputStream()
        } else {
            q.uri?.let { ctx.contentResolver.openInputStream(it) }
        }
        stream?.buffered()?.use { TagLyrics.read(it) }
    }.getOrNull()

    private fun fromText(text: String): Lyrics {
        val lines = Lrc.parse(text)
        return if (lines.isEmpty()) Lyrics.Plain(text) else Lyrics.Synced(lines)
    }

    /**
     * Önbellekteki sonuç; hiç aranmadıysa null. "Bulunamadı" kaydı 7 gün geçerlidir,
     * sonra yeniden aranır.
     */
    suspend fun cached(q: LyricsQuery): Lyrics? = withContext(Dispatchers.IO) {
        val base = cacheName(q)
        val lrc = File(cacheDir, "$base.lrc")
        val txt = File(cacheDir, "$base.txt")
        val none = File(cacheDir, "$base.none2")
        when {
            lrc.exists() -> fromText(lrc.readText())
            txt.exists() -> Lyrics.Plain(txt.readText())
            none.exists() && System.currentTimeMillis() - none.lastModified() < NONE_TTL_MS -> Lyrics.NotFound
            else -> null
        }
    }

    /** Ağdan arar ve sonucu önbelleğe yazar. Ağ hatası önbelleğe alınmaz. Engelleyici çağrıdır. */
    fun online(q: LyricsQuery): Lyrics = try {
        val seconds = q.durationMs / 1000
        val plan = LyricsSearch(
            q.title, q.path?.takeIf { !it.startsWith("content:") }?.let { File(it).nameWithoutExtension }
                ?: q.fileName?.substringBeforeLast('.'),
            q.artist, seconds, q.knownArtists
        )
        var best: JSONObject? = null
        // İlk kabul edilebilir sonuçta durulur
        for (query in plan.queries()) {
            val params = query.q?.let { "q=${enc(it)}" }
                ?: ("track_name=${enc(query.track!!)}" +
                    (query.artist?.let { "&artist_name=${enc(it)}" } ?: ""))
            best = pick(search(params), plan)
            if (best != null) break
        }
        store(q, best, seconds)
    } catch (e: Exception) {
        Lyrics.NotFound
    }

    private fun search(query: String): JSONArray {
        val c = URL("https://lrclib.net/api/search?$query").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "SadeMuzik/${BuildConfig.VERSION_NAME} (Android)")
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return JSONArray(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    /** En yüksek puanlı, sözü olan sonuç; eşitlikte zamanlamalı olan. */
    private fun pick(results: JSONArray, plan: LyricsSearch): JSONObject? {
        var best: JSONObject? = null
        var bestScore = -1
        for (i in 0 until results.length()) {
            val r = results.getJSONObject(i)
            if (text(r, "syncedLyrics") == null && text(r, "plainLyrics") == null) continue
            val s = plan.rank(r.optString("trackName"), r.optString("artistName"), r.optDouble("duration", 0.0).toLong())
            if (s < 0) continue
            val total = s * 2 + if (text(r, "syncedLyrics") != null) 1 else 0
            if (total > bestScore) {
                best = r
                bestScore = total
            }
        }
        return best
    }

    private fun text(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotBlank() }

    private fun store(q: LyricsQuery, r: JSONObject?, seconds: Long): Lyrics {
        val base = cacheName(q)
        var synced = r?.let { text(it, "syncedLyrics") }
        var plain = r?.let { text(it, "plainLyrics") }
        // Süre belirgin farklıysa zamanlama kayar: yalnızca düz metin gösterilir
        val found = r?.optDouble("duration", 0.0)?.toLong() ?: 0L
        if (synced != null && seconds > 0 && found > 0 && kotlin.math.abs(seconds - found) > 5) {
            if (plain == null) plain = Lrc.parse(synced!!).joinToString("\n") { it.text }
            synced = null
        }
        // Disk yazılamasa da bulunan söz gösterilir
        runCatching {
            File(cacheDir, "$base.none2").delete()
            when {
                synced != null -> File(cacheDir, "$base.lrc").writeText(synced!!)
                plain != null -> File(cacheDir, "$base.txt").writeText(plain!!)
                else -> File(cacheDir, "$base.none2").writeText("")
            }
        }
        return synced?.let { fromText(it) } ?: plain?.let { Lyrics.Plain(it) } ?: Lyrics.NotFound
    }

    /** "Yeniden dene": yalnızca "bulunamadı" kaydını siler. */
    suspend fun forgetMiss(q: LyricsQuery) = withContext(Dispatchers.IO) {
        File(cacheDir, "${cacheName(q)}.none2").delete()
        Unit
    }

    private fun cacheName(q: LyricsQuery): String {
        val key = "${TrackNames.key(q.artist)}|${TrackNames.key(q.title)}|${q.durationMs / 1000}"
        return MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private companion object {
        const val NONE_TTL_MS = 7L * 24 * 60 * 60 * 1000
    }
}
