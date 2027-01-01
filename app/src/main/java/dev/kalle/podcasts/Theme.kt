@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.podcasts

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min

// ---- Palette: taken from the launcher icon -----------------------------------------------------

/** Page background: very dark grey. */
val Background = Color(0xFF191B1E)
/** Bars and the player: the icon's bean black. */
val Chrome = Color(0xFF101113)
/** Menus, fields and empty artwork. */
val Raised = Color(0xFF25282D)
val Hairline = Color(0xFF363A40)
/** Primary text: the cream of the beans' hilum. */
val Ink = Color(0xFFF4EFE6)
val Muted = Color(0xFFAAA7A0)
/** Times, durations and progress. */
val TimeBlue = Color(0xFFB4D7F2)
/** The icon's background: primary actions only. */
val Orange = Color(0xFFF0A15A)
val Danger = Color(0xFFFF9F8C)

/** Times that tick: fixed-width digits so they do not jitter sideways. */
val Figures = TextStyle(fontFeatureSettings = "tnum")

// ---- Shapes: a pea pod ---------------------------------------------------------------------------

/** Leading-top and trailing-bottom corners rounded, the other two almost square: a pod, not a pill. */
fun pod(big: Dp, small: Dp = 3.dp) = RoundedCornerShape(topStart = big, topEnd = small, bottomEnd = big, bottomStart = small)
val PodSmall = pod(8.dp, 2.dp)
val PodMedium = pod(12.dp, 3.dp)
val PodLarge = pod(22.dp, 4.dp)
val CoverShape = pod(16.dp, 3.dp)

@Composable fun PodcastTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Orange, onPrimary = Chrome, secondary = TimeBlue, onSecondary = Chrome, background = Background, onBackground = Ink,
            surface = Background, onSurface = Ink, onSurfaceVariant = Muted, surfaceContainer = Raised, surfaceContainerLow = Raised,
            surfaceContainerHigh = Raised, surfaceContainerHighest = Raised, surfaceContainerLowest = Chrome, outline = Hairline, outlineVariant = Hairline,
            inverseSurface = Raised, inverseOnSurface = Ink, inversePrimary = Orange, error = Danger, secondaryContainer = Raised, onSecondaryContainer = Ink
        ),
        shapes = Shapes(extraSmall = PodSmall, small = PodSmall, medium = PodMedium, large = PodLarge, extraLarge = PodLarge),
        content = content
    )
}

// ---- Beans ---------------------------------------------------------------------------------------

/** The icon's bean, dent at the bottom, centred on the origin: 196 units wide, about 130 high. */
private val BeanPath: Path = PathParser().parsePathString(
    "M-98,6 C-100,-42 -56,-66 0,-64 C58,-62 100,-40 98,4 C96,44 66,64 36,60 C18,58 10,44 0,44 C-10,44 -18,58 -36,60 C-66,64 -96,46 -98,6 Z"
).toPath()

/** Draws one bean [width] wide, centred at [center], turned [degrees]. [slim] below 1 thins it without shortening it. */
fun DrawScope.bean(center: Offset, width: Float, degrees: Float, color: Color, slim: Float = 1f) {
    val s = width / 196f
    withTransform({ translate(center.x, center.y); rotate(degrees, Offset.Zero); scale(s, s * slim, Offset.Zero) }) { drawPath(BeanPath, color) }
}

/**
 * Where you are in an episode: the icon's left bean on the time line, its dent toward what is still to come.
 * [cut] is the surface behind it, so the line stops cleanly short of the bean.
 */
fun DrawScope.playhead(center: Offset, height: Float, rtl: Boolean, cut: Color) {
    val turn = if (rtl) 80f else -80f
    bean(center, height * 1.35f, turn, cut)
    bean(center, height, turn, TimeBlue)
}

