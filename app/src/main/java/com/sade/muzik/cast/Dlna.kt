package com.sade.muzik.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Locale

/** Ağda bulunan, ses çalabilen (UPnP AVTransport destekli) cihaz. */
data class CastDevice(
    val id: String,
    val name: String,
    val host: String,
    val controlUrl: String,
    val serviceType: String,
    val model: String? = null
)

fun xmlEscape(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

fun fmtHms(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
}

fun parseHms(s: String?): Long? {
    if (s.isNullOrBlank()) return null
    val parts = s.trim().split(":")
    if (parts.size != 3) return null
    val h = parts[0].toLongOrNull() ?: return null
    val m = parts[1].toLongOrNull() ?: return null
    val sec = parts[2].toDoubleOrNull() ?: return null
    return (h * 3600 + m * 60) * 1000 + (sec * 1000).toLong()
}

/** Wi-Fi / Ethernet ağını bulur; trafik hücresel veriye kaçmasın diye soketler bu ağa bağlanır. */
object LanNet {
    @Suppress("DEPRECATION")
    fun network(ctx: Context): Network? {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        for (n in cm.allNetworks) {
            val c = cm.getNetworkCapabilities(n) ?: continue
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            ) return n
        }
        return null
    }

    fun open(net: Network?, url: URL): HttpURLConnection =
        (net?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
}

/** SSDP (UPnP) ile aynı ağdaki medya oynatıcıları (MediaRenderer / AVTransport) bulur. */
class DlnaDiscovery(private val ctx: Context) {

    companion object {
        private const val SSDP_ADDR = "239.255.255.250"
        private const val SSDP_PORT = 1900
        private val TARGETS = listOf(
            "urn:schemas-upnp-org:service:AVTransport:1",
            "urn:schemas-upnp-org:device:MediaRenderer:1"
        )
    }

    /** @return Wi-Fi/Ethernet ağı var mı (yoksa taranamaz). */
    suspend fun scan(durationMs: Long = 4500L, onFound: (CastDevice) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            val net = LanNet.network(ctx) ?: return@withContext false
            val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wifi.createMulticastLock("sademuzik-ssdp")
            lock.setReferenceCounted(false)
            lock.acquire()
            val socket = DatagramSocket()
            try {
                net.bindSocket(socket)
                socket.soTimeout = 400
                val group = InetAddress.getByName(SSDP_ADDR)
                val seen = HashSet<String>()
                coroutineScope {
                    val end = SystemClock.elapsedRealtime() + durationMs
                    var sends = 0
                    var nextSend = 0L
                    val buf = ByteArray(4096)
                    while (isActive && SystemClock.elapsedRealtime() < end) {
                        val now = SystemClock.elapsedRealtime()
                        if (sends < 3 && now >= nextSend) {
                            for (st in TARGETS) {
                                val msg = "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_ADDR:$SSDP_PORT\r\n" +
                                    "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n"
                                val bytes = msg.toByteArray()
                                socket.send(DatagramPacket(bytes, bytes.size, group, SSDP_PORT))
                            }
                            sends++
                            nextSend = now + 700
                        }
                        try {
                            val p = DatagramPacket(buf, buf.size)
                            socket.receive(p)
                            val text = String(p.data, 0, p.length, Charsets.ISO_8859_1)
                            val location = header(text, "LOCATION")
                            if (location != null && seen.add(location)) {
                                launch(Dispatchers.IO) {
                                    describe(net, location)?.let(onFound)
                                }
                            }
                        } catch (e: SocketTimeoutException) {
                            // sonraki turda tekrar dinle
                        }
                    }
                }
                true
            } catch (e: IOException) {
                true
            } finally {
                runCatching { socket.close() }
                runCatching { lock.release() }
            }
        }

    private fun header(text: String, name: String): String? {
        for (line in text.split("\r\n")) {
            if (line.startsWith("$name:", ignoreCase = true)) return line.substringAfter(':').trim()
        }
        return null
    }

    /** Cihaz tanım dosyasını (XML) okur; AVTransport servisi yoksa null döner. */
    private fun describe(net: Network, location: String): CastDevice? {
        return try {
            val url = URL(location)
            val conn = LanNet.open(net, url)
            conn.connectTimeout = 2500
            conn.readTimeout = 2500
            val xml = try {
                if (conn.responseCode !in 200..299) return null
                conn.inputStream.bufferedReader().use { r ->
                    val sb = StringBuilder()
                    val buf = CharArray(4096)
                    while (sb.length < 512 * 1024) {
                        val n = r.read(buf)
                        if (n < 0) break
                        sb.append(buf, 0, n)
                    }
                    sb.toString()
                }
            } finally {
                conn.disconnect()
            }
            parseDescription(xml, location)
        } catch (e: Exception) {
            null
        }
    }

    private fun parseDescription(xml: String, location: String): CastDevice? {
        val p = Xml.newPullParser()
        p.setInput(StringReader(xml))
        val stack = ArrayList<String>()
        var friendly: String? = null
        var model: String? = null
        var urlBase: String? = null
        var curType: String? = null
        var curControl: String? = null
        var avType: String? = null
        var avControl: String? = null

        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> stack.add(p.name)
                XmlPullParser.TEXT -> {
                    val t = p.text.trim()
                    if (t.isNotEmpty()) {
                        when (stack.lastOrNull()) {
                            "friendlyName" -> if (friendly == null) friendly = t
                            "modelName" -> if (model == null) model = t
                            "URLBase" -> urlBase = t
                            "serviceType" -> curType = t
                            "controlURL" -> curControl = t
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (p.name == "service") {
                        val type = curType
                        if (type != null && type.contains(":AVTransport:") && avControl == null) {
                            avType = type
                            avControl = curControl
                        }
                        curType = null
                        curControl = null
                    }
                    if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                }
            }
            event = p.next()
        }
        val type = avType ?: return null
        val control = avControl ?: return null
        val base = URL(urlBase ?: location)
        val controlUrl = URL(base, control).toString()
        val host = URL(location).host
        return CastDevice(
            id = location,
            name = friendly ?: host,
            host = host,
            controlUrl = controlUrl,
            serviceType = type,
            model = model
        )
    }
}

/** UPnP AVTransport (SOAP) denetleyicisi. Tüm çağrılar engelleyicidir; IO iş parçacığında kullanın. */
class DlnaRenderer(private val device: CastDevice, private val network: Network?) {

    private fun call(action: String, argsXml: String): String {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<u:$action xmlns:u=\"${device.serviceType}\">$argsXml</u:$action>" +
            "</s:Body></s:Envelope>"
        val conn = LanNet.open(network, URL(device.controlUrl))
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 3000
            conn.readTimeout = 5000
            conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            conn.setRequestProperty("SOAPACTION", "\"${device.serviceType}#$action\"")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IOException("$action başarısız ($code)")
            return text
        } finally {
            conn.disconnect()
        }
    }

    fun setUri(url: String, didl: String) {
        call(
            "SetAVTransportURI",
            "<InstanceID>0</InstanceID><CurrentURI>${xmlEscape(url)}</CurrentURI>" +
                "<CurrentURIMetaData>${xmlEscape(didl)}</CurrentURIMetaData>"
        )
    }

    fun play() {
        call("Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
    }

    fun pause() {
        call("Pause", "<InstanceID>0</InstanceID>")
    }

    fun stop() {
        call("Stop", "<InstanceID>0</InstanceID>")
    }

    fun seek(ms: Long) {
        call(
            "Seek",
            "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>${fmtHms(ms)}</Target>"
        )
    }

    /** PLAYING, PAUSED_PLAYBACK, STOPPED, TRANSITIONING, NO_MEDIA_PRESENT ... */
    fun transportState(): String? {
        val r = call("GetTransportInfo", "<InstanceID>0</InstanceID>")
        return Regex("<CurrentTransportState>(.*?)</CurrentTransportState>").find(r)?.groupValues?.get(1)
    }

    fun relTimeMs(): Long? {
        val r = call("GetPositionInfo", "<InstanceID>0</InstanceID>")
        return parseHms(Regex("<RelTime>(.*?)</RelTime>").find(r)?.groupValues?.get(1))
    }
}
