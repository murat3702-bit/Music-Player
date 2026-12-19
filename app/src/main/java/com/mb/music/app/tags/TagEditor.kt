package com.mb.music.app.tags

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.mb.music.app.data.TrackEntity
import org.jaudiotagger.audio.AudioFile
import org.jaudiotagger.tag.id3.ID3v24Tag
import org.jaudiotagger.tag.id3.AbstractTag
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.id3.valuepair.TextEncoding
import java.io.File
import java.security.MessageDigest
import java.io.InputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import java.util.logging.Logger

/** Düzenlenebilir etiket alanları. Boş metin "alan yok" demektir. */
data class TagFields(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val year: String = "",
    val trackNo: String = "",
    val genre: String = "",
    val lyrics: String = "",
    val comment: String = ""
)

sealed interface Access {
    data object Granted : Access
    data class NeedsIntent(val sender: IntentSender) : Access
    data class NeedsPermission(val permission: String) : Access
}

data class EditResult(
    val newPath: String,
    val tagsWritten: Boolean,
    val renamed: Boolean,
    /** MediaScanner dosyayı zamanında dizinledi mi. */
    val indexed: Boolean,
    val note: String?
)

/**
 * Ses dosyası etiketlerini yazar ve dosyayı yeniden adlandırır.
 *
 * Dosya doğrudan değil, önbellekteki bir kopya üzerinde düzenlenir (yedek ayrıca tutulur); kopya doğrulanınca
 * MediaStore URI'sine geri yazılır. Böylece Android 10+ kapsamlı depolama kurallarına uyulur ve yarım kalan
 * bir yazma özgün dosyayı bozmaz.
 */
class TagEditor(private val ctx: Context) {

    init {
        // Android: java.awt gerektiren yollar kapatılır. MP3'ler ID3v2.4 + UTF-8 (kodlama baytı 3) olarak yazılır;
        // ID3v2.3 yalnızca UTF-16 destekler, bu yüzden varsayılanı yedek olarak UTF-16 bırakılır.
        TagOptionSingleton.getInstance().apply {
            setAndroid(true)
            setId3v23DefaultTextEncoding(TextEncoding.UTF_16)
            setId3v24DefaultTextEncoding(TextEncoding.UTF_8)
            setResetTextEncodingForExistingFrames(true)
        }
        // jaudiotagger her işlemde yüzlerce log satırı yazar
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    private val resolver get() = ctx.contentResolver
    private val workDir get() = File(ctx.cacheDir, "tagedit").apply { mkdirs() }

    fun canWriteTags(ext: String) = ext.lowercase(Locale.ROOT) in WRITABLE

    /** Dosyadaki mevcut etiketler; okunamazsa null. */
    fun read(uri: Uri, ext: String): TagFields? {
        if (!canWriteTags(ext)) return null
        val tmp = File(workDir.also { clean(it) }, "read.${ext.lowercase(Locale.ROOT)}")
        return try {
            copyFromUri(uri, tmp)
            val tag = AudioFileIO.read(tmp).tag ?: return TagFields()
            fun f(k: FieldKey) = runCatching { tag.getFirst(k) }.getOrNull().orEmpty()
            TagFields(
                title = f(FieldKey.TITLE), artist = f(FieldKey.ARTIST), album = f(FieldKey.ALBUM),
                albumArtist = f(FieldKey.ALBUM_ARTIST), year = f(FieldKey.YEAR), trackNo = f(FieldKey.TRACK),
                genre = f(FieldKey.GENRE), lyrics = f(FieldKey.LYRICS), comment = f(FieldKey.COMMENT)
            )
        } catch (e: Exception) {
            null
        } finally {
            clean(workDir)
        }
    }

    /** Yazma izni var mı; yoksa kullanıcıya gösterilecek izin adımı. */
    fun access(uri: Uri): Access {
        if (Build.VERSION.SDK_INT <= 28) {
            val p = Manifest.permission.WRITE_EXTERNAL_STORAGE
            return if (ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED) Access.Granted
            else Access.NeedsPermission(p)
        }
        return try {
            // Hiçbir şey yazmadan "ekleme" kipinde açıp kapatmak izni sınar
            resolver.openOutputStream(uri, "wa")?.close()
            Access.Granted
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= 30) {
                Access.NeedsIntent(MediaStore.createWriteRequest(resolver, listOf(uri)).intentSender)
            } else {
                val r = e as? RecoverableSecurityException ?: throw e
                Access.NeedsIntent(r.userAction.actionIntent.intentSender)
            }
        }
    }

