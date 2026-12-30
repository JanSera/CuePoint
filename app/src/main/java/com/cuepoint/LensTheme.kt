package com.cuepoint

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.LocalTextStyle
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import kotlin.math.hypot
import kotlin.math.max

// The look shared by all screens: colours, glass surfaces, the tick dial and the text helpers.

val Lime = Color(0xFFD6FF6B)
val OnLime = Color(0xFF1A2206)
/** Lens glow when auto-stop is not going to happen. */
val NeutralGlow = Color(0xFFDDE2EA)
/** Errors. A light warm tone, because red text on black is hard to read at a glance. */
val WarmError = Color(0xFFFFC9A3)
private val TickIdle = Color(0xFF4C505A)
private val TickSegment = Color(0xFF7F9A3C)

const val PAGE_COUNT = 3

/**
 * Root of every screen. All sizes in the UI are written for a 192 dp watch; this makes a "dp" (and "sp")
 * bigger on a larger watch, so the whole layout scales and no screen needs its own size maths.
 */
@Composable
fun LensTheme(content: @Composable () -> Unit) = MaterialTheme {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density * (min(maxWidth, maxHeight) / 192.dp), density.fontScale),
            LocalTextStyle provides TextStyle(
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                fontFeatureSettings = "tnum"   // equal-width digits: the time does not wobble as it ticks
            ),
            content = content
        )
    }
}

// --- Surfaces ---

// Real blur needs API 31, so the glass is only gradients. A corner radius of half the height makes
// the same code draw a circle or a pill.

/** Convex dark lens, lit from the top left, with [glow] coming from below. */
fun Modifier.lens(glow: Color) = drawWithCache {
    val layers = listOf(
        radial(0.5f, 0.5f, 0.75f, Color(0xFF252A31), Color(0xFF11141A)),
        radial(0.72f, 0.88f, 0.48f, glow.copy(alpha = 0.42f), glow.copy(alpha = 0f)),
        radial(0.32f, 0.2f, 0.42f, Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0f))
    )
    val rim = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.7f),
        0.35f to Color.White.copy(alpha = 0.08f),
        0.65f to glow.copy(alpha = 0.08f),
        1f to glow.copy(alpha = 0.65f)
    )
    onDrawBehind {
        layers.forEach { drawPill(it) }
        // Soft light along the inside of the edge: rings that fade towards the middle.
        for (i in 0 until 6) {
            drawPillRing(Color.White.copy(alpha = 0.06f * (1 - i / 6f)), inset = (i * 2).dp, width = 2.dp)
        }
        drawPillRing(rim, inset = 0.dp, width = 1.5.dp)
    }
}

/** Flat, see-through glass for the secondary buttons. */
fun Modifier.glass() = drawWithCache {
    // The light falls at 160 degrees in CSS terms: almost straight down, slightly to the right.
    val direction = Offset(0.342f, 0.94f)
    val half = direction * ((size.width * direction.x + size.height * direction.y) / 2)
    val center = Offset(size.width / 2, size.height / 2)
    val fill = Brush.linearGradient(
        listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f)), center - half, center + half
    )
    val rim = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.35f),
        0.5f to Color.White.copy(alpha = 0.04f),
        1f to Color.White.copy(alpha = 0.1f)
    )
    onDrawBehind {
        drawPill(fill)
        drawPillRing(rim, inset = 0.dp, width = 0.8.dp)
    }
}

// Same as CSS radial-gradient(circle at x y): the gradient's 100% is the farthest corner of the box.
private fun CacheDrawScope.radial(x: Float, y: Float, stop: Float, inner: Color, outer: Color): Brush {
    val center = Offset(size.width * x, size.height * y)
    val farthest = hypot(max(center.x, size.width - center.x), max(center.y, size.height - center.y))
    return Brush.radialGradient(listOf(inner, outer), center, farthest * stop)
}

private fun DrawScope.drawPill(brush: Brush) =
    drawRoundRect(brush, cornerRadius = CornerRadius(size.minDimension / 2))

private fun DrawScope.drawPillRing(color: Color, inset: Dp, width: Dp) =
    drawPillRing(Brush.verticalGradient(listOf(color, color)), inset, width)

