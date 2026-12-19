package com.mb.music.app.audio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Bluetooth ses çıkışı seçimi. Yalnızca Yayınla penceresinden kullanılır:
 * cihazlar sekme açıkken okunur (tarama / bağlantı denemesi yapılmaz), yönlendirme yalnızca
 * kullanıcı bir cihaza dokununca uygulanır. Tüm çağrılar ana iş parçacığındandır.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class BluetoothRouter(private val ctx: Context) {

    data class Device(val address: String, val name: String, val connected: Boolean, val ready: Boolean)

    data class UiState(
        val permitted: Boolean = false,
        val enabled: Boolean = true,
        val devices: List<Device> = emptyList(),
        val selected: String? = null,
        val message: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val adapter get() = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    private val main = Handler(Looper.getMainLooper())

    private var player: ExoPlayer? = null
    private var route: AudioDeviceInfo? = null
    private var a2dp: BluetoothProfile? = null
    private var watching = false

    fun hasPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED

    // ---------------------------------------------------- yalnızca sekme açıkken

    private val watcher = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            // Sekme bu arada kapandıysa vekil hemen bırakılır
            if (!watching) {
                adapter?.closeProfileProxy(BluetoothProfile.A2DP, proxy)
                return
            }
            a2dp = proxy
            refresh()
        }

        override fun onServiceDisconnected(profile: Int) {
            a2dp = null
        }
    }

    fun open() {
        if (watching) return
        watching = true
        _state.update { it.copy(message = null) }
        audio.registerAudioDeviceCallback(watcher, main)
        refresh()
    }

    fun close() {
        if (!watching) return
        watching = false
        audio.unregisterAudioDeviceCallback(watcher)
        a2dp?.let { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) }
        a2dp = null
    }

    @SuppressLint("MissingPermission")
    fun refresh() {
        val ad = adapter
        if (!hasPermission() || ad == null) {
            _state.update { it.copy(permitted = hasPermission(), enabled = ad != null, devices = emptyList()) }
            return
        }
        try {
            val on = ad.isEnabled
            if (on && watching && a2dp == null) {
                ad.getProfileProxy(ctx, profileListener, BluetoothProfile.A2DP)
            }
            val list = if (on) readDevices(ad.bondedDevices.orEmpty()) else emptyList()
            _state.update { it.copy(permitted = true, enabled = on, devices = list) }
        } catch (e: SecurityException) {
            _state.update { it.copy(permitted = false, devices = emptyList()) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun readDevices(bonded: Set<BluetoothDevice>): List<Device> {
        val outputs = outputs()
        val linked = a2dp?.connectedDevices.orEmpty().map { it.address }.toSet()
        val used = HashSet<Int>()
        val list = bonded.mapNotNull { d ->
            val name = (if (Build.VERSION.SDK_INT >= 30) d.alias else null) ?: d.name ?: d.address
            val out = match(outputs, d.address, d.name)
            val isAudio = d.bluetoothClass?.let {
                it.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
                    it.hasService(BluetoothClass.Service.AUDIO)
            } ?: false
            if (out != null) used.add(out.id)
            if (!isAudio && out == null && d.address !in linked) null
            else Device(d.address, name, out != null || d.address in linked, out != null)
        }.toMutableList()
        // Eşleşme listesindeki adresle eşlenemeyen bağlı çıkışlar (ör. bazı LE Audio cihazları)
        outputs.filter { it.id !in used }.forEach { o ->
            val name = o.productName.toString()
            if (list.none { it.name == name }) list.add(Device(keyOf(o), name, true, true))
        }
        return list.sortedWith(compareByDescending<Device> { it.connected }.thenBy { it.name.lowercase() })
    }

    private fun outputs(): List<AudioDeviceInfo> = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter {
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            it.type == AudioDeviceInfo.TYPE_HEARING_AID ||
            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
    }

    private fun addressOf(o: AudioDeviceInfo): String = if (Build.VERSION.SDK_INT >= 28) o.address else ""

    private fun keyOf(o: AudioDeviceInfo): String = addressOf(o).ifEmpty { "id:${o.id}" }

    private fun match(outputs: List<AudioDeviceInfo>, address: String, name: String?): AudioDeviceInfo? =
        outputs.firstOrNull { addressOf(it).equals(address, ignoreCase = true) }
            ?: outputs.firstOrNull {
                val byName = addressOf(it).isEmpty() || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                byName && it.productName.toString() == name
            }

    // ------------------------------------------------------------ yönlendirme

    /** Cihaz ses çıkışı olarak hazırsa çalmayı oraya yönlendirir ve true döner. */
    fun select(device: Device): Boolean {
        refresh()
        val current = _state.value.devices.firstOrNull { it.address == device.address }
        val out = outputs().let { list ->
            list.firstOrNull { keyOf(it) == device.address } ?: match(list, device.address, device.name)
        }
        if (out == null) {
            val msg = if (current?.connected == true) {
                "${device.name} bağlı ama etkin ses çıkışı değil. Bluetooth ayarlarından etkinleştirin."
            } else {
                "${device.name} bağlı değil. Bluetooth ayarlarından bağlayın."
            }
            _state.update { it.copy(message = msg) }
            return false
        }
        clear()
        route = out
        player?.setPreferredAudioDevice(out)
        audio.registerAudioDeviceCallback(routeGuard, main)
        _state.update { it.copy(selected = device.address, message = null) }
        return true
    }

    /** Yönlendirmeyi kaldırır; çıkışı yeniden sistem belirler. */
    fun clear() {
        if (route == null) return
        route = null
        audio.unregisterAudioDeviceCallback(routeGuard)
        player?.setPreferredAudioDevice(null)
        _state.update { it.copy(selected = null) }
    }

    /** Yalnızca yönlendirme varken kayıtlıdır: seçilen cihaz koparsa tercih bırakılır. */
    private val routeGuard = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.id == route?.id }) clear()
        }
    }

    fun attach(p: ExoPlayer) {
        player = p
    }

    fun detach() {
        clear()
        player = null
    }
}
