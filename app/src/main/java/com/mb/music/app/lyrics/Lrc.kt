package com.mb.music.app.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset

data class LrcLine(val timeMs: Long, val text: String)

object Lrc {
    private val TIME = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val OFFSET = Regex("^\\[offset:\\s*([+-]?\\d+)]", RegexOption.IGNORE_CASE)

    fun parse(text: String): List<LrcLine> {
        val out = ArrayList<LrcLine>()
        var offset = 0L
        for (raw in text.lines()) {
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) continue
            
            val offsetMatch = OFFSET.find(line)
            if (offsetMatch != null) {
                offset = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }
            
            val matches = TIME.findAll(line).toList()
            if (matches.isEmpty()) continue
            val content = line.substring(matches.last().range.last + 1).trim()
            for (m in matches) {
                val mm = m.groupValues[1].toLong()
                val ss = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val ms = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                out.add(LrcLine((mm * 60_000 + ss * 1000 + ms - offset).coerceAtLeast(0), content))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** Ses dosyasıyla aynı dizindeki aynı adlı .lrc dosyasını okur; yoksa/erişilemezse null. */
    suspend fun load(audioPath: String?): List<LrcLine>? = withContext(Dispatchers.IO) {
        if (audioPath.isNullOrBlank() || audioPath.startsWith("content:")) return@withContext null
        try {
            val audio = File(audioPath)
            val dir = audio.parentFile ?: return@withContext null
            val base = audio.nameWithoutExtension
            var lrc = File(dir, "$base.lrc")
            if (!lrc.exists()) {
                lrc = dir.listFiles()?.firstOrNull {
                    it.isFile && it.nameWithoutExtension.equals(base, ignoreCase = true) &&
                        it.extension.equals("lrc", ignoreCase = true)
                } ?: return@withContext null
            }
            val parsed = parse(decode(lrc.readBytes()))
            if (parsed.isEmpty()) null else parsed
        } catch (e: Exception) {
            null
        }
    }

    private fun decode(bytes: ByteArray): String {
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: Exception) {
            String(bytes, Charset.forName("windows-1254"))
        }
    }
}