/** Listening progress outside the full player: the same line and bean, without a handle to drag. */
@Composable fun BeanProgress(fraction: Float, modifier: Modifier = Modifier, bean: Dp = 12.dp, cut: Color = Background) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier) {
        val y = size.height / 2f
        val start = if (rtl) size.width else 0f
        val end = size.width - start
        val at = start + (end - start) * fraction.coerceIn(0f, 1f)
        drawLine(Hairline, Offset(start, y), Offset(end, y), 2.dp.toPx(), StrokeCap.Round)
        drawLine(TimeBlue, Offset(start, y), Offset(at, y), 2.5.dp.toPx(), StrokeCap.Round)
        playhead(Offset(at, y), bean.toPx(), rtl, cut)
    }
}

/** The icon itself, two beans talking, for the empty library. */
@Composable fun BeanMark(modifier: Modifier = Modifier, color: Color = Orange) {
    Canvas(modifier) {
        // Same geometry as design/icon-exploration/round-3/C5-larger.svg (512 units).
        val u = size.minDimension / 512f
        bean(Offset(116 * u, 214 * u), 196 * 1.24f * u, -80f, color)
        bean(Offset(396 * u, 298 * u), 196 * 1.24f * u, 80f, color)
        fun arc(cx: Float, cy: Float, r: Float, start: Float) = drawArc(color, start, 68f, false, Offset((cx - r) * u, (cy - r) * u), Size(2 * r * u, 2 * r * u), style = Stroke(14 * u, cap = StrokeCap.Round))
        arc(186f, 219.6f, 30f, -34f); arc(186f, 219.6f, 56f, -34f)
        arc(326f, 315.6f, 30f, 146f); arc(326f, 315.6f, 56f, 146f)
    }
}

// ---- Glyphs --------------------------------------------------------------------------------------

enum class Mark { Add, Settings, Back, Collapse, Eye, EyeOff, Download, Close, More, Check, Warning, Comment, Sleep, Delete }

/** A drawn icon on a 24-unit grid. Bean details where they help, never where they blur the meaning. */
@Composable fun Glyph(mark: Mark, color: Color = Ink, modifier: Modifier = Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(24.dp)) {
        if (rtl && mark == Mark.Back) scale(-1f, 1f) { drawGlyph(mark, color) } else drawGlyph(mark, color)
    }
}

