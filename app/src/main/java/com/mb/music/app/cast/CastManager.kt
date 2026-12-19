package com.mb.music.app.cast

import android.content.Context
import android.net.Network
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Ağdaki DLNA/UPnP medya oynatıcılarına yayın.
 *
 * Çalışma modeli: yerel ExoPlayer çalmaya devam eder (kuyruk, ileri/geri, uyku zamanlayıcısı, sözler aynı kalır)
 * ancak sesi kısılır; uzak cihaz yerel oynatıcıyı izler. Parça değişince yeni adres gönderilir, duraklat/oynat ve
 * ileri sarma uzak cihaza iletilir, kayma olursa periyodik olarak düzeltilir.
 */
class CastManager(private val ctx: Context) {

    data class UiState(
        val devices: List<CastDevice> = emptyList(),
        val scanning: Boolean = false,
        val lanAvailable: Boolean = true,
        val connected: CastDevice? = null,
        val connecting: CastDevice? = null,
        val probing: Boolean = false,
        val status: String? = null,
        val error: String? = null
    )

    private class Snap(val item: MediaItem, val posMs: Long, val playing: Boolean, val durationMs: Long)

    companion object {
        private const val TAG = "CastManager"
        private const val SYNC_PERIOD_MS = 3000L
    }

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _active = MutableStateFlow(false)
    /** Yayın açıkken true: yerel çıkış kısılır. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    @Volatile var onActiveChanged: (() -> Unit)? = null

    private val server = MediaHttpServer(ctx)
    private val discovery = DlnaDiscovery(ctx)
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val failures = AtomicInteger(0)

    @Volatile private var player: Player? = null
    @Volatile private var renderer: DlnaRenderer? = null
    @Volatile private var localIp: String? = null
    private var scanJob: Job? = null
    private var syncJob: Job? = null
    private var lastCastId: String? = null
    private var retries = 0

    init {
        // Tüm uzak cihaz komutları tek işçi üzerinden, sırayla çalışır
        io.launch {
            for (cmd in commands) {
                try {
                    cmd()
                    failures.set(0)
                    _state.update { if (it.error != null && it.connected != null) it.copy(error = null) else it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onCommandFailed(e)
                }
            }
        }
    }

    // ---------------------------------------------------------------- keşif

    fun startScan() {
        if (scanJob?.isActive == true) return
        _state.update { it.copy(scanning = true, devices = emptyList(), lanAvailable = true, error = null) }
        scanJob = io.launch {
            val lan = try {
                discovery.scan { dev ->
                    _state.update { s -> if (s.devices.any { it.id == dev.id }) s else s.copy(devices = s.devices + dev) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "tarama hatası", e)
                true
            }
            _state.update { it.copy(scanning = false, lanAvailable = lan) }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _state.update { it.copy(scanning = false) }
    }

    // ------------------------------------------------------------ bağlantı

    fun connect(device: CastDevice) {
        if (_state.value.connected?.id == device.id) return
        stopScan()
        if (renderer != null) disconnectInternal(null)
        _state.update { it.copy(connecting = device, status = "Bağlanılıyor: ${device.name}…", error = null) }
        commands.trySend { doConnect(device) }
    }

    /** IP ("192.168.1.20"), "ip:port" veya tam tanım adresiyle cihazı arar ve bağlanır. */
    fun connectByIp(input: String) {
        if (_state.value.probing) return
        stopScan()
        _state.update { it.copy(probing = true, error = null, status = "Aranıyor: ${input.trim()}…") }
        io.launch {
            val dev = try {
                discovery.probe(input)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "IP araması hatası", e)
                null
            }
            if (dev == null) {
                _state.update {
                    it.copy(
                        probing = false, status = null,
                        error = "Bu adreste UPnP/DLNA oynatıcı bulunamadı. TV'de DLNA / “Renderer” " +
                            "özelliğinin açık olduğundan ve telefonla aynı ağda olduğunuzdan emin olun."
                    )
                }
            } else {
                _state.update { s ->
                    s.copy(
                        probing = false, status = null,
                        devices = if (s.devices.any { it.id == dev.id }) s.devices else s.devices + dev
                    )
                }
                connect(dev)
            }
        }
    }

    /** Yayını durdurur; ses yeniden telefondan çıkar. */
    fun disconnect() = disconnectInternal(null)

    /**
     * Uygulama kapatılırken (ana iş parçacığı): önce yerel çalma durdurulur (yayın bitince ses
     * telefondan patlamasın), sonra uzak cihaza "durdur" gönderilip tamamlanması beklenir.
     */
    suspend fun shutdown() {
        player?.let {
            it.stop()
            it.clearMediaItems()
        }
        stopScan()
        disconnect()
        val done = CompletableDeferred<Unit>()
        commands.trySend {
            // Sırada bekleyen bir bağlantı bu arada kurulduysa o da kapatılır
            renderer?.let { r ->
                runCatching { r.stop() }
                disconnectInternal(null)
            }
            server.stop()
            done.complete(Unit)
        }
        withTimeoutOrNull(2000) { done.await() }
    }

    private fun disconnectInternal(message: String?) {
        val r = renderer
        syncJob?.cancel()
        syncJob = null
        renderer = null
        lastCastId = null
        setActive(null)
        _state.update { it.copy(connecting = null, status = null, error = message) }
        if (message != null) toast(message)
        commands.trySend {
            if (r != null) runCatching { r.stop() }
            server.stop()
        }
    }

    private suspend fun doConnect(device: CastDevice) {
        try {
            val net = LanNet.network(ctx)
            val ip = localIpFor(device.host, net) ?: throw IOException("Yerel adres bulunamadı")
            val r = DlnaRenderer(device, net)
            // Bazı cihazlar GetTransportInfo'yu reddeder; gerçek sınama SetAVTransportURI'dir
            runCatching { r.transportState() }.onFailure { Log.w(TAG, "durum sorgusu başarısız", it) }
            server.start()
            localIp = ip
            renderer = r
            failures.set(0)
            lastCastId = null
            retries = 0
            setActive(device)
            _state.update { it.copy(connecting = null, status = "Yayın başlatılıyor…", error = null) }
            startSyncLoop()
            val snap = snapshot()
            if (snap != null) castItem(snap)
            else setStatus("Bağlandı. Bir parça çalınca cihaza gönderilecek")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "bağlanılamadı", e)
            disconnectInternal("Cihaza bağlanılamadı: ${device.name} (${e.message ?: e.javaClass.simpleName})")
        }
    }

    private fun onCommandFailed(e: Exception) {
        Log.w(TAG, "komut başarısız", e)
        if (renderer != null) {
            val detail = e.message ?: e.javaClass.simpleName
            if (failures.incrementAndGet() >= 3) {
                disconnectInternal("Cihazla bağlantı koptu: $detail")
            } else {
                _state.update { it.copy(error = "Son hata: $detail") }
            }
        }
    }

    private fun setStatus(text: String?) {
        _state.update { if (it.connected != null) it.copy(status = text) else it }
    }

    private fun statusFor(transport: String): String = when (transport) {
        "PLAYING" -> "Cihazda çalıyor"
        "PAUSED_PLAYBACK" -> "Cihazda duraklatıldı"
        "STOPPED", "NO_MEDIA_PRESENT" -> "Cihazda durdu"
        "TRANSITIONING" -> "Cihaz parçayı hazırlıyor…"
        else -> "Cihaz durumu: $transport"
    }

    private fun setActive(device: CastDevice?) {
        _state.update { it.copy(connected = device) }
        val was = _active.value
        val now = device != null
        _active.value = now
        if (was != now) main.post { onActiveChanged?.invoke() }
    }

    private fun toast(msg: String) {
        main.post { Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() }
    }

    // --------------------------------------------------- oynatıcı bağlantısı

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (_active.value && mediaItem != null) commands.trySend { recast() }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (_active.value) commands.trySend { applyPlayState() }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (_active.value && reason == Player.DISCONTINUITY_REASON_SEEK) {
                // Yalnızca kullanıcı çubuğu sürüklediğinde denenir; reddedilirse yayın sürer
                val pos = newPosition.positionMs
                commands.trySend {
                    try {
                        renderer?.seek(pos)
                    } catch (e: IOException) {
                        Log.w(TAG, "seek reddedildi", e)
                        toast("TV ileri/geri sarmayı desteklemiyor; yayın aynı yerden sürüyor")
                    }
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (_active.value && (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED)) {
                commands.trySend {
                    renderer?.let { r -> runCatching { r.stop() } }
                    lastCastId = null
                }
            }
        }
    }

    /** Servis oynatıcıyı oluşturunca çağrılır (ana iş parçacığı). */
    fun attach(p: Player) {
        player = p
        p.addListener(listener)
        if (_active.value && p.currentMediaItem != null) commands.trySend { recast() }
    }

    /** Servis kapanırken çağrılır: dinleyiciyi bırakır ve yayını sonlandırır. */
    fun detach() {
        player?.let { runCatching { it.removeListener(listener) } }
        player = null
        disconnectInternal(null)
    }

    private suspend fun snapshot(): Snap? = withContext(Dispatchers.Main) {
        val p = player ?: return@withContext null
        val item = p.currentMediaItem ?: return@withContext null
        val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (item.mediaMetadata.durationMs ?: 0L)
        val playing = p.playWhenReady &&
            p.playbackState != Player.STATE_ENDED && p.playbackState != Player.STATE_IDLE
        Snap(item, p.currentPosition, playing, dur)
    }

    // ------------------------------------------------------ uzak cihaz işleri

    private suspend fun recast() {
        val s = snapshot() ?: return
        castItem(s)
    }

    private suspend fun applyPlayState() {
        val r = renderer ?: return
        val s = snapshot() ?: return
        if (s.playing) playSafe(r) else r.pause()
    }

    private suspend fun playSafe(r: DlnaRenderer) {
        try {
            r.play()
        } catch (e: IOException) {
            delay(700)
            r.play()
        }
    }

    private suspend fun castItem(s: Snap) {
        val r = renderer ?: return
        val ip = localIp ?: return
        val item = s.item
        val uri = item.localConfiguration?.uri ?: return
        if (lastCastId != item.mediaId) {
            lastCastId = item.mediaId
            retries = 0
        }
        val mime = guessMime(item, uri)
        val ext = guessExt(item, mime)
        val length = queryLength(uri)
        if (length <= 0) throw IOException("Dosya boyutu okunamadı")
        setStatus("Parça cihaza gönderiliyor…")
        val path = server.register(uri, mime, length, ext)
        val url = "http://$ip:${server.port}$path"
        runCatching { r.stop() } // bazı cihazlar çalarken yeni adresi reddeder
        r.setUri(url, didl(item, url, mime, s.durationMs))
        if (s.playing) {
            playSafe(r)
            setStatus("Cihazda çalıyor")
        } else {
            setStatus("Cihaza gönderildi (duraklatıldı)")
        }
    }

    private fun startSyncLoop() {
        syncJob?.cancel()
        syncJob = io.launch {
            delay(2500)
            while (isActive) {
                commands.trySend { syncOnce() }
                delay(SYNC_PERIOD_MS)
            }
        }
    }

    /** Uzak cihazı yerel oynatıcıyla hizalar (başlangıç gecikmesi, atlama, beklenmedik duraklama). */
    private suspend fun syncOnce() {
        val r = renderer ?: return
        val s = snapshot() ?: return
        val state = r.transportState() ?: return
        setStatus(statusFor(state))
        if (s.playing) {
            when (state) {
                "STOPPED", "NO_MEDIA_PRESENT" -> {
                    val nearEnd = s.durationMs > 0 && s.posMs > s.durationMs - 3000
                    if (!nearEnd && retries < 3) {
                        retries++
                        castItem(s)
                    }
                }
                "PAUSED_PLAYBACK" -> playSafe(r)
                // Konum farkı için otomatik seek yapılmaz (bazı TV'ler UPnP 710 ile reddeder)
            }
        } else if (state == "PLAYING") {
            r.pause()
        }
    }

    // ----------------------------------------------------------- yardımcılar

    private fun localIpFor(host: String, net: Network?): String? = try {
        DatagramSocket().use { s ->
            net?.bindSocket(s)
            s.connect(InetAddress.getByName(host), 9)
            val addr = s.localAddress
            if (addr == null || addr.isAnyLocalAddress) null else addr.hostAddress
        }
    } catch (e: Exception) {
        null
    }

    private fun guessMime(item: MediaItem, uri: Uri): String {
        val extras = item.mediaMetadata.extras
        val name = extras?.getString("path") ?: extras?.getString("displayName") ?: uri.lastPathSegment ?: ""
        return when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "flac" -> "audio/flac"
            "mp3" -> "audio/mpeg"
            "m4a", "mp4", "alac" -> "audio/mp4"
            "aac" -> "audio/aac"
            "wav" -> "audio/wav"
            "ogg", "oga", "opus" -> "audio/ogg"
            "wma" -> "audio/x-ms-wma"
            "aif", "aiff" -> "audio/aiff"
            "ape" -> "audio/x-ape"
            else -> extras?.getString("mime")?.takeIf { it.startsWith("audio/") }
                ?: runCatching { ctx.contentResolver.getType(uri) }.getOrNull()?.takeIf { it.startsWith("audio/") }
                ?: "audio/mpeg"
        }
    }

    private fun guessExt(item: MediaItem, mime: String): String {
        val extras = item.mediaMetadata.extras
        val name = extras?.getString("path") ?: extras?.getString("displayName") ?: ""
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isNotEmpty() && ext.length <= 5 && ext.all { it.isLetterOrDigit() }) return ext
        return mime.substringAfter('/').substringAfter('-').ifEmpty { "mp3" }
    }

    private fun queryLength(uri: Uri): Long {
        if (uri.scheme == "file") return File(uri.path ?: return -1L).length()
        try {
            ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length >= 0) return afd.length
                if (afd.declaredLength >= 0) return afd.declaredLength
            }
        } catch (e: Exception) {
            // boyut sorgusuna düş
        }
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
            }
        } catch (e: Exception) {
            // bilinmiyor
        }
        return -1L
    }

    private fun didl(item: MediaItem, url: String, mime: String, durationMs: Long): String {
        val md = item.mediaMetadata
        val title = xmlEscape(md.title?.toString() ?: "Parça")
        val artist = xmlEscape(md.artist?.toString() ?: "")
        val album = xmlEscape(md.albumTitle?.toString() ?: "")
        val dur = if (durationMs > 0) " duration=\"${fmtHms(durationMs)}\"" else ""
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>$title</dc:title><upnp:artist>$artist</upnp:artist><upnp:album>$album</upnp:album>" +
            "<upnp:class>object.item.audioItem.musicTrack</upnp:class>" +
            "<res protocolInfo=\"http-get:*:$mime:*\"$dur>${xmlEscape(url)}</res>" +
            "</item></DIDL-Lite>"
    }
}
