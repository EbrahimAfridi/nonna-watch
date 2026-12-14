package app.nonnawatch.core.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val PanelShape = RoundedCornerShape(28.dp)
val HeroShape = RoundedCornerShape(34.dp)
val FieldShape = RoundedCornerShape(18.dp)
private val PanelFill = Brush.verticalGradient(listOf(Night.PanelHigh, Night.Panel))

/** The faint dot grid the whole app sits on. */
fun Modifier.dotGrid(spacing: Dp = 18.dp, color: Color = Color(0x12FFFFFF)): Modifier = drawWithCache {
    val step = spacing.toPx()
    val width = size.width
    val height = size.height
    val points = buildList {
        var y = step / 2
        while (y < height) {
            var x = step / 2
            while (x < width) {
                add(Offset(x, y))
                x += step
            }
            y += step
        }
    }
    val dot = 2.dp.toPx()
    onDrawBehind { drawPoints(points, PointMode.Points, color, strokeWidth = dot, cap = StrokeCap.Round) }
}

/** A soft light from above, in [color]: the screen's mood, calm or alarmed. */
fun Modifier.ambientGlow(color: Color, strength: Float = 0.55f): Modifier = drawBehind {
    val center = Offset(size.width * 0.5f, -size.width * 0.15f)
    val radius = size.width * 1.15f
    drawCircle(
        Brush.radialGradient(listOf(color.copy(alpha = strength), color.copy(alpha = 0f)), center, radius),
        radius,
        center,
    )
}

/** A big rounded card filled with a colour glow that also spills a little light around it. */
@Composable
fun GlowCard(
    fill: Brush,
    glow: Color,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(22.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .drawBehind {
                // Spills below and beside the card, never above it, where a list would clip it.
                val center = Offset(size.width / 2, size.height * 0.85f)
                val radius = minOf(size.width * 0.7f, size.height * 0.85f)
                drawCircle(
                    Brush.radialGradient(listOf(glow.copy(alpha = 0.32f), Color.Transparent), center, radius),
                    radius,
                    center,
                )
            }
            .clip(HeroShape)
            .background(fill)
            .drawBehind {
                val sheen = Offset(size.width * 0.2f, 0f)
                drawCircle(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), sheen, size.width * 0.7f),
                    size.width * 0.7f,
                    sheen,
                )
            }
            .border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.05f))),
                HeroShape,
            )
            .padding(contentPadding),
        content = content,
    )
}

/** A dark panel lifted off the ground by a hairline and a faint top light. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    spacing: Dp = 14.dp,
    fill: Brush = PanelFill,
    border: Color = Night.Hairline,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .clip(PanelShape)
            .background(fill)
            .border(1.dp, border, PanelShape)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/** A panel's title: a round icon chip and a quiet label, with room for something on the right. */
@Composable
fun PanelHeader(
    @DrawableRes icon: Int,
    title: String,
    modifier: Modifier = Modifier,
    tint: Color = Night.TextSoft,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconChip(icon, tint = tint)
        Text(
            title,
            Modifier.padding(start = 12.dp).weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = Night.Text,
        )
        trailing?.invoke()
    }
}

@Composable
fun IconChip(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    tint: Color = Night.TextSoft,
    background: Color = Night.PanelHigher,
    size: Dp = 38.dp,
) {
    Box(modifier.size(size).clip(CircleShape).background(background), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

enum class PillStyle { Primary, Accent, Tonal, Outline, OnGlow }

/**
 * The app's buttons: 48 dp pills. Primary is white (the one main action on a screen), Accent cobalt,
 * Tonal and Outline for the rest, OnGlow for buttons that sit on a coloured card.
 */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PillStyle = PillStyle.Primary,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    contentColor: Color? = null,
) {
    val (background, foreground, border) = when (style) {
        PillStyle.Primary -> Triple(Night.Text, contentColor ?: Night.Ground, null)
        PillStyle.Accent -> Triple(Night.Accent, contentColor ?: Night.OnAccent, null)
        PillStyle.Tonal -> Triple(Color(0x1AFFFFFF), contentColor ?: Night.Text, null)
        PillStyle.Outline -> Triple(Color.Transparent, contentColor ?: Night.Text, BorderStroke(1.dp, Night.HairlineStrong))
        PillStyle.OnGlow -> Triple(Color(0x2EFFFFFF), contentColor ?: Color.White, BorderStroke(1.dp, Color(0x33FFFFFF)))
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = background,
        contentColor = foreground,
        border = border,
        modifier = modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else 0.4f),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A round 48 dp icon button. */
@Composable
fun IconCircleButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color = Night.PanelHigh,
    tint: Color = Night.Text,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = background,
        contentColor = tint,
        border = BorderStroke(1.dp, Night.Hairline),
        modifier = modifier.size(48.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = contentDescription, modifier = Modifier.size(22.dp))
        }
    }
}

