package com.mb.music.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.sin

/** Çubukların hızları (radyan/sn) ve başlangıç kaymaları: farklı değerler ritmik ama tekdüze olmayan hareket verir. */
private val SPEEDS = floatArrayOf(6.1f, 8.3f, 5.2f, 7.4f)
private val OFFSETS = floatArrayOf(0.4f, 2.1f, 4.0f, 1.2f)

/**
 * Çalan parçayı gösteren 4 ince ses çubuğu. [playing] false olunca kare döngüsü durur ve
 * çubuklar son konumlarında sabit kalır. Zaman yalnızca çizimde okunur (yeniden kompozisyon yok).
 */
@Composable
fun PlayingBars(playing: Boolean, modifier: Modifier = Modifier) {
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                time += (now - last) / 1_000_000_000f
                last = now
            }
        }
    }
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val bar = size.width / 7f // 4 çubuk + 3 boşluk
        SPEEDS.indices.forEach { i ->
            val level = 0.25f + 0.75f * (0.5f + 0.5f * sin(time * SPEEDS[i] + OFFSETS[i]))
            val h = size.height * level
            drawRoundRect(
                color = color,
                topLeft = Offset(i * bar * 2, size.height - h),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 2)
            )
        }
    }
}
