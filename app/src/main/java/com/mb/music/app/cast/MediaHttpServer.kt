package com.mb.music.app.cast

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Yayınlanan parçayı yerel ağa HTTP ile sunan küçük sunucu (GET/HEAD, Range destekli).
 * Yalnızca [register] ile kaydedilmiş, tahmin edilemez jetonlu adresleri sunar; başka hiçbir dosyaya erişilmez.
 */
class MediaHttpServer(private val ctx: Context) {

    private class Served(val uri: Uri, val mime: String, val length: Long)

    private val lock = Any()
    private val items = LinkedHashMap<String, Served>()
    private val random = SecureRandom()

    @Volatile private var server: ServerSocket? = null
    @Volatile private var pool: ExecutorService? = null

    val port: Int get() = server?.localPort ?: 0

    @Synchronized
    fun start() {
        if (server != null) return
        val s = ServerSocket(0)
        val p = Executors.newCachedThreadPool()
        server = s
        pool = p
        p.execute { acceptLoop(s, p) }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        pool?.shutdownNow()
        server = null
        pool = null
        synchronized(lock) { items.clear() }
    }

    /** Dosyayı kaydeder ve istemcinin kullanacağı yolu döndürür (örn. /m/ab12.../parca.flac). */
    fun register(uri: Uri, mime: String, length: Long, ext: String): String {
        val bytes = ByteArray(12)
        random.nextBytes(bytes)
        val token = bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
        synchronized(lock) {
            items[token] = Served(uri, mime, length)
            while (items.size > 4) {
                val first = items.keys.first()
                items.remove(first)
            }
        }
        return "/m/$token.$ext"
    }

    private fun acceptLoop(s: ServerSocket, p: ExecutorService) {
        while (!s.isClosed) {
            try {
                val c = s.accept()
                p.execute { handle(c) }
            } catch (e: IOException) {
                if (s.isClosed) break
            } catch (e: RejectedExecutionException) {
                break
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 8192) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun writeSimple(out: OutputStream, code: Int, text: String, extra: String = "") {
        val head = "HTTP/1.1 $code $text\r\nContent-Length: 0\r\n$extra" + "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun openStream(uri: Uri): InputStream? {
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            return FileInputStream(File(path))
        }
        return ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.createInputStream()
    }

    private fun handle(socket: Socket) {
        socket.use {
            try {
                socket.soTimeout = 20000
                val input = BufferedInputStream(socket.getInputStream())
                val out = BufferedOutputStream(socket.getOutputStream())

                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val headers = HashMap<String, String>()
                while (true) {
                    val l = readLine(input) ?: break
                    if (l.isEmpty()) break
                    val i = l.indexOf(':')
                    if (i > 0) headers[l.substring(0, i).trim().lowercase(Locale.ROOT)] = l.substring(i + 1).trim()
                }

                val method = parts[0].uppercase(Locale.ROOT)
                val path = parts[1].substringBefore('?')
                val item = if (path.startsWith("/m/")) {
                    val token = path.removePrefix("/m/").substringBefore('.')
                    synchronized(lock) { items[token] }
                } else null
                if (item == null) {
                    writeSimple(out, 404, "Not Found")
                    return
                }
                if (method != "GET" && method != "HEAD") {
                    writeSimple(out, 405, "Method Not Allowed", "Allow: GET, HEAD\r\n")
                    return
                }

                val total = item.length
                var start = 0L
                var end = total - 1
                var partial = false
                val range = headers["range"]
                if (range != null && range.startsWith("bytes=")) {
                    val spec = range.removePrefix("bytes=").substringBefore(',').trim()
                    val a = spec.substringBefore('-')
                    val b = spec.substringAfter('-', "")
                    var ok = true
                    if (a.isEmpty()) {
                        val n = b.toLongOrNull()
                        if (n == null || n <= 0) ok = false else start = (total - n).coerceAtLeast(0)
                    } else {
                        val s0 = a.toLongOrNull()
                        if (s0 == null) ok = false else start = s0
                        if (b.isNotEmpty()) {
                            val e0 = b.toLongOrNull()
                            if (e0 == null) ok = false else end = minOf(e0, total - 1)
                        }
                    }
                    if (!ok || start < 0 || start > end) {
                        writeSimple(out, 416, "Range Not Satisfiable", "Content-Range: bytes */$total\r\n")
                        return
                    }
                    partial = true
                }

                val count = end - start + 1
                val head = StringBuilder()
                head.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                head.append("Content-Type: ${item.mime}\r\n")
                head.append("Content-Length: $count\r\n")
                head.append("Accept-Ranges: bytes\r\n")
                if (partial) head.append("Content-Range: bytes $start-$end/$total\r\n")
                head.append("transferMode.dlna.org: Streaming\r\n")
                head.append("contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n")
                head.append("Connection: close\r\n\r\n")
                out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
                out.flush()
                if (method == "HEAD") return

                val stream = openStream(item.uri) ?: return
                stream.use { ins ->
                    var toSkip = start
                    while (toSkip > 0) {
                        val skipped = ins.skip(toSkip)
                        if (skipped <= 0) {
                            if (ins.read() == -1) return
                            toSkip -= 1
                        } else {
                            toSkip -= skipped
                        }
                    }
                    val buf = ByteArray(64 * 1024)
                    var remaining = count
                    while (remaining > 0) {
                        val n = ins.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n < 0) break
                        out.write(buf, 0, n)
                        remaining -= n
                    }
                    out.flush()
                }
            } catch (e: IOException) {
                // oynatıcılar bağlantıyı sık sık keser; sessizce geç
            } catch (e: SecurityException) {
                // dosyaya erişim izni yok
            }
        }
    }
}
