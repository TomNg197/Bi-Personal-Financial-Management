package vn.mrsbi.handout.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Christmas look (on by default, switch in Settings): falling snow, a string of twinkling bulbs on top,
 * red–green hero cards, and a confetti burst when a fee is marked as collected.
 */
object Noel {
    var enabled by mutableStateOf(true)
    /** Time of the last "collected" tap; the confetti layer plays a burst when it changes. */
    var burstAt by mutableLongStateOf(0L)
    fun celebrate() { if (enabled) burstAt = System.currentTimeMillis() }

    val Red = Color(0xFFC62828)
    val RedLight = Color(0xFFEF5350)
    val Green = Color(0xFF1B7F3B)
    val GreenLight = Color(0xFF43A047)
    val Gold = Color(0xFFF4B400)
    private val bulbs = listOf(Color(0xFFE53935), Color(0xFF43A047), Color(0xFFFFC107), Color(0xFF1E88E5), Color(0xFFEC407A))

    /** Hero cards: red→rose in Christmas mode, otherwise the normal colours. */
    fun hero(normal: List<Color>): List<Color> = if (enabled) listOf(Red, RedLight) else normal
    fun heroAlt(normal: List<Color>): List<Color> = if (enabled) listOf(Green, GreenLight) else normal
    internal fun bulb(i: Int) = bulbs[i % bulbs.size]
}

private class Flake(val x: Float, val speed: Float, val size: Float, val sway: Float, val phase: Float)

/** Soft snow over the whole screen; draws only, never takes touches. */
@Composable
fun NoelSnow(modifier: Modifier = Modifier) {
    val flakes = remember { List(46) { Flake(Random.nextFloat(), 0.035f + Random.nextFloat() * 0.06f, 1.6f + Random.nextFloat() * 3.2f, 6f + Random.nextFloat() * 18f, Random.nextFloat() * 6.28f) } }
    val t by rememberInfiniteTransition(label = "snow").animateFloat(0f, 1000f, infiniteRepeatable(tween(1_000_000, easing = LinearEasing)), label = "t")
    Canvas(modifier.fillMaxSize()) {
        val sec = t
        flakes.forEach { f ->
            val y = ((f.phase / 6.28f + sec * f.speed) % 1f) * (size.height + 20f) - 10f
            val x = f.x * size.width + sin(sec * 0.9f + f.phase) * f.sway
            // nền app sáng → bông tuyết xanh băng nhạt, có lõi trắng và viền mờ để thấy được trên cả nền sáng lẫn tối
            val r = f.size.dp.toPx() / 2f
            drawCircle(Color(0xFF8FB8E0).copy(alpha = 0.55f), radius = r + 1.5f, center = Offset(x, y))
            drawCircle(Color.White.copy(alpha = 0.95f), radius = r * 0.6f, center = Offset(x, y))
        }
    }
}

/** A wire of twinkling bulbs with a small greeting, used as a slim top bar. */
@Composable
fun NoelLights(modifier: Modifier = Modifier) {
    val tw by rememberInfiniteTransition(label = "tw").animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "tw")
    Box(modifier.fillMaxWidth().height(44.dp).background(Brush.horizontalGradient(listOf(Noel.Red.copy(alpha = .10f), Noel.Green.copy(alpha = .10f))))) {
        Canvas(Modifier.fillMaxSize()) {
            val n = (size.width / 26.dp.toPx()).toInt().coerceAtLeast(6)
            val wire = Path().apply {
                moveTo(0f, 6f)
                for (i in 0..n) { val x = size.width * i / n; quadraticTo(x - size.width / n / 2f, 16.dp.toPx(), x, 6f) }
            }
            drawPath(wire, Color(0xFF3E4A3D).copy(alpha = .55f), style = Stroke(1.4f))
            for (i in 0 until n) {
                val x = size.width * (i + .5f) / n
                val y = 12.dp.toPx()
                val on = ((tw * 3f + i * 0.37f) % 1f) < 0.62f
                val c = Noel.bulb(i)
                if (on) drawCircle(c.copy(alpha = .28f), radius = 9.dp.toPx() / 2f + 4f, center = Offset(x, y + 5f))
                drawRoundRect(Color(0xFF5D6B5C), topLeft = Offset(x - 2.5f, y - 3f), size = Size(5f, 5f))
                drawOval(if (on) c else c.copy(alpha = .35f), topLeft = Offset(x - 4.dp.toPx() / 2f - 1f, y), size = Size(4.dp.toPx() + 2f, 7.dp.toPx()))
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 3.dp)) {
            Text("Giáng sinh an lành 🎄", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Noel.Red)
        }
    }
}

private class Bit(val angle: Float, val speed: Float, val color: Color, val spin: Float, val w: Float)

/** Confetti burst from the middle-bottom of the screen for ~1.6 s after [Noel.celebrate]. */
@Composable
fun NoelConfetti(modifier: Modifier = Modifier) {
    val at = Noel.burstAt
    if (at == 0L || !Noel.enabled) return
    val bits = remember(at) {
        val colors = listOf(Noel.Red, Noel.GreenLight, Noel.Gold, Color.White, Color(0xFF1E88E5), Color(0xFFEC407A))
        List(70) { Bit((-PI / 2 + (Random.nextFloat() - .5f) * 1.9f).toFloat(), 0.9f + Random.nextFloat() * 1.1f, colors[it % colors.size], Random.nextFloat() * 720f - 360f, 5f + Random.nextFloat() * 6f) }
    }
    var elapsed by remember(at) { mutableStateOf(0f) }
    LaunchedEffect(at) {
        val start = withFrameMillis { it }
        while (elapsed < 1.6f) { elapsed = (withFrameMillis { it } - start) / 1000f }
    }
    if (elapsed >= 1.6f) return
    Canvas(modifier.fillMaxSize()) {
        val origin = Offset(size.width / 2f, size.height * .82f)
        val g = size.height * 0.9f
        bits.forEach { b ->
            val v = b.speed * size.height * 0.95f
            val x = origin.x + cos(b.angle) * v * elapsed
            val y = origin.y + sin(b.angle) * v * elapsed + 0.5f * g * elapsed * elapsed
            val a = (1f - elapsed / 1.6f).coerceIn(0f, 1f)
            rotate(b.spin * elapsed, pivot = Offset(x, y)) {
                drawRect(b.color.copy(alpha = a), topLeft = Offset(x - b.w / 2f, y - b.w), size = Size(b.w, b.w * 2f))
            }
        }
    }
}