    /**
     * Değişen etiketleri yazar ve (başlık doluysa) dosyayı başlığa göre yeniden adlandırır.
     * Engelleyici çağrıdır. Oynatıcı bu dosyayı bırakmış olmalıdır.
     */
    fun apply(track: TrackEntity, uri: Uri, edited: TagFields, initial: TagFields): EditResult {
        val file = File(track.path)
        val ext = file.extension
        var written = false
        var note: String? = null

        // Desteklenmeyen biçimlerde (ör. .opus) yalnızca dosya adı değişir
        var indexed = true
        if ((edited != initial || ext.equals("mp3", ignoreCase = true)) && canWriteTags(ext)) {
            writeTags(uri, ext, edited, initial)
            written = true
            // Yeniden adlandırmadan ÖNCE taranır: satır hâlâ eski yoldadır ve yeni etiketi bu taramayla okur
            indexed = scan(track.path)
        }

        var path = track.path
        var renamed = false
        val target = FileNames.fileName(edited.title, ext)
        if (target != null && target != file.name) {
            val unique = FileNames.unique(target) { name ->
                // Aynı dosyanın kendisi (yalnızca harf boyu farkı) çakışma sayılmaz
                File(file.parentFile, name).exists() && !name.equals(file.name, ignoreCase = true)
            }
            if (unique != file.name) {
                try {
                    path = rename(uri, file, unique)
                    renamed = path != track.path
                } catch (e: Exception) {
                    // Etiketler zaten yazıldı: hatayı gizlemeden, yazılanı kaybetmeden bildir
                    note = (note?.plus(" ") ?: "") + "Dosya adı değiştirilemedi: ${e.message}"
                }
            }
        }
        if (renamed || !written) indexed = scan(path) && indexed
        if (!indexed) note = (note?.plus(" ") ?: "") + "Medya dizini zamanında yenilenmedi."
        return EditResult(path, written, renamed, indexed, note)
    }

    // ------------------------------------------------------------- etiket yazma

    private fun writeTags(uri: Uri, ext: String, edited: TagFields, initial: TagFields) {
        val e = ext.lowercase(Locale.ROOT)
        val dir = workDir.also { clean(it) }
        val backup = File(dir, "backup.$e")
        val work = File(dir, "work.$e")
        try {
            copyFromUri(uri, backup)
            backup.copyTo(work, overwrite = true)
            editFile(work, e, edited, initial)
            verifyWork(work, e, edited)
            try {
                val out = resolver.openOutputStream(uri, "wt") ?: throw IOException("Dosya yazma akışı açılamadı")
                out.use { o -> work.inputStream().use { it.copyTo(o) } }
                // Gerçekten yazıldı mı: dosya URI'sinden geri okunup düzenlenen kopyayla bayt bayt (özet) karşılaştırılır
                val written = resolver.openInputStream(uri)?.use { digest(it) } ?: throw IOException("Yazılan dosya geri okunamadı")
                if (!written.contentEquals(work.inputStream().use { digest(it) })) {
                    throw IOException("Dosyaya yazılan veri doğrulanamadı")
                }
            } catch (ex: Exception) {
                // Yazma yarıda kaldı ya da doğrulanamadı: özgün dosya yedekten geri konur, hata yukarı iletilir
                val restored = runCatching {
                    resolver.openOutputStream(uri, "wt")!!.use { o -> backup.inputStream().use { it.copyTo(o) } }
                }.isSuccess
                throw IOException(
                    "Etiket yazılamadı: ${ex.message}" + if (restored) " (özgün dosya korundu)" else " (özgün dosya geri yüklenemedi!)", ex
                )
            }
        } finally {
            clean(dir)
        }
    }