private fun DrawScope.drawGlyph(mark: Mark, color: Color) {
    val u = size.minDimension / 24f
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun line(x: Float, y: Float, xx: Float, yy: Float, width: Float = 2f) = drawLine(color, p(x, y), p(xx, yy), width * u, StrokeCap.Round)
    fun stroke(width: Float = 2f) = Stroke(width * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (mark) {
        Mark.Add -> { line(12f, 3.5f, 12f, 20.5f, 2.6f); line(3.5f, 12f, 20.5f, 12f, 2.6f) }
        // A mixing desk: three faders whose knobs are beans.
        Mark.Settings -> {
            listOf(5.5f to 15f, 12f to 7.5f, 18.5f to 12.5f).forEach { (x, y) ->
                line(x, 3f, x, 21f, 1.6f)
                bean(p(x, y), 7.4f * u, 0f, color)
            }
        }
        Mark.Back -> { line(19.5f, 12f, 5f, 12f); line(11f, 6f, 5f, 12f); line(11f, 18f, 5f, 12f) }
        Mark.Collapse -> { line(5f, 9f, 12f, 16f, 2.3f); line(19f, 9f, 12f, 16f, 2.3f) }
        // An eye whose pupil is a bean.
        Mark.Eye, Mark.EyeOff -> {
            drawPath(Path().apply { moveTo(2f * u, 12f * u); quadraticTo(12f * u, 2.2f * u, 22f * u, 12f * u); quadraticTo(12f * u, 21.8f * u, 2f * u, 12f * u); close() }, color, style = stroke(1.8f))
            bean(p(12f, 12.3f), 7.6f * u, -18f, color)
            if (mark == Mark.EyeOff) line(4f, 21f, 20f, 3f, 2.1f)
        }
        // An arrow dropping into a pod.
        Mark.Download -> {
            line(12f, 3f, 12f, 14.5f); line(7f, 9.5f, 12f, 14.5f); line(17f, 9.5f, 12f, 14.5f)
            drawPath(Path().apply { moveTo(3.5f * u, 15.5f * u); quadraticTo(12f * u, 24.5f * u, 20.5f * u, 15.5f * u) }, color, style = stroke(2f))
        }
        Mark.Comment -> {
            drawPath(Path().apply { moveTo(6f*u, 4f*u); lineTo(20f*u, 4f*u); quadraticTo(22f*u, 4f*u, 22f*u, 7f*u)
                lineTo(22f*u, 15f*u); quadraticTo(22f*u, 18f*u, 19f*u, 18f*u); lineTo(10f*u, 18f*u)
                lineTo(4f*u, 22f*u); lineTo(4f*u, 17f*u); quadraticTo(2f*u, 17f*u, 2f*u, 14f*u)
                lineTo(2f*u, 7f*u); quadraticTo(2f*u, 4f*u, 6f*u, 4f*u); close() }, color, style = stroke(1.8f))
            line(7f, 9f, 17f, 9f, 1.6f); line(7f, 13f, 14f, 13f, 1.6f)
        }
        Mark.Sleep -> {
            drawPath(Path().apply { moveTo(17f*u, 3f*u); cubicTo(4f*u, -1f*u, -1f*u, 17f*u, 10f*u, 21f*u)
                cubicTo(16f*u, 23f*u, 21f*u, 19f*u, 22f*u, 14f*u)
                cubicTo(13f*u, 18f*u, 8f*u, 7f*u, 17f*u, 3f*u); close() }, color, style = stroke(1.8f))
        }
        Mark.Delete -> {
            line(4f, 6f, 20f, 6f, 1.8f); line(9f, 3f, 15f, 3f, 1.8f)
            drawPath(Path().apply { moveTo(6f*u, 9f*u); lineTo(7f*u, 21f*u); lineTo(17f*u, 21f*u); lineTo(18f*u, 9f*u) }, color, style = stroke(1.8f))
            line(10f, 10f, 10.5f, 17.5f, 1.5f); line(14f, 10f, 13.5f, 17.5f, 1.5f)
        }
        Mark.Close -> { line(6f, 6f, 18f, 18f, 2.2f); line(18f, 6f, 6f, 18f, 2.2f) }
        // Three small beans instead of three dots.
        Mark.More -> { bean(p(4.6f, 12f), 5f * u, -25f, color); bean(p(12f, 12f), 5f * u, 25f, color); bean(p(19.4f, 12f), 5f * u, -25f, color) }
        Mark.Check -> drawPath(Path().apply { moveTo(4.5f * u, 12.5f * u); lineTo(9.6f * u, 17.5f * u); lineTo(19.5f * u, 6.5f * u) }, color, style = stroke(2.4f))
        Mark.Warning -> {
            drawPath(Path().apply { moveTo(12f * u, 3f * u); lineTo(22f * u, 20.5f * u); lineTo(2f * u, 20.5f * u); close() }, color, style = stroke(1.8f))
            line(12f, 9.5f, 12f, 14f, 2.2f); drawCircle(color, 1.25f * u, p(12f, 17.3f))
        }
    }
}

/** One of the icon's beans, talking: marks the current episode. Its waves breathe while audio runs and rest dim when paused. */
@Composable fun SoundWaves(playing: Boolean, modifier: Modifier = Modifier, color: Color = Orange) {
    val transition = rememberInfiniteTransition(label = "waves")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "phase")
    Canvas(modifier.size(16.dp)) {
        val u = size.minDimension / 16f
        for (i in 0..1) {
            val r = (3.8f + i * 3.8f) * u
            // Each arc brightens in turn, outward, like the voice travelling.
            val wave = ((phase - i * .35f) % 1f + 1f) % 1f
            val alpha = if (playing) .35f + .65f * (1f - kotlin.math.abs(2f * wave - 1f)) else .45f
            drawArc(color.copy(alpha = alpha), -40f, 80f, false, Offset(6f * u - r, 8f * u - r), Size(2 * r, 2 * r), style = Stroke(1.8f * u, cap = StrokeCap.Round))
        }
        bean(Offset(3.6f * u, 8f * u), 9.6f * u, -80f, color)
    }
}

// ---- Pod buttons ---------------------------------------------------------------------------------

