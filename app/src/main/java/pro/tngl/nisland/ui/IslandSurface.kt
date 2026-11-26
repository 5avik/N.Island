package pro.tngl.nisland.ui

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import android.view.HapticFeedbackConstants
import kotlinx.coroutines.delay
import pro.tngl.nisland.domain.*
import pro.tngl.nisland.events.*
import pro.tngl.nisland.settings.IslandSettings
import kotlin.math.abs
import kotlin.math.sin

object IslandThemeEngine {
    val ink = Color(0xFFF5F5F5)
    val muted = Color(0xFF8C8C8C)
    val red = Color(0xFFD71921)
    fun accent(s: IslandSettings) = when {
        s.theme == 3 -> red
        s.accent == 1 -> ink
        s.accent == 2 -> muted
        else -> red
    }
}

object IslandAnimationEngine {
    fun duration(settings: IslandSettings) = (25000 / settings.speed.coerceAtLeast(1)).coerceIn(120, 500)
}

private val dotGlyphs = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ:%. ".toList().zip(listOf(
    "0E11131519110E".chunked(2).map { it.toInt(16) },
    "040C040404040E".chunked(2).map { it.toInt(16) },
    "0E11010204081F".chunked(2).map { it.toInt(16) },
    "1E01010E01011E".chunked(2).map { it.toInt(16) },
    "02060A121F0202".chunked(2).map { it.toInt(16) },
    "1F10101E01011E".chunked(2).map { it.toInt(16) },
    "0E10101E11110E".chunked(2).map { it.toInt(16) },
    "1F010204080808".chunked(2).map { it.toInt(16) },
    "0E11110E11110E".chunked(2).map { it.toInt(16) },
    "0E11110F01010E".chunked(2).map { it.toInt(16) },
    "0E11111F111111".chunked(2).map { it.toInt(16) },
    "1E11111E11111E".chunked(2).map { it.toInt(16) },
    "0F10101010100F".chunked(2).map { it.toInt(16) },
    "1E11111111111E".chunked(2).map { it.toInt(16) },
    "1F10101E10101F".chunked(2).map { it.toInt(16) },
    "1F10101E101010".chunked(2).map { it.toInt(16) },
    "0F10101711110F".chunked(2).map { it.toInt(16) },
    "1111111F111111".chunked(2).map { it.toInt(16) },
    "0E04040404040E".chunked(2).map { it.toInt(16) },
    "0702020212120C".chunked(2).map { it.toInt(16) },
    "11121418141211".chunked(2).map { it.toInt(16) },
    "1010101010101F".chunked(2).map { it.toInt(16) },
    "111B1515111111".chunked(2).map { it.toInt(16) },
    "11191513111111".chunked(2).map { it.toInt(16) },
    "0E11111111110E".chunked(2).map { it.toInt(16) },
    "1E11111E101010".chunked(2).map { it.toInt(16) },
    "0E11111115120D".chunked(2).map { it.toInt(16) },
    "1E11111E141211".chunked(2).map { it.toInt(16) },
    "0F10100E01011E".chunked(2).map { it.toInt(16) },
    "1F040404040404".chunked(2).map { it.toInt(16) },
    "1111111111110E".chunked(2).map { it.toInt(16) },
    "11111111110A04".chunked(2).map { it.toInt(16) },
    "11111115151B11".chunked(2).map { it.toInt(16) },
    "11110A040A1111".chunked(2).map { it.toInt(16) },
    "11110A04040404".chunked(2).map { it.toInt(16) },
    "1F01020408101F".chunked(2).map { it.toInt(16) },
    "00000400040000".chunked(2).map { it.toInt(16) },
    "19190204081313".chunked(2).map { it.toInt(16) },
    "00000000000404".chunked(2).map { it.toInt(16) },
    "00000000000000".chunked(2).map { it.toInt(16) }
)).toMap()

@Composable
fun DotText(value: String, color: Color, height: Dp, modifier: Modifier = Modifier) {
    val glyphs = remember(value) { value.uppercase().map { dotGlyphs[it] ?: dotGlyphs.getValue(' ') } }
    val columns = (glyphs.size * 6 - 1).coerceAtLeast(1)
    Canvas(modifier.height(height).width(height * (columns / 8f))
        .semantics { contentDescription = value }) {
        val step = minOf(size.height / 8, size.width / columns)
        val top = (size.height - step * 7) / 2
        glyphs.forEachIndexed { glyph, rows ->
            rows.forEachIndexed { row, bits ->
                for (column in 0..4) {
                    if (bits and (1 shl (4 - column)) != 0) {
                        drawCircle(color, step * .33f,
                            Offset((glyph * 6 + column + .5f) * step, top + (row + .5f) * step))
                    }
                }
            }
        }
    }
}

