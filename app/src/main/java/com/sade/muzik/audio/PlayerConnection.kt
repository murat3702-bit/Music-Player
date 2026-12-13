package com.sade.muzik.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class PlayerUi(
    val item: MediaItem? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val queue: List<MediaItem> = emptyList(),
    val index: Int = -1
)

/** Arayüz tarafındaki MediaController köprüsü. */
class PlayerConnection(private val appCtx: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var connecting = false
    private val pending = ArrayList<(MediaController) -> Unit>()

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sync(events.contains(Player.EVENT_TIMELINE_CHANGED))
        }
    }

    init {
        scope.launch {
            while (true) {
                delay(250)
                val c = controller
                if (c != null && c.isPlaying) _position.value = c.currentPosition.coerceAtLeast(0)
            }
        }
    }

    fun connect() {
        if (controller?.isConnected == true || connecting) return
        connecting = true
        val token = SessionToken(appCtx, ComponentName(appCtx, PlaybackService::class.java))
        val future = MediaController.Builder(appCtx, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    this@PlayerConnection.controller = null
                }
            })
            .buildAsync()
        future.addListener({
            connecting = false
            try {
                val c = future.get()
                controller = c
                c.addListener(listener)
                sync(true)
                val todo = ArrayList(pending)
                pending.clear()
                todo.forEach { it(c) }
            } catch (e: Exception) {
                Log.e("PlayerConnection", "bağlanılamadı", e)
            }
        }, ContextCompat.getMainExecutor(appCtx))
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null && c.isConnected) {
            block(c)
        } else {
            pending.add(block)
            connect()
        }
    }

    private fun sync(rebuildQueue: Boolean) {
        val c = controller ?: return
        val cur = c.currentMediaItem
        val dur = c.duration
        val duration = if (dur > 0 && dur != C.TIME_UNSET) dur else (cur?.mediaMetadata?.durationMs ?: 0L)
        val queue = if (rebuildQueue) List(c.mediaItemCount) { c.getMediaItemAt(it) } else _ui.value.queue
        _ui.value = PlayerUi(
            item = cur,
            isPlaying = c.isPlaying,
            durationMs = duration,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            queue = queue,
            index = c.currentMediaItemIndex
        )
        _position.value = c.currentPosition.coerceAtLeast(0)
    }

    fun playQueue(items: List<MediaItem>, startIndex: Int, shuffle: Boolean? = null) = withController { c ->
        if (shuffle != null) c.shuffleModeEnabled = shuffle
        c.setMediaItems(items, startIndex, C.TIME_UNSET)
        c.prepare()
        c.play()
    }

    /** Seçili klasörler dışında kalan parçaları çalma sırasından çıkarır. */
    fun pruneQueue(allowedPaths: Set<String>) {
        val c = controller ?: return
        if (!c.isConnected) return
        for (i in c.mediaItemCount - 1 downTo 0) {
            val extras = c.getMediaItemAt(i).mediaMetadata.extras
            // Dışarıdan tek seferlik açılan dosyalar kütüphane klasörlerine bağlı değildir
            if (extras?.getBoolean("external", false) == true) continue
            val p = extras?.getString("path")
            if (p == null || p !in allowedPaths) c.removeMediaItem(i)
        }
    }

    /** Denetleyiciyi bırakır ve arayüz durumunu sıfırlar; sonraki connect() servisi yeniden bağlar. */
    fun disconnect() {
        controller?.let {
            runCatching { it.removeListener(listener) }
            runCatching { it.release() }
        }
        controller = null
        connecting = false
        pending.clear()
        _ui.value = PlayerUi()
        _position.value = 0L
    }

    /**
     * Tam çıkış: oynatmayı durdurur, servise EXIT komutu göndererek stopSelf() yaptırır,
     * denetleyiciyi bırakır ve servisi ayrıca durdurur. Çağıran Activity'yi kapatır.
     */
    suspend fun exitPlayback() {
        val c = controller
        if (c != null && c.isConnected) {
            runCatching { c.stop() }
            runCatching { c.clearMediaItems() }
            runCatching {
                withTimeoutOrNull(1500) {
                    c.sendCustomCommand(SessionCommand(PlaybackService.ACTION_EXIT, Bundle.EMPTY), Bundle.EMPTY).await()
                }
            }
        }
        disconnect()
        runCatching { appCtx.stopService(Intent(appCtx, PlaybackService::class.java)) }
    }

    fun togglePlay() = withController { c -> if (c.isPlaying) c.pause() else c.play() }
    fun next() = withController { it.seekToNext() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController {
        it.seekTo(ms)
        _position.value = ms
    }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun playIndex(i: Int) = withController {
        it.seekToDefaultPosition(i)
        it.play()
    }

    fun removeAt(i: Int) = withController { it.removeMediaItem(i) }

    fun addNext(item: MediaItem) = withController { c ->
        if (c.mediaItemCount == 0) {
            c.setMediaItem(item)
            c.prepare()
            c.play()
        } else {
            c.addMediaItem(c.currentMediaItemIndex + 1, item)
        }
    }

    fun addToQueue(item: MediaItem) = withController { c ->
        if (c.mediaItemCount == 0) {
            c.setMediaItem(item)
            c.prepare()
            c.play()
        } else {
            c.addMediaItem(item)
        }
    }
}
