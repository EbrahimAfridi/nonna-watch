package app.nonnawatch.listener

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import app.nonnawatch.core.ui.Night
import kotlin.math.roundToInt

/**
 * The last minute of sound drawn on a Canvas as columns of dots, one per second, newest on the
 * right and taller when louder; the top dots, the loud part, turn orange. [levels] are 0 to 1, oldest
 * first (MicState.Recording.levels).
 */
@Composable
fun MicLevelChart(levels: List<Float>, modifier: Modifier = Modifier) {
    val now = levels.lastOrNull()
    val description = if (now == null) {
        "Sound level: waiting for the first second"
    } else {
        "Sound level of the last minute; now ${(now * 100).roundToInt()} %"
    }

    Canvas(modifier.fillMaxWidth().height(84.dp), contentDescription = description) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val step = size.width / LEVEL_SECONDS
        val dot = step * BAR_SHARE
        val rows = (size.height / step).toInt().coerceAtLeast(1)
        val top = size.height - rows * step
        // Every place a dot can be, faintly, so the silent part of the minute still has a shape.
        val grid = buildList {
            for (column in 0 until LEVEL_SECONDS) {
                for (row in 0 until rows) add(Offset(column * step + step / 2, top + row * step + step / 2))
            }
        }
        drawPoints(grid, PointMode.Points, Night.PanelHigher, strokeWidth = dot, cap = StrokeCap.Round)

        val bars = levelBars(levels, LEVEL_SECONDS, size.width, rows * step, minHeight = step)
        for (bar in bars) {
            val column = (bar.left / step).toInt()
            val lit = (bar.height / step).roundToInt().coerceIn(1, rows)
            for (k in 0 until lit) {
                val share = (k + 1) / rows.toFloat()
                drawCircle(
                    if (share > LOUD_SHARE) Night.AlertBright else Night.AccentLight,
                    radius = dot / 2,
                    center = Offset(column * step + step / 2, size.height - k * step - step / 2),
                )
            }
        }
    }
}

/** One bar of the level drawing, in pixels from the top left of the drawing area. */
internal data class Bar(val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * Where each bar goes in a [width] × [height] area split into [slots] places, one per second:
 * the newest on the right, filling in from the right until a minute has been heard. Bars stand on
 * the bottom edge. A silent second still gets a bar [minHeight] tall, so a working microphone in
 * a silent room is a thin line, not an empty box.
 */
internal fun levelBars(levels: List<Float>, slots: Int, width: Float, height: Float, minHeight: Float): List<Bar> {
    if (slots <= 0 || width <= 0f || height <= 0f) return emptyList()
    val slotWidth = width / slots
    val barWidth = slotWidth * BAR_SHARE
    val shown = levels.takeLast(slots)
    val firstSlot = slots - shown.size
    val lowest = minHeight.coerceIn(0f, height)
    return shown.mapIndexed { index, level ->
        val barHeight = (level.coerceIn(0f, 1f) * height).coerceAtLeast(lowest)
        Bar(
            left = (firstSlot + index) * slotWidth + (slotWidth - barWidth) / 2,
            top = height - barHeight,
            width = barWidth,
            height = barHeight,
        )
    }
}

/** Each bar takes 70 % of its place; the rest is the gap to the next bar. */
private const val BAR_SHARE = 0.7f

/** Dots above this share of the height are drawn orange: the loud part. */
private const val LOUD_SHARE = 0.7f