private fun podPath(size: Size, inset: Float, big: Float, small: Float) = Path().apply {
    addRoundRect(RoundRect(Rect(inset, inset, size.width - inset, size.height - inset), topLeft = CornerRadius(big), topRight = CornerRadius(small), bottomRight = CornerRadius(big), bottomLeft = CornerRadius(small)))
}

/**
 * The outline every primary episode action shares. [progress] fills the outline (download);
 * [spinning] sends a bright segment around it (buffering or a download of unknown size).
 */
private fun DrawScope.podFrame(area: Size, color: Color, width: Float, track: Color?, progress: Float?, spinning: Boolean, phase: Float) {
    val big = area.minDimension * .38f; val small = area.minDimension * .11f
    val path = podPath(area, width / 2f, big, small)
    val style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    track?.let { drawPath(path, it, style = style) }
    if (progress == null && !spinning) { drawPath(path, color, style = style); return }
    val measure = PathMeasure().apply { setPath(path, false) }
    val length = measure.length
    fun segment(from: Float, to: Float) { val out = Path(); measure.getSegment(from, to, out, true); drawPath(out, color, style = style) }
    if (spinning) {
        val start = phase * length; val end = start + length * .28f
        segment(start, min(end, length)); if (end > length) segment(0f, end - length)
    } else segment(0f, length * (progress ?: 0f).coerceIn(0f, 1f))
}

@Composable private fun rememberPhase(active: Boolean): Float {
    if (!active) return 0f
    val transition = rememberInfiniteTransition(label = "spin")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    return phase
}

/**
 * Play/Pause: an orange pod outline with a solid symbol. Sized by [size]; the touch target follows.
 * Pause's two bars are the app's two beans, upright and facing each other: while audio runs, they talk.
 */
@Composable fun PlayPause(playing: Boolean, size: Dp, modifier: Modifier = Modifier, busy: Boolean = false, label: String = if (playing) uiText("Pause", "Pausa") else uiText("Play", "Spela upp"), onClick: () -> Unit) {
    val phase = rememberPhase(busy)
    Box(modifier.size(size).clip(pod(size * .38f, size * .11f)).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = size.toPx()
            val inset = s * .06f
            val frame = Size(s - 2 * inset, s - 2 * inset)
            withTransform({ translate(inset, inset) }) {
                if (playing) drawPath(podPath(frame, 0f, frame.minDimension * .38f, frame.minDimension * .11f), Orange.copy(alpha = .13f))
                podFrame(frame, Orange, max(2.dp.toPx(), s * .036f), if (busy) Orange.copy(alpha = .3f) else null, null, busy, phase)
            }
            if (playing) {
                // Slimmed and exactly upright, so they still read as Pause at row size.
                bean(Offset(s * .37f, s * .5f), s * .39f, -90f, Orange, slim = .68f)
                bean(Offset(s * .63f, s * .5f), s * .39f, 90f, Orange, slim = .68f)
            } else {
                val tri = Path().apply { moveTo(s * .4f, s * .31f); lineTo(s * .71f, s * .5f); lineTo(s * .4f, s * .69f); close() }
                drawPath(tri, Orange); drawPath(tri, Orange, style = Stroke(s * .045f, join = StrokeJoin.Round))
            }
        }
    }
}

/**
 * The episode's primary action before it is local: a blue download arrow in a quiet pod.
 * While downloading, the pod outline fills in blue and the arrow becomes Cancel.
 */
@Composable fun DownloadAction(progress: DownloadProgress?, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val fraction = progress?.takeIf { it.total > 0 }?.let { it.bytes.toFloat() / it.total }
    val phase = rememberPhase(progress != null && fraction == null)
    Box(modifier.size(46.dp).clip(pod(46.dp * .38f, 46.dp * .11f)).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            if (progress == null) podFrame(size, Hairline, 1.6.dp.toPx(), null, null, false, 0f)
            else podFrame(size, TimeBlue, 2.dp.toPx(), TimeBlue.copy(alpha = .22f), fraction, fraction == null, phase)
        }
        if (progress == null) Glyph(Mark.Download, TimeBlue, Modifier.size(18.dp)) else Glyph(Mark.Close, TimeBlue, Modifier.size(14.dp))
    }
}