private fun DrawScope.drawPillRing(brush: Brush, inset: Dp, width: Dp) {
    // A stroke is centred on its path, so move it in by half its width to stay inside the shape.
    val offset = inset.toPx() + width.toPx() / 2
    val ringSize = Size(size.width - 2 * offset, size.height - 2 * offset)
    drawRoundRect(
        brush, Offset(offset, offset), ringSize, CornerRadius(ringSize.minDimension / 2), style = Stroke(width.toPx())
    )
}

/**
 * Round or pill-shaped button. [modifier] sets the touch area (at least 48 dp); [look] draws the
 * surface inside it, and may start with a padding to look smaller than it is.
 */
@Composable
fun SurfaceButton(
    onClick: () -> Unit,
    look: Modifier,
    modifier: Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) = Box(
    modifier = modifier
        .clip(CircleShape)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .then(look),
    contentAlignment = Alignment.Center,
    content = content
)

// A double tap must not hit the button that replaced the first one: Reset turns into the big Play, and
// "Log out" into "Yes".
private const val TAP_GUARD_MS = 400L

/** [onClick], but taps are ignored for a moment after [layout] (what the screen currently shows) changes. */
@Composable
fun guardTaps(layout: Any, onClick: () -> Unit): () -> Unit {
    val changedAt = remember(layout) { SystemClock.uptimeMillis() }
    return { if (SystemClock.uptimeMillis() - changedAt >= TAP_GUARD_MS) onClick() }
}

// --- Dial ---

/**
 * The song as a ring of ticks, plus the page dots in its bottom gap. [position] is only read inside
 * derivedStateOf, so a clock tick redraws the canvas when a tick mark changes and recomposes nothing.
 */
@Composable
fun Dial(uiState: CuePointUiState, position: () -> Long?, page: Int) {
    val fromMs = uiState.fromMs
    val toMs = uiState.toMs
    val durationMs = uiState.playback?.durationMs ?: 0L
    val ticks by remember(fromMs, toMs, durationMs, position) {
        derivedStateOf { dialTicks(fromMs, toMs, position(), durationMs) }
    }
    Canvas(Modifier.fillMaxSize()) {
        ticks.forEachIndexed { i, state ->
            val color = when (state) {
                TickState.Idle -> TickIdle
                TickState.Segment -> TickSegment
                TickState.Played -> Lime
                TickState.Position -> Color.White
            }
            val idle = state == TickState.Idle
            rotate(tickAngle(i)) {
                drawLine(
                    color = color,
                    start = Offset(center.x, 4.6.dp.toPx()),
                    end = Offset(center.x, (if (idle) 10.3.dp else 12.5.dp).toPx()),
                    strokeWidth = (if (idle) 1.5.dp else 2.6.dp).toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        repeat(PAGE_COUNT) { i ->
            drawCircle(
                color = if (i == page) Color.White else TickIdle,
                radius = 2.dp.toPx(),
                center = Offset(center.x + ((i - 1) * 9).dp.toPx(), size.height - 8.dp.toPx())
            )
        }
    }
}

// --- Text ---

fun formatMs(ms: Long): String = "%d:%02d".format(ms / 60_000L, (ms % 60_000L) / 1_000L)

/**
 * A time in large digits. The size is in dp, not sp: the digits are big already and must stay inside
 * the lens at the largest system font. From 10:00 on there is one more digit, so they shrink a little.
 */
@Composable
fun TimeDigits(text: String, size: Dp) = Text(
    text = text,
    fontSize = with(LocalDensity.current) { (if (text.length > 4) size * 0.8f else size).toSp() },
    letterSpacing = (-0.04).em,
    maxLines = 1
)

/** A short message, announced by TalkBack. Shrinks before it cuts anything off (large system font). */
@Composable
fun MessageText(text: String, color: Color, width: Dp, maxLines: Int = 3) = BasicText(
    text = text,
    modifier = Modifier
        .width(width)
        .heightIn(max = 16.dp * maxLines)
        .semantics { liveRegion = LiveRegionMode.Polite },
    style = LocalTextStyle.current.copy(color = color),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(
        minFontSize = with(LocalDensity.current) { 12.dp.toSp() },
        maxFontSize = 13.sp
    )
)