    private fun editFile(file: File, ext: String, edited: TagFields, initial: TagFields) {
        val audio: AudioFile = AudioFileIO.read(file)
        // MP3'te yalnızca ID3v1 varsa (Latin-1) v2'ye dönüştürülür; aksi halde Türkçe harfler bozulurdu
        val tag: Tag = if (ext == "mp3") toId3v24(audio as MP3File) else audio.getTagOrCreateAndSetDefault()

        // MP3'te dolu alanlar değişmese de yeniden yazılır: eski, yanlış kodlanmış kareler (UTF-8 / Latin-1) onarılır
        val rewrite = ext == "mp3"
        fun put(key: FieldKey, new: String, old: String) {
            if (new == old && !(rewrite && new.isNotBlank())) return
            if (new.isBlank()) tag.deleteField(key) else tag.setField(key, new)
        }
        put(FieldKey.TITLE, edited.title, initial.title)
        put(FieldKey.ARTIST, edited.artist, initial.artist)
        put(FieldKey.ALBUM, edited.album, initial.album)
        put(FieldKey.ALBUM_ARTIST, edited.albumArtist, initial.albumArtist)
        put(FieldKey.YEAR, edited.year, initial.year)
        put(FieldKey.TRACK, edited.trackNo, initial.trackNo)
        put(FieldKey.GENRE, edited.genre, initial.genre)
        put(FieldKey.LYRICS, edited.lyrics, initial.lyrics)
        put(FieldKey.COMMENT, edited.comment, initial.comment)
        audio.commit()
        if (ext == "mp3") stripId3v1(file)
    }

    /** MP3'ün etiketini ID3v2.4'e yükseltir (yoksa oluşturur); mevcut kareler korunarak dönüştürülür. */
    private fun toId3v24(mp3: MP3File): Tag {
        val current: Tag = mp3.getTagAndConvertOrCreateAndSetDefault() // yalnızca ID3v1 varsa v2'ye çevirir
        if (current is ID3v24Tag) return current
        val source = current as? AbstractTag ?: return current
        val v24 = ID3v24Tag(source)
        mp3.setTag(v24)
        return v24
    }

    /**
     * Kütüphane "yazdım" dese de dosyadaki gerçek bayt içeriği denetlenir: MP3'te ID3v2.4 başlığı ve başlık
     * karesinin UTF-8 (3) kodlaması; diğer biçimlerde başlığın geri okunabilmesi. Tutmazsa hata fırlatır.
     */
    private fun verifyWork(work: File, ext: String, edited: TagFields) {
        if (edited.title.isBlank()) return
        if (ext == "mp3") {
            val p = Id3Probe.read(work) ?: throw IOException("Yazılan dosyada ID3v2 etiketi bulunamadı")
            if (p.version != 4 || p.encoding != 3 || p.title != edited.title) {
                throw IOException("ID3v2.4/UTF-8 yazımı doğrulanamadı (sürüm 2.${p.version}, kodlama ${p.encoding})")
            }
        } else if (AudioFileIO.read(work).tag?.getFirst(FieldKey.TITLE) != edited.title) {
            throw IOException("Yazılan başlık geri okunamadı")
        }
    }