/** Skip back or forward: a circling arrow with the seconds inside, so the number is the label. */
@Composable fun SkipButton(seconds: Int, forward: Boolean, modifier: Modifier = Modifier, size: Dp = 56.dp, color: Color = Ink, onClick: () -> Unit) {
    val label = (if (AppLanguage.swedish) "${if (forward) "Framåt" else "Bakåt"} $seconds sekunder" else "${if (forward) "Forward" else "Back"} $seconds seconds")
    Box(modifier.size(size).clip(PodMedium).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size * .72f)) {
            val u = this.size.minDimension / 24f
            val draw: DrawScope.() -> Unit = {
                // Gap at the upper left, arrow head at the top pointing into it: ↺.
                drawArc(color, -90f, 292f, false, Offset(4f * u, 4f * u), Size(16f * u, 16f * u), style = Stroke(1.9f * u, cap = StrokeCap.Round))
                val tip = Offset(9.4f * u, 4f * u)
                drawLine(color, tip, Offset(12.6f * u, 1.2f * u), 1.9f * u, StrokeCap.Round)
                drawLine(color, tip, Offset(12.6f * u, 6.8f * u), 1.9f * u, StrokeCap.Round)
            }
            if (forward) scale(-1f, 1f) { draw() } else draw()
        }
        Text("$seconds", color = color, fontSize = (size.value * .2f).sp, fontWeight = FontWeight.SemiBold, style = Figures, modifier = Modifier.padding(top = 1.dp))
    }
}

// ---- Tools ---------------------------------------------------------------------------------------

/** Icon button with on-demand help: a long press names the action without performing it. */
@Composable fun Tool(mark: Mark, label: String, modifier: Modifier = Modifier, tint: Color = Ink, glyph: Dp = 24.dp, caption: String? = null, onClick: () -> Unit) {
    @Suppress("DEPRECATION")
    TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(), tooltip = { PlainTooltip(containerColor = Raised, contentColor = Ink, shape = PodSmall) { Text(label, fontSize = 14.sp) } }, state = rememberTooltipState()) {
        Box(modifier.size(48.dp).clip(PodSmall).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            if (caption == null) Glyph(mark, tint, Modifier.size(glyph))
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Glyph(mark, tint, Modifier.size(20.dp))
                Text(caption, color = tint, style = Figures, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1)
            }
        }
    }
}

/** A short rule that opens a group: the label, a lit orange tick, then a hairline. */
@Composable fun GroupRule(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val y = size.height / 2f
        drawLine(Hairline, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        drawRoundRect(Orange, Offset(0f, y - 1.5.dp.toPx()), Size(18.dp.toPx(), 3.dp.toPx()), CornerRadius(1.5.dp.toPx()))
    }
}

/** How far a notch's curve runs along the cover's edges, outside the notch itself. */
val NotchEar = 6.dp

/**
 * A notch cut from a cover's square corner (the page shows through). It eases into both edges of the
 * cover, so the cover reads as one cut shape rather than art with a label on top.
 */
private class NotchShape(private val topEnd: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val ear = with(density) { NotchEar.toPx() }
        val corner = with(density) { 9.dp.toPx() }
        val w = size.width
        val h = size.height
        // Drawn for the top right corner. The bottom left is the same cut turned half around; RTL mirrors both.
        val right = (layoutDirection == LayoutDirection.Ltr) == topEnd
        fun x(value: Float) = if (right) value else w - value
        fun y(value: Float) = if (topEnd) value else h - value
        return Outline.Generic(Path().apply {
            moveTo(x(0f), y(0f))
            quadraticTo(x(ear), y(0f), x(ear), y(ear))
            lineTo(x(ear), y(h - ear - corner))
            quadraticTo(x(ear), y(h - ear), x(ear + corner), y(h - ear))
            lineTo(x(w - ear), y(h - ear))
            quadraticTo(x(w), y(h - ear), x(w), y(h))
            lineTo(x(w), y(0f))
            close()
        })
    }
}
val CountNotch: Shape = NotchShape(topEnd = true)
val StatusNotch: Shape = NotchShape(topEnd = false)
