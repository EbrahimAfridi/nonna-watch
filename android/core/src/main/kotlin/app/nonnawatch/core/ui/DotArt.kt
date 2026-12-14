package app.nonnawatch.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nonnawatch.core.R
import app.nonnawatch.core.Room
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** 5 × 7 dot glyphs for the dot-matrix numbers; "#" is a lit dot. */
private val GLYPHS: Map<Char, List<String>> = mapOf(
    '0' to listOf(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
    '1' to listOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
    '2' to listOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
    '3' to listOf("####.", "....#", "....#", ".###.", "....#", "....#", "####."),
    '4' to listOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
    '5' to listOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
    '6' to listOf("..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###."),
    '7' to listOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
    '8' to listOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
    '9' to listOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
    ':' to listOf(".", ".", "#", ".", "#", ".", "."),
    '.' to listOf(".", ".", ".", ".", ".", ".", "#"),
    '-' to listOf("...", "...", "...", "###", "...", "...", "..."),
    '%' to listOf("##..#", "##.#.", "...#.", "..#..", ".#...", ".#.##", "#..##"),
    ' ' to listOf("..", "..", "..", "..", "..", "..", ".."),
)

/** Lit and unlit dot positions of [text], in dot cells, and its width in cells. */
internal fun dotCells(text: String): Triple<List<Pair<Int, Int>>, List<Pair<Int, Int>>, Int> {
    val lit = mutableListOf<Pair<Int, Int>>()
    val unlit = mutableListOf<Pair<Int, Int>>()
    var column = 0
    text.forEachIndexed { index, char ->
        val glyph = GLYPHS[char] ?: GLYPHS.getValue(' ')
        glyph.forEachIndexed { row, line ->
            line.forEachIndexed { x, cell -> (if (cell == '#') lit else unlit) += (column + x) to row }
        }
        column += glyph[0].length + if (index < text.lastIndex) 1 else 0
    }
    return Triple(lit, unlit, column)
}

/** A number drawn as lit dots on a faint dot grid, like a matrix display. */
@Composable
fun DotMatrixText(
    text: String,
    modifier: Modifier = Modifier,
    dot: Dp = 5.dp,
    color: Color = Night.Text,
    offColor: Color = Color(0x12FFFFFF),
    contentDescription: String = text,
) {
    val (lit, unlit, columns) = dotCells(text)
    val pitch = dot * 1.55f
    Canvas(
        modifier.size(pitch * columns, pitch * 7).semantics { this.contentDescription = contentDescription },
    ) {
        val step = pitch.toPx()
        fun point(cell: Pair<Int, Int>) = Offset(cell.first * step + step / 2, cell.second * step + step / 2)
        drawPoints(unlit.map(::point), PointMode.Points, offColor, strokeWidth = dot.toPx(), cap = StrokeCap.Round)
        drawPoints(lit.map(::point), PointMode.Points, color, strokeWidth = dot.toPx(), cap = StrokeCap.Round)
    }
}

/**
 * Rings of dots around a soft light. While [active], ripples run outward and the sphere swells and
 * brightens with [level] (0 to 1); idle, it rests dim. The listener's live microphone, and the
 * family app's welcome.
 */
@Composable
fun DotSphere(
    level: Float,
    active: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = Night.AccentLight,
    glow: Color = Night.CalmBright,
) {
    val phase by rememberInfiniteTransition(label = "sphere").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "phase",
    )
    val energy by animateFloatAsState(if (active) level.coerceIn(0f, 1f) else 0f, tween(260), label = "energy")
    Canvas(modifier) {
        val maxRadius = size.minDimension / 2
        val glowRadius = maxRadius * (0.9f + 0.25f * energy)
        drawCircle(
            Brush.radialGradient(
                listOf(glow.copy(alpha = if (active) 0.42f + 0.3f * energy else 0.22f), Color.Transparent),
                center,
                glowRadius,
            ),
            glowRadius,
            center,
        )
        val rings = 12
        val spacing = 9.dp.toPx()
        for (ring in 1..rings) {
            val share = ring / rings.toFloat()
            val wave = if (active) ((sin((share - phase) * 2 * PI) + 1) / 2).toFloat() else 0.2f
            val radius = maxRadius * share * (0.84f + 0.16f * energy * wave + 0.03f * wave)
            val count = max(6, (2 * PI * radius / spacing).toInt())
            val fade = (1 - share).pow(0.55f)
            val alpha = ((0.12f + 0.75f * fade) * (if (active) 0.45f + 0.55f * wave else 0.5f)).coerceIn(0f, 1f)
            val turn = ring * 0.37
            val points = List(count) { k ->
                val angle = turn + 2 * PI * k / count
                Offset(center.x + (radius * cos(angle)).toFloat(), center.y + (radius * sin(angle)).toFloat())
            }
            val dot = (1.6f + 1.6f * fade + (if (active) 1.2f * wave * energy else 0f)).dp.toPx()
            drawPoints(points, PointMode.Points, tint.copy(alpha = alpha), strokeWidth = dot, cap = StrokeCap.Round)
        }
        drawCircle(Color.White.copy(alpha = if (active) 0.9f else 0.5f), radius = (3 + 3 * energy).dp.toPx(), center = center)
    }
}

/** Each room's icon, the same in both apps. */
fun roomIcon(room: Room?): Int = when (room) {
    Room.KITCHEN -> R.drawable.nw_kitchen
    Room.BATHROOM -> R.drawable.nw_bathtub
    Room.BEDROOM -> R.drawable.nw_bed
    Room.LIVING_ROOM -> R.drawable.nw_weekend
    Room.HALLWAY -> R.drawable.nw_door_front
    null -> R.drawable.nw_location_on
}
