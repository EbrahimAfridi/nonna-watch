package app.nonnawatch.family

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import app.nonnawatch.core.Room
import app.nonnawatch.family.data.TimelineEvent
import java.time.Instant
import java.time.ZoneId

/*
 * Today's sounds as a chart drawn on a Canvas (A9, the form's "2D graphics"): the home's day from
 * midnight to midnight across, one row per room, one bar per sound, coloured by its kind.
 */

/** The kinds of sound the chart tells apart by colour, from the hub's 19 categories. */
enum class SoundKind(val label: String) {
    SAFETY("Safety"),
    WATER("Water"),
    CHORES("Cooking, chores"),
    PEOPLE("Voice, steps"),
    DOORS("Doors, phone"),
    OTHER("TV, other"),
}

/** The hub's categories (hub/nonna_hub/categories.py); a new one, or none, is OTHER. */
internal fun soundKind(category: String): SoundKind = when (category) {
    "scream", "distress", "thud", "glass", "smoke_alarm" -> SoundKind.SAFETY
    "water", "toilet" -> SoundKind.WATER
    "cooking", "cleaning", "grooming" -> SoundKind.CHORES
    "speech", "cough", "snoring", "footsteps" -> SoundKind.PEOPLE
    "door", "doorbell", "phone", "alarm" -> SoundKind.DOORS
    else -> SoundKind.OTHER
}

/** One sound, from [start] to [end] as shares of the day: 0 is midnight, 1 the next midnight. */
data class ChartBar(val start: Float, val end: Float, val kind: SoundKind)

data class ChartRow(val label: String, val bars: List<ChartBar>)

/** A line on the hour [label] ("06"), [at] its share of the day. */
data class HourMark(val label: String, val at: Float)

/** Everything the chart draws. [now] is null when the day is not today. */
data class DayChart(
    val rows: List<ChartRow>,
    val hours: List<HourMark>,
    val now: Float?,
    /** The kinds that appear, for the legend. */
    val kinds: List<SoundKind>,
    /** For TalkBack: what the chart shows, in words. */
    val description: String,
)

/**
 * The chart of [events] on the day that starts at [dayStartMs], in the home's [zone]. Shares are
 * of the real day, so on the days the clocks change (23 or 25 hours) the hours still sit where
 * they were. Rooms come in the house's order (core's Room list), unknown ones after.
 */
internal fun dayChart(events: List<TimelineEvent>, dayStartMs: Long, zone: ZoneId, nowMs: Long): DayChart {
    val length = (nextDayStart(dayStartMs, zone) - dayStartMs).toFloat()
    fun shareOf(ms: Long) = ((ms - dayStartMs) / length).coerceIn(0f, 1f)

    val byRoom = events.groupBy { it.room }
    val rooms = byRoom.keys.sortedWith(compareBy({ Room.fromId(it)?.ordinal ?: Int.MAX_VALUE }, { it }))
    val rows = rooms.map { room ->
        ChartRow(
            label = roomLabel(room).ifBlank { "Home" },
            bars = byRoom.getValue(room).sortedBy { it.startMs }.map {
                ChartBar(shareOf(it.startMs), shareOf(maxOf(it.endMs, it.startMs)), soundKind(it.category))
            },
        )
    }
    val day = Instant.ofEpochMilli(dayStartMs).atZone(zone).toLocalDate()
    val hours = listOf(0, 6, 12, 18).map { hour ->
        HourMark(hour.toString().padStart(2, '0'), shareOf(day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()))
    } + HourMark("24", 1f)
    val now = ((nowMs - dayStartMs) / length).takeIf { it in 0f..1f }
    val counts = rows.joinToString(", ") { row -> "${row.label} ${row.bars.size} ${if (row.bars.size == 1) "sound" else "sounds"}" }
    return DayChart(
        rows = rows,
        hours = hours,
        now = now,
        kinds = events.map { soundKind(it.category) }.distinct().sorted(),
        description = "Chart of today's sounds by room: $counts.",
    )
}

/**
 * Where [bar] goes on a track [width] pixels wide, as its left and right edge: at least
 * [minWidth] wide, so a two-second door still shows, and never past the track's end.
 */
internal fun barEdges(bar: ChartBar, width: Float, minWidth: Float): Pair<Float, Float> {
    val left = bar.start * width
    val right = maxOf(bar.end * width, left + minWidth)
    if (right <= width) return left to right
    return minOf(left, width - minWidth).coerceAtLeast(0f) to width
}

/** Colours that people with colour blindness also tell apart (Okabe and Ito). */
private fun colorOf(kind: SoundKind): Color = when (kind) {
    SoundKind.SAFETY -> Color(0xFFD55E00)
    SoundKind.WATER -> Color(0xFF0072B2)
    SoundKind.CHORES -> Color(0xFFE69F00)
    SoundKind.PEOPLE -> Color(0xFF009E73)
    SoundKind.DOORS -> Color(0xFFCC79A7)
    SoundKind.OTHER -> Color(0xFF999999)
}

@Composable
fun TimelineChart(chart: DayChart, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val nowColor = MaterialTheme.colorScheme.primary
    val rowHeight = 28.dp
    val axisHeight = 18.dp

    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(rowHeight * chart.rows.size + axisHeight),
            contentDescription = chart.description,
        ) {
            val labels = chart.rows.map { measurer.measure(it.label, labelStyle) }
            val trackLeft = (labels.maxOfOrNull { it.size.width } ?: 0) + 8.dp.toPx()
            val trackWidth = size.width - trackLeft - 8.dp.toPx() // room for half of "24"
            if (trackWidth <= 0f) return@Canvas
            val rowPx = rowHeight.toPx()
            val barHeight = rowPx * 0.6f
            val rowsBottom = rowPx * chart.rows.size
            fun barTop(row: Int) = row * rowPx + (rowPx - barHeight) / 2

            chart.rows.forEachIndexed { index, _ ->
                val label = labels[index]
                drawText(label, topLeft = Offset(0f, index * rowPx + (rowPx - label.size.height) / 2))
                drawRect(trackColor, topLeft = Offset(trackLeft, barTop(index)), size = Size(trackWidth, barHeight))
            }
            for (mark in chart.hours) {
                val x = trackLeft + mark.at * trackWidth
                drawLine(gridColor, Offset(x, 0f), Offset(x, rowsBottom), strokeWidth = 1.dp.toPx())
                val text = measurer.measure(mark.label, labelStyle)
                drawText(text, topLeft = Offset(x - text.size.width / 2f, rowsBottom + 2.dp.toPx()))
            }
            chart.rows.forEachIndexed { index, row ->
                for (bar in row.bars) {
                    val (left, right) = barEdges(bar, trackWidth, minWidth = 2.dp.toPx())
                    drawRect(
                        colorOf(bar.kind),
                        topLeft = Offset(trackLeft + left, barTop(index)),
                        size = Size(right - left, barHeight),
                    )
                }
            }
            chart.now?.let { now ->
                val x = trackLeft + now * trackWidth
                drawLine(nowColor, Offset(x, 0f), Offset(x, rowsBottom), strokeWidth = 2.dp.toPx())
            }
        }
        Legend(chart.kinds)
    }
}

/** Which colour is which kind of sound: only the kinds on today's chart, three to a line. */
@Composable
private fun Legend(kinds: List<SoundKind>) {
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        kinds.chunked(3).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                line.forEach { kind ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(colorOf(kind)))
                        Text(kind.label, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