/** A small pill with a status dot: "Listening", "3 sounds today". [pulse] makes the dot breathe. */
@Composable
fun StatusPill(
    text: String,
    modifier: Modifier = Modifier,
    dot: Color? = null,
    pulse: Boolean = false,
    background: Color = Color(0x14FFFFFF),
    textColor: Color = Night.Text,
) {
    Row(
        modifier.clip(CircleShape).background(background).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            LiveDot(dot, pulse)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = textColor, maxLines = 1)
    }
}

@Composable
fun LiveDot(color: Color, pulse: Boolean = true, size: Dp = 8.dp) {
    val halo by rememberInfiniteTransition(label = "dot").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "halo",
    )
    Box(
        Modifier.size(size).drawBehind {
            if (pulse) {
                drawCircle(color.copy(alpha = 0.45f * (1 - halo)), radius = this.size.minDimension / 2 * (1 + 1.6f * halo))
            }
            drawCircle(color)
        },
    )
}

/** A choice pill: cobalt when chosen. */
@Composable
fun ChoicePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    val background by animateColorAsState(if (selected) Night.Accent else Night.PanelHigh, label = "choice")
    val foreground = if (selected) Night.OnAccent else Night.TextSoft
    Surface(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = background,
        contentColor = foreground,
        border = if (selected) null else BorderStroke(1.dp, Night.Hairline),
        modifier = modifier.heightIn(min = 44.dp).alpha(if (enabled || selected) 1f else 0.45f),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** Text fields on the dark ground: a raised fill, cobalt when focused. */
@Composable
fun nightFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Night.PanelHigh,
    unfocusedContainerColor = Night.PanelHigh,
    disabledContainerColor = Night.Panel,
    focusedBorderColor = Night.Accent,
    unfocusedBorderColor = Night.Hairline,
    disabledBorderColor = Night.Hairline,
    focusedLabelColor = Night.AccentLight,
    unfocusedLabelColor = Night.TextSoft,
    disabledLabelColor = Night.TextFaint,
    disabledTextColor = Night.TextSoft,
    cursorColor = Night.AccentLight,
)

data class NavItem(
    val label: String,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int = icon,
    val badge: Int = 0,
)

/** The floating bottom bar: one cobalt pill under the open tab. */
@Composable
fun FloatingNavBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(36.dp))
            .background(Night.PanelHigh.copy(alpha = 0.96f))
            .border(1.dp, Night.Hairline, RoundedCornerShape(36.dp))
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { index, item ->
            val isSelected = index == selected
            val background by animateColorAsState(if (isSelected) Night.Accent else Color.Transparent, label = "tab")
            val foreground = if (isSelected) Night.OnAccent else Night.TextSoft
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .clip(CircleShape)
                    .background(background)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(index) }),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    Icon(
                        painterResource(if (isSelected) item.selectedIcon else item.icon),
                        contentDescription = null,
                        tint = foreground,
                        modifier = Modifier.size(22.dp),
                    )
                    if (item.badge > 0) {
                        Box(
                            Modifier.align(Alignment.TopEnd).offset(x = 7.dp, y = (-5).dp)
                                .clip(CircleShape).background(Night.AlertDeep).padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(item.badge.toString(), style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(item.label, style = MaterialTheme.typography.labelLarge, color = foreground, maxLines = 1)
            }
        }
    }
}
