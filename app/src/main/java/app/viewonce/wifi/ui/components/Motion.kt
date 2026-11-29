package app.viewonce.wifi.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.viewonce.wifi.ui.theme.AppTheme
import app.viewonce.wifi.ui.theme.Emerald
import app.viewonce.wifi.ui.theme.Mint
import app.viewonce.wifi.ui.theme.Teal

/** Springy press feedback (Material 3 Expressive style). No-op when motion is off. */
fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float = 0.94f): Modifier = composed {
    val motion = AppTheme.motion
    val isPressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (isPressed && motion) pressed else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    graphicsLayer { scaleX = s; scaleY = s }
}

/**
 * The Share "broadcast orb": a glowing gradient button with radio-wave rings expanding out of it.
 * While [loading], a bright arc spins around it instead.
 */
@Composable
fun SignalOrb(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 176.dp,
    enabled: Boolean = true,
    loading: Boolean = false,
    sublabel: String? = null,
) {
    val motion = AppTheme.motion
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val glow = AppTheme.extra.glow
    val t = rememberInfiniteTransition(label = "orb")
    val wave by if (motion && enabled) t.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "wave")
    else remember { androidx.compose.runtime.mutableFloatStateOf(0.35f) }
    val breathe by if (motion && enabled && !loading) t.animateFloat(1f, 1.035f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
    else remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val spin by if (motion && loading) t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "spin")
    else remember { androidx.compose.runtime.mutableFloatStateOf(0f) }

    Box(modifier.size(size * 1.6f), contentAlignment = Alignment.Center) {
        // Radio waves
        Canvas(Modifier.fillMaxSize()) {
            val base = size.toPx() / 2f
            val maxR = this.size.minDimension / 2f
            if (enabled) {
                for (i in 0 until 3) {
                    val p = ((wave + i / 3f) % 1f)
                    val r = base + (maxR - base) * p
                    drawCircle(glow.copy(alpha = (1f - p) * 0.45f), radius = r, style = Stroke(width = 2.dp.toPx()))
                }
                drawCircle(
                    Brush.radialGradient(listOf(glow.copy(alpha = 0.35f), Color.Transparent), radius = base * 1.45f),
                    radius = base * 1.45f,
                )
            }
        }
        // Orb
        Box(
            Modifier
                .size(size)
                .scale(breathe)
                .pressScale(interaction, 0.92f)
                .clip(CircleShape)
                .background(
                    if (enabled) Brush.linearGradient(listOf(AppTheme.extra.orbStart, AppTheme.extra.orbEnd), start = Offset.Zero, end = Offset.Infinite)
                    else Brush.linearGradient(listOf(Color(0xFF5B6B72), Color(0xFF3A474E)))
                )
                .border(2.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                .clickable(interaction, indication = null, enabled = enabled && !loading, role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress); onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = 4.dp.toPx()
                    rotate(spin) {
                        drawArc(Color.White, -90f, 100f, false, Offset(w * 2, w * 2), Size(this.size.width - w * 4, this.size.height - w * 4), style = Stroke(w, cap = StrokeCap.Round))
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.24f))
                Text(
                    label,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp),
                )
                sublabel?.let {
                    Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/** Dark brand surface with slowly drifting signal arcs. */
@Composable
fun HeroBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val extra = AppTheme.extra
    val motion = AppTheme.motion
    val t = rememberInfiniteTransition(label = "hero")
    val drift by if (motion) t.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "drift")
    else remember { androidx.compose.runtime.mutableFloatStateOf(0.2f) }
    Box(
        modifier
            .background(extra.heroBrush)
            .drawBehind {
                // Concentric "signal" arcs from the top-right corner, slowly expanding.
                val origin = Offset(size.width * 0.92f, size.height * 0.05f)
                val step = size.maxDimension / 7f
                for (i in 0 until 9) {
                    val r = step * (i + drift)
                    drawCircle(Color.White.copy(alpha = 0.055f * (1f - i / 9f)), radius = r, center = origin, style = Stroke(1.5.dp.toPx()))
                }
                drawCircle(
                    Brush.radialGradient(listOf(extra.glow.copy(alpha = 0.22f), Color.Transparent), center = Offset(size.width * 0.15f, size.height), radius = size.maxDimension * 0.7f),
                    radius = size.maxDimension * 0.7f, center = Offset(size.width * 0.15f, size.height),
                )
            },
        content = content,
    )
}

/** A bright "comet" that travels around the card edge, like a scanner sweeping the QR. */
fun Modifier.scanBorder(width: Dp = 3.dp, radius: Dp = 32.dp): Modifier = composed {
    val motion = AppTheme.motion
    val glow = AppTheme.extra.glow
    val data = AppTheme.extra.data
    val t = rememberInfiniteTransition(label = "scan")
    val pos by if (motion) t.animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "pos")
    else remember { androidx.compose.runtime.mutableFloatStateOf(0.1f) }
    drawBehind {
        val stroke = width.toPx()
        val path = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    stroke / 2, stroke / 2, size.width - stroke / 2, size.height - stroke / 2,
                    androidx.compose.ui.geometry.CornerRadius(radius.toPx()),
                )
            )
        }
        drawPath(path, glow.copy(alpha = 0.22f), style = Stroke(stroke))
        val pm = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, false) }
        val len = pm.length
        val seg = len * 0.22f
        val from = len * pos
        val out = androidx.compose.ui.graphics.Path()
        if (from + seg <= len) pm.getSegment(from, from + seg, out, true)
        else { pm.getSegment(from, len, out, true); pm.getSegment(0f, from + seg - len, out, true) }
        drawPath(out, Brush.linearGradient(listOf(data, glow)), style = Stroke(stroke * 1.6f, cap = StrokeCap.Round))
    }
}

