package com.mb.music.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.mb.music.app.data.Items
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** "FLAC • 24-bit • 96 kHz • 2840 kbps" gibi teknik etiketi üretir. */
object CodecInfo {
    private val cache = HashMap<String, String>()

    suspend fun label(
        ctx: Context, trackId: Long, path: String, mime: String, size: Long, durationMs: Long,
        uri: Uri? = null
    ): String = withContext(Dispatchers.IO) {
        // Harici (tek seferlik) dosyalar için doğrudan URI, kütüphane parçaları için MediaStore URI'si
        val src = uri ?: Items.trackUri(trackId)
        val cacheKey = src.toString()
        cache[cacheKey]?.let { return@withContext it }
        val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        var codecMime = mime
        var sampleRate = 0
        var bits = 0
        var bitrateKbps = 0

        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, src, null)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (!m.startsWith("audio/")) continue
                codecMime = m
                if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                if (f.containsKey(MediaFormat.KEY_BIT_RATE)) bitrateKbps = f.getInteger(MediaFormat.KEY_BIT_RATE) / 1000
                bits = when {
                    f.containsKey("bits-per-sample") -> f.getInteger("bits-per-sample")
                    f.containsKey(MediaFormat.KEY_PCM_ENCODING) -> when (f.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                        AudioFormat.ENCODING_PCM_8BIT -> 8
                        AudioFormat.ENCODING_PCM_16BIT -> 16
                        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                        AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
                        else -> 0
                    }
                    else -> 0
                }
                break
            }
        } catch (e: Throwable) {
            // MediaExtractor desteklemiyorsa uzantı ve boyuttan tahmin edilir
        } finally {
            runCatching { ex.release() }
        }

        if (bitrateKbps <= 0 && durationMs > 0 && size > 0) {
            bitrateKbps = (size * 8 / durationMs).toInt()
        }

        val lm = codecMime.lowercase(Locale.ROOT)
        val name = when {
            lm.contains("flac") || ext == "flac" -> "FLAC"
            lm.contains("alac") -> "ALAC"
            lm.contains("opus") || ext == "opus" -> "Opus"
            lm.contains("vorbis") || ext == "ogg" -> "Vorbis"
            lm == "audio/mpeg" || ext == "mp3" -> "MP3"
            lm.contains("mp4a") || lm.contains("aac") -> "AAC"
            ext == "wav" -> "WAV"
            ext == "aif" || ext == "aiff" -> "AIFF"
            ext == "wma" -> "WMA"
            ext == "ape" -> "APE"
            ext.isNotEmpty() -> ext.uppercase(Locale.ROOT)
            else -> "Ses"
        }

        val parts = ArrayList<String>()
        parts.add(name)
        if (bits > 0) parts.add("$bits-bit")
        if (sampleRate > 0) {
            val k = sampleRate / 1000.0
            parts.add((if (k % 1.0 == 0.0) "${k.toInt()}" else String.format(Locale.US, "%.1f", k)) + " kHz")
        }
        if (bitrateKbps > 0) parts.add("$bitrateKbps kbps")
        val result = parts.joinToString(" • ")
        cache[cacheKey] = result
        result
    }
}
