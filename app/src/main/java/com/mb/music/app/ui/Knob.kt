package com.mb.music.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private const val START = 135f
private const val SWEEP = 270f

/**
 * Parmakla çevrilen yuvarlak kadran (270°). [bipolar] ise vurgu yayı ortadan başlar
 * ve ortaya yakın değerler tam 0'a oturur.
 */
@Composable
fun Knob(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    label: String,
    description: String,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    bipolar: Boolean = false
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val span = range.endInclusive - range.start
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val active = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant
    val face = MaterialTheme.colorScheme.surfaceContainerHigh

    Box(
        modifier
            .size(132.dp)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(value, range)
                setProgress { change(it.coerceIn(range.start, range.endInclusive)); true }
            }
            .pointerInput(range, bipolar) {
                var raw = 0f
                var last = 0f
                fun angle(p: Offset) =
                    (atan2(p.y - size.height / 2f, p.x - size.width / 2f) * 180f / PI.toFloat())
                detectDragGestures(
                    onDragStart = { raw = current; last = angle(it) }
                ) { pointer, _ ->
                    pointer.consume()
                    val now = angle(pointer.position)
                    var delta = now - last
                    if (delta > 180f) delta -= 360f
                    if (delta < -180f) delta += 360f
                    last = now
                    raw = (raw + delta / SWEEP * span).coerceIn(range.start, range.endInclusive)
                    change(if (bipolar && abs(raw) < span * 0.02f) 0f else raw)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(132.dp)) {
            val stroke = 8.dp.toPx()
            val arc = Size(size.width - stroke, size.height - stroke)
            val corner = Offset(stroke / 2, stroke / 2)
            val style = Stroke(stroke, cap = StrokeCap.Round)
            drawCircle(face, radius = size.minDimension / 2 - stroke * 1.6f)
            drawArc(track, START, SWEEP, false, corner, arc, style = style)
            val from = if (bipolar) START + SWEEP / 2 else START
            drawArc(active, from, START + SWEEP * fraction - from, false, corner, arc, style = style)
            val rad = (START + SWEEP * fraction) * PI.toFloat() / 180f
            val r = size.minDimension / 2 - stroke * 2.8f
            drawCircle(active, 5.dp.toPx(), center + Offset(cos(rad) * r, sin(rad) * r))
        }
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}