/** Success "burst": rings fly out once, used on the Restored screen. */
@Composable
fun SuccessBurst(color: Color, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val motion = AppTheme.motion
    val progress = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { if (motion) progress.animateTo(1f, tween(1200, easing = FastOutSlowInEasing)) }
    val pop by animateFloatAsState(
        if (progress.value > 0.05f || !motion) 1f else 0.4f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "pop",
    )
    Box(modifier.size(200.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val p = progress.value
            for (i in 0 until 3) {
                val q = (p - i * 0.15f).coerceIn(0f, 1f)
                if (q <= 0f || q >= 1f) continue
                drawCircle(color.copy(alpha = (1f - q) * 0.5f), radius = this.size.minDimension / 2f * (0.45f + 0.55f * q), style = Stroke(3.dp.toPx()))
            }
            drawCircle(color.copy(alpha = 0.14f), radius = this.size.minDimension * 0.33f)
        }
        Box(Modifier.scale(pop), contentAlignment = Alignment.Center, content = content)
    }
}

/** Fade + rise entrance for list items and cards (instant when motion is off). */
fun Modifier.enterRise(delayMs: Int = 0): Modifier = composed {
    val motion = AppTheme.motion
    val a = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (motion) { kotlinx.coroutines.delay(delayMs.toLong()); a.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
    }
    graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 24.dp.toPx()
    }
}

/** Small looping "live" ripple behind a dot. */
@Composable
fun LiveDot(color: Color, modifier: Modifier = Modifier, dot: Dp = 8.dp) {
    val motion = AppTheme.motion
    val t = rememberInfiniteTransition(label = "live")
    val p by if (motion) t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400), initialStartOffset = StartOffset(0)), label = "p")
    else remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    Box(modifier.size(dot * 3), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(color.copy(alpha = (1f - p) * 0.5f), radius = dot.toPx() / 2 + (this.size.minDimension / 2 - dot.toPx() / 2) * p)
            drawCircle(color, radius = dot.toPx() / 2)
        }
    }
}

/**
 * The View-Once mark: a 3/4 timer ring (the missing quarter = time-limited, the mint dot = where
 * time runs out) around a Wi-Fi signal, on the night→teal brand gradient. Same geometry as the
 * launcher icon (res/drawable/ic_launcher_*.xml).
 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 40.dp, onDark: Boolean = true) {
    val extra = AppTheme.extra
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val c = Offset(s / 2, s / 2)
        drawRoundRect(
            Brush.linearGradient(listOf(extra.heroStart, extra.heroMid, extra.heroEnd), start = Offset.Zero, end = Offset(s, s)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.3f),
            alpha = if (onDark) 1f else 1f,
        )
        drawRoundRect(
            Brush.radialGradient(listOf(extra.glow.copy(alpha = 0.35f), Color.Transparent), center = Offset(s * 0.2f, s * 0.85f), radius = s * 0.7f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.3f),
        )
        val r = s * 0.30f
        val w = s * 0.075f
        drawArc(Color.White, -90f, 270f, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(w, cap = StrokeCap.Round))
        drawCircle(extra.glow, radius = s * 0.062f, center = Offset(c.x - r, c.y))
        val wc = Offset(c.x, c.y + s * 0.10f)
        drawCircle(Color.White, radius = s * 0.045f, center = wc)
        for (rr in listOf(s * 0.105f, s * 0.18f)) {
            drawArc(Color.White, 225f, 90f, false, Offset(wc.x - rr, wc.y - rr), Size(rr * 2, rr * 2), style = Stroke(s * 0.05f, cap = StrokeCap.Round))
        }
    }
}

/** Pulsing radio waves on their own (used behind the logo on the welcome screen). */
@Composable
fun SignalOrbHalo(modifier: Modifier = Modifier) {
    val motion = AppTheme.motion
    val glow = AppTheme.extra.glow
    val t = rememberInfiniteTransition(label = "halo")
    val wave by if (motion) t.animateFloat(0f, 1f, infiniteRepeatable(tween(2800, easing = LinearEasing)), label = "w")
    else remember { androidx.compose.runtime.mutableFloatStateOf(0.4f) }
    Canvas(modifier.fillMaxSize()) {
        val base = this.size.minDimension * 0.28f
        val maxR = this.size.minDimension / 2f
        for (i in 0 until 3) {
            val p = (wave + i / 3f) % 1f
            drawCircle(glow.copy(alpha = (1f - p) * 0.5f), radius = base + (maxR - base) * p, style = Stroke(2.dp.toPx()))
        }
    }
}
