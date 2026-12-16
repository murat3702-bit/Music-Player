package com.sade.muzik.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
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
        private val MULTICAST_TARGETS = listOf(
            "urn:schemas-upnp-org:service:AVTransport:1",
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "upnp:rootdevice"
        )
        private val UNICAST_TARGETS = listOf(
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "upnp:rootdevice"
        )

        /** Bilinen üreticilerin cihaz tanım adresleri (port, yol). */
        private val KNOWN_DESCRIPTIONS = listOf(
            52323 to "/dmr.xml",        // Sony Bravia
            52323 to "/dd.xml",
            9197 to "/dmr",             // Samsung
            55000 to "/dmr.xml",
            8080 to "/description.xml",
            49152 to "/description.xml",
            49153 to "/description.xml",
            49154 to "/description.xml",
            49153 to "/nrc/ddd.xml",    // Philips
            1400 to "/xml/device_description.xml", // Sonos
            49154 to "/MediaRenderer/desc.xml",    // Yamaha
            8200 to "/rootDesc.xml",
            80 to "/description.xml"
        )
        private val PORT_PATHS = listOf(
            "/dmr.xml", "/description.xml", "/dmr", "/dd.xml", "/rootDesc.xml", "/MediaRenderer/desc.xml"
        )
    }

    private fun msearch(host: String, st: String): ByteArray =
        ("M-SEARCH * HTTP/1.1\r\nHOST: $host:$SSDP_PORT\r\n" +
            "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n").toByteArray()

    /** @return Wi-Fi/Ethernet ağı var mı (yoksa taranamaz). */
    suspend fun scan(durationMs: Long = 6500L, onFound: (CastDevice) -> Unit): Boolean =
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
                val hosts = runCatching { subnetHosts(net) }.getOrDefault(emptyList())
                val seen = HashSet<String>()
                coroutineScope {
                    // Multicast engelleyen ağlar için: alt ağdaki her adrese tek tek SSDP isteği
                    launch(Dispatchers.IO) {
                        delay(300)
                        var count = 0
                        for (h in hosts) {
                            if (!isActive) break
                            val name = h.hostAddress ?: continue
                            for (st in UNICAST_TARGETS) {
                                val b = msearch(name, st)
                                try {
                                    socket.send(DatagramPacket(b, b.size, h, SSDP_PORT))
                                } catch (e: IOException) {
                                    // bu adres atlanır
                                }
                            }
                            count++
                            if (count % 40 == 0) delay(15)
                        }
                    }

                    val end = SystemClock.elapsedRealtime() + durationMs
                    var sends = 0
                    var nextSend = 0L
                    val buf = ByteArray(4096)
                    while (isActive && SystemClock.elapsedRealtime() < end) {
                        val now = SystemClock.elapsedRealtime()
                        if (sends < 3 && now >= nextSend) {
                            for (st in MULTICAST_TARGETS) {
                                val b = msearch(SSDP_ADDR, st)
                                try {
                                    socket.send(DatagramPacket(b, b.size, group, SSDP_PORT))
                                } catch (e: IOException) {
                                    // multicast gönderilemedi; tek tek tarama sürer
                                }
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

    /** Girilen IP / "ip:port" / tam adres ile cihazı bulmaya çalışır. Bulunamazsa null. */
    suspend fun probe(input: String): CastDevice? = withContext(Dispatchers.IO) {
        val raw = input.trim()
        if (raw.isEmpty()) return@withContext null
        val net = LanNet.network(ctx)

        if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
            return@withContext describe(net, raw, 3000)
        }
        if (raw.contains('/')) return@withContext describe(net, "http://$raw", 3000)

        val host = raw.substringBefore(':')
        val port = raw.substringAfter(':', "").toIntOrNull()
        if (host.isEmpty() || host.any { !(it.isLetterOrDigit() || it == '.' || it == '-') }) {
            return@withContext null
        }

        unicastSsdp(net, host)?.let { return@withContext it }

        val urls = ArrayList<String>()
        if (port != null) {
            for (path in PORT_PATHS) urls.add("http://$host:$port$path")
        } else {
            for ((p, path) in KNOWN_DESCRIPTIONS) urls.add("http://$host:$p$path")
        }
        coroutineScope {
            urls.map { u -> async(Dispatchers.IO) { describe(net, u, 1500) } }
                .awaitAll()
                .firstOrNull { it != null }
        }
    }

    /** Tek bir adrese SSDP sorusu gönderir, gelen ilk geçerli cihazı döndürür. */
    private suspend fun unicastSsdp(net: Network?, host: String): CastDevice? {
        val target = try {
            InetAddress.getByName(host)
        } catch (e: Exception) {
            return null
        }
        val socket = DatagramSocket()
        try {
            net?.bindSocket(socket)
            socket.soTimeout = 300
            val end = SystemClock.elapsedRealtime() + 1800
            var sends = 0
            var nextSend = 0L
            val buf = ByteArray(4096)
            val seen = HashSet<String>()
            while (SystemClock.elapsedRealtime() < end) {
                val now = SystemClock.elapsedRealtime()
                if (sends < 2 && now >= nextSend) {
                    for (st in UNICAST_TARGETS) {
                        val b = msearch(host, st)
                        try {
                            socket.send(DatagramPacket(b, b.size, target, SSDP_PORT))
                        } catch (e: IOException) {
                            return null
                        }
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
                        describe(net, location, 2000)?.let { return it }
                    }
                } catch (e: SocketTimeoutException) {
                    // tekrar dinle
                }
            }
        } catch (e: IOException) {
            return null
        } finally {
            runCatching { socket.close() }
        }
        return null
    }

    /** Yerel IPv4 alt ağındaki (en çok /22, daha genişse /24) tüm istemci adresleri. */
    private fun subnetHosts(net: Network): List<InetAddress> {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val lp = cm.getLinkProperties(net) ?: return emptyList()
        val la = lp.linkAddresses.firstOrNull {
            it.address is Inet4Address && !it.address.isLoopbackAddress
        } ?: return emptyList()
        var prefix = la.prefixLength
        if (prefix > 30) return emptyList()
        if (prefix < 22) prefix = 24
        val b = la.address.address
        val ip = ((b[0].toInt() and 0xff) shl 24) or ((b[1].toInt() and 0xff) shl 16) or
            ((b[2].toInt() and 0xff) shl 8) or (b[3].toInt() and 0xff)
        val mask = -1 shl (32 - prefix)
        val network = ip and mask
        val count = 1 shl (32 - prefix)
        val out = ArrayList<InetAddress>()
        for (i in 1 until count - 1) {
            val a = network + i
            if (a == ip) continue
            out.add(
                InetAddress.getByAddress(
                    byteArrayOf(
                        (a ushr 24).toByte(), (a ushr 16).toByte(), (a ushr 8).toByte(), a.toByte()
                    )
                )
            )
        }
        return out
    }

    private fun header(text: String, name: String): String? {
        for (line in text.split("\r\n")) {
            if (line.startsWith("$name:", ignoreCase = true)) return line.substringAfter(':').trim()
        }
        return null
    }

    /** Cihaz tanım dosyasını (XML) okur; AVTransport servisi yoksa null döner. */
    private fun describe(net: Network?, location: String, timeoutMs: Int = 2500): CastDevice? {
        return try {
            val url = URL(location)
            val conn = LanNet.open(net, url)
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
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
            id = controlUrl,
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
            if (code !in 200..299) {
                val ec = Regex("<errorCode>(.*?)</errorCode>").find(text)?.groupValues?.get(1)
                val ed = Regex("<errorDescription>(.*?)</errorDescription>").find(text)?.groupValues?.get(1)
                val extra = listOfNotNull(ec?.let { "UPnP $it" }, ed).joinToString(" ")
                throw IOException("$action reddedildi (HTTP $code${if (extra.isNotEmpty()) ", $extra" else ""})")
            }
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