    private fun digest(input: InputStream): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return md.digest()
    }

    /** Sondaki ID3v1 bloğu (128 bayt, yalnızca Latin-1) kaldırılır: eski ve bozuk metin v2'yi gölgelemesin. */
    private fun stripId3v1(file: File) {
        RandomAccessFile(file, "rw").use { f ->
            if (f.length() < 128) return
            f.seek(f.length() - 128)
            val head = ByteArray(3)
            f.readFully(head)
            if (String(head, Charsets.ISO_8859_1) == "TAG") f.setLength(f.length() - 128)
        }
    }

    // -------------------------------------------------------- dosya adı değiştirme

    /** Dosyayı yeniden adlandırır ve kimliğini (MediaStore ID) koruyarak yeni yolu döndürür. */
    private fun rename(uri: Uri, file: File, newName: String): String {
        val dir = file.parentFile ?: return file.path
        if (Build.VERSION.SDK_INT <= 28) {
            val target = File(dir, newName)
            if (!file.renameTo(target)) error("Dosya adı değiştirilemedi")
            runCatching {
                resolver.update(uri, ContentValues().apply {
                    put(MediaStore.Audio.Media.DATA, target.path)
                    put(MediaStore.Audio.Media.DISPLAY_NAME, newName)
                }, null, null)
            }
            renameLrc(file, target)
            return target.path
        }
        // Yalnızca büyük/küçük harf farkı olan adlarda önce geçici bir ad kullanılır
        if (newName.equals(file.name, ignoreCase = true)) setDisplayName(uri, "tmp-${System.nanoTime()}-$newName")
        setDisplayName(uri, newName)
        val actual = queryPath(uri) ?: File(dir, newName).path
        renameLrc(file, File(actual))
        return actual
    }

    private fun setDisplayName(uri: Uri, name: String) {
        val n = resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, name) }, null, null)
        if (n < 1) error("Dosya adı değiştirilemedi")
    }

    /** Yanındaki .lrc dosyası varsa o da yeni adı alır; erişilemezse sessizce atlanır. */
    private fun renameLrc(old: File, new: File) {
        runCatching {
            val from = File(old.parentFile, old.nameWithoutExtension + ".lrc")
            val to = File(new.parentFile, new.nameWithoutExtension + ".lrc")
            if (from.exists() && !to.exists()) from.renameTo(to)
        }
    }

    private fun queryPath(uri: Uri): String? =
        resolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    /** MediaScannerConnection.scanFile ile dizini yeniler ve bitmesini bekler (en çok 4 sn); dizinlendiyse true. */
    private fun scan(path: String): Boolean {
        val latch = CountDownLatch(1)
        var indexed = false
        MediaScannerConnection.scanFile(ctx, arrayOf(path), null) { _, uri ->
            indexed = uri != null
            latch.countDown()
        }
        return latch.await(4, TimeUnit.SECONDS) && indexed
    }

    // ------------------------------------------------------------- yardımcılar

    private fun copyFromUri(uri: Uri, to: File) {
        resolver.openInputStream(uri)!!.use { input -> to.outputStream().use { input.copyTo(it) } }
    }

    private fun clean(dir: File) {
        dir.listFiles()?.forEach { it.delete() }
    }

    companion object {
        /** jaudiotagger'ın güvenle yazabildiği biçimler (Opus/AAC/WAV vb. desteklenmez). */
        val WRITABLE = setOf("mp3", "flac", "m4a", "mp4", "ogg", "oga", "wma")
    }
}

/** Etiket düzenleme penceresinin durumu. */
data class TagUi(
    val open: Boolean = false,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val track: TrackEntity? = null,
    /** Pencerede ilk gösterilen değerler; değişiklikler bununla karşılaştırılır. */
    val initial: TagFields = TagFields(),
    val canWriteTags: Boolean = true,
    val ext: String = "",
    val notice: String? = null,
    val error: String? = null
)

/** Kaydetmeden önce kullanıcıdan istenmesi gereken sistem adımı. */
sealed interface TagLaunch {
    data class Intent(val sender: IntentSender) : TagLaunch
    data class Permission(val name: String) : TagLaunch
}