@Composable
fun IslandSurface(
    frame: IslandFrame,
    settings: IslandSettings,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onCycle: (Int) -> Unit
) {
    val mode = frame.state.mode
    if (mode == IslandMode.Hidden) return
    val expanded = mode == IslandMode.Expanded
    val alert = mode == IslandMode.Alert || frame.primary?.alert == true
    val accent = IslandThemeEngine.accent(settings)
    val view = LocalView.current
    fun feedback(long: Boolean = false) {
        if (settings.haptics > 0) view.performHapticFeedback(
            if (long || settings.haptics >= 75) HapticFeedbackConstants.LONG_PRESS
            else HapticFeedbackConstants.CLOCK_TICK
        )
    }
    val radius by animateDpAsState((if (expanded) maxOf(22, settings.radius) else settings.radius).dp,
        tween(IslandAnimationEngine.duration(settings)), label = "corner radius")
    val shape = RoundedCornerShape(radius)
    val animationTime = IslandAnimationEngine.duration(settings)
    val motion = android.animation.ValueAnimator.areAnimatorsEnabled()
    val visualIndicator = if (settings.theme == 1 && settings.indicator == 0) 2 else settings.indicator
    val alertTransition = remember { Animatable(0f) }
    LaunchedEffect(alert, frame.primary?.id, motion) {
        alertTransition.snapTo(0f)
        if (alert && motion) {
            alertTransition.animateTo(1f, tween(animationTime / 2))
            alertTransition.animateTo(0f, tween(animationTime))
        }
    }
    val outline = when {
        alert -> IslandThemeEngine.red.copy(alpha = .65f + .35f * alertTransition.value)
        settings.theme == 2 -> Color(0xFF242424)
        else -> Color(0xFF404040)
    }
    val currentCycle by rememberUpdatedState(onCycle)
    val currentCollapse by rememberUpdatedState(onCollapse)
    Box(Modifier.fillMaxWidth().clip(shape).background(Color.Black)
        .border(1.dp, outline, shape)
        .animateContentSize(spring(dampingRatio = .88f, stiffness = 520f * settings.speed / 100f))) {
        AnimatedContent(targetState = Triple(mode, frame.primary?.id, frame.secondary?.id),
            transitionSpec = { fadeIn(tween(animationTime)) togetherWith fadeOut(tween(animationTime / 2)) },
            contentKey = { it }, label = "event dissolve") { target ->
            val event = frame.primary?.takeIf { it.id == target.second }
            val secondary = frame.secondary?.takeIf { it.id == target.third }
            val full = target.first == IslandMode.Expanded
            if (event == null) {
                Box(Modifier.fillMaxWidth().height(settings.height.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                        drawCircle(accent, 1.4.dp.toPx(), Offset(size.width * .13f, center.y))
                        drawCircle(Color(0xFF474747), 1.4.dp.toPx(), Offset(size.width * .87f, center.y))
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = settings.height.dp)
                        .combinedClickable(onClick = { feedback(); onExpand() },
                            onLongClick = { feedback(true); onExpand() })
                        .pointerInput(Unit) {
                            var travel = Offset.Zero
                            detectDragGestures(onDragStart = { travel = Offset.Zero }, onDragEnd = {
                                when {
                                    travel.y < -28.dp.toPx() && abs(travel.y) > abs(travel.x) -> currentCollapse()
                                    abs(travel.x) > 38.dp.toPx() -> currentCycle(if (travel.x < 0) 1 else -1)
                                }
                            }) { change, delta -> change.consume(); travel += delta }
                        }.padding(horizontal = settings.padding.dp, vertical = if (full) 10.dp else 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Artwork(event, if (full) 48.dp else 24.dp, accent)
                        Column(Modifier.weight(1f)) {
                            val clock by eventClock(event)
                            val title = if (event.kind == EventKind.TIMER && !event.alert) clockText(event.positionAt(clock), event.rate < 0) else event.title
                            if (settings.theme != 4 && (event.kind == EventKind.TIMER && !event.alert || event.kind == EventKind.BATTERY)) {
                                DotText(title, if (alert) IslandThemeEngine.red else IslandThemeEngine.ink, (19 * settings.scale / 100).dp)
                            } else Text(title, color = IslandThemeEngine.ink, fontFamily = FontFamily.Monospace,
                                fontSize = (12 * settings.scale / 100).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (event.body.isNotBlank() && (full || event.kind != EventKind.MEDIA))
                                Text(event.body, color = IslandThemeEngine.muted, fontSize = 11.sp,
                                    maxLines = if (full) 7 else 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (event.kind == EventKind.MEDIA) Equalizer(event.playing, motion, settings.equalizer, accent)
                        if (!full && event.kind == EventKind.NOTIFICATION)
                            Canvas(Modifier.size(6.dp).semantics { contentDescription = "New notification" }) {
                                drawCircle(accent)
                            }
                        if (secondary != null) {
                            val clock by eventClock(secondary)
                            val label = if (secondary.kind == EventKind.TIMER)
                                clockText(secondary.positionAt(clock), secondary.rate < 0) else "♫"
                            Text(label, color = accent, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        }
                    }
                    if (full || event.kind == EventKind.BATTERY) {
                        val now by eventClock(event)
                        val current = event.positionAt(now)
                        if (event.duration > 0) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                                Segments((current.toFloat() / event.duration).coerceIn(0f, 1f),
                                    if (alert) IslandThemeEngine.red else accent, visualIndicator,
                                    reveal = if (event.kind == EventKind.BATTERY && motion) event.id + event.timestamp else null)
                                if (full && (event.kind == EventKind.MEDIA || event.kind == EventKind.TIMER))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(clockText(current), color = IslandThemeEngine.muted, fontSize = 10.sp)
                                        Text(clockText(event.duration), color = IslandThemeEngine.muted, fontSize = 10.sp)
                                    }
                            }
                        }
                        if (full && event.actions.isNotEmpty()) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
                                event.actions.forEach { action ->
                                    TextButton(onClick = { feedback(); action.run() }) {
                                        Text(action.label, color = IslandThemeEngine.ink, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Artwork(event: IslandEvent, size: Dp, color: Color) {
    val bitmap = event.bitmap
    val icon = event.icon
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), null, Modifier.size(size).clip(RoundedCornerShape(4.dp)))
    } else if (icon != null) {
        Canvas(Modifier.size(size)) {
            drawIntoCanvas { canvas ->
                icon.setBounds(0, 0, this.size.width.toInt(), this.size.height.toInt())
                icon.draw(canvas.nativeCanvas)
            }
        }
    } else {
        val symbol = when (event.kind) {
            EventKind.MEDIA -> "♫"
            EventKind.BATTERY -> "ϟ"
            EventKind.TIMER -> "◴"
            EventKind.CALL -> "↗"
            EventKind.NOTIFICATION, EventKind.SYSTEM -> "▪"
            EventKind.DOWNLOAD -> "↓"
            else -> "◇"
        }
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Text(symbol, color = color, fontFamily = FontFamily.Monospace, fontSize = 20.sp)
        }
    }
}

@Composable
private fun eventClock(event: IslandEvent): State<Long> = produceState(SystemClock.elapsedRealtime(), event.sampledAt, event.rate) {
    value = SystemClock.elapsedRealtime()
    while (event.rate != 0f) {
        delay(250)
        value = SystemClock.elapsedRealtime()
    }
}

fun clockText(ms: Long, roundUp: Boolean = false): String {
    val seconds = (ms + if (roundUp) 999 else 0) / 1000
    val minutes = seconds / 60
    val tail = (seconds % 60).toString().padStart(2, '0')
    return if (minutes >= 60) "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:$tail"
    else "${minutes.toString().padStart(2, '0')}:$tail"
}

@Composable
private fun Equalizer(playing: Boolean, motion: Boolean, variant: Int, color: Color) {
    val phase = if (playing && motion) {
        val transition = rememberInfiniteTransition(label = "equalizer")
        val state = transition.animateFloat(0f, (2 * Math.PI).toFloat(),
            infiniteRepeatable(tween(950, easing = LinearEasing)), label = "phase")
        state
    } else remember { mutableFloatStateOf(0f) }
    Canvas(Modifier.size(32.dp, 22.dp).semantics { contentDescription = if (playing) "Playing" else "Paused" }) {
        val columns = if (variant == 1) 7 else 5
        for (x in 0 until columns) {
            val level = if (playing) 2.7f + sin(phase.value * (if (variant == 2) 2 else 1) + x * 1.16f) * 2f else 1f
            for (y in 0..4) drawCircle(color.copy(alpha = if (y < level) 1f else .20f),
                1.3.dp.toPx(), Offset((x + .5f) * size.width / columns, (4.5f - y) * size.height / 5))
        }
    }
}

@Composable
fun Segments(progress: Float, color: Color, style: Int, reveal: String? = null) {
    val amount = remember(reveal) { Animatable(if (reveal == null) 1f else 0f) }
    LaunchedEffect(reveal) { if (reveal != null) amount.animateTo(1f, tween(300)) }
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val count = if (style == 1) 15 else 24
        val step = size.width / count
        for (i in 0 until count) {
            val visible = abs((i + .5f) / count - .5f) * 2 <= amount.value
            val tint = color.copy(alpha = if (visible && (i + .5f) / count <= progress) 1f else .19f)
            if (style == 2) drawCircle(tint, minOf(step, size.height) * .32f, Offset((i + .5f) * step, center.y))
            else drawRect(tint, Offset(i * step, 0f), androidx.compose.ui.geometry.Size(step * .72f, size.height))
        }
    }
}
