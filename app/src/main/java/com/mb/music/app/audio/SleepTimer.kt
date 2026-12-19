package com.mb.music.app.audio

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Uyku zamanlayıcısı. Servis, süre dolunca çalmayı durdurmak için onExpire'ı ayarlar. */
object SleepTimer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _remaining = MutableStateFlow<Long?>(null)
    val remaining: StateFlow<Long?> = _remaining.asStateFlow()
    var onExpire: (() -> Unit)? = null
    private var job: Job? = null

    fun start(minutes: Int) {
        job?.cancel()
        val end = SystemClock.elapsedRealtime() + minutes * 60_000L
        job = scope.launch {
            while (isActive) {
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0) break
                _remaining.value = left
                delay(1000)
            }
            _remaining.value = null
            onExpire?.invoke()
        }
    }

    fun cancel() {
        job?.cancel()
        _remaining.value = null
    }
}
