package com.dayclip.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Настроение дня: рожица просыпается вместе с тем, как день наполняется кусочками. */
enum class Mood {
    SLEEPY, AWAKE, HAPPY, WINKING;

    companion object {
        fun of(clips: Int): Mood = when {
            clips == 0 -> SLEEPY
            clips <= 2 -> AWAKE
            clips <= 5 -> HAPPY
            else -> WINKING
        }
    }
}

/** Короткая реакция на нажатие: идут по очереди, спящая рожица всегда пугается. */
private enum class Reaction { WINK, LAUGH, HEARTS, SPIN, SURPRISED }

private val Ink = Color(0xFF0D1A2E)
private val InkBrush = Brush.linearGradient(listOf(Ink, Ink))
private val HeartBrush = Brush.linearGradient(listOf(Color(0xFFE5486B), Color(0xFFE5486B)))
private val BurstBrush = Brush.linearGradient(listOf(Color(0xFFA78BFA), Color(0xFF6C9FE0)))

private fun DrawScope.symbolAt(symbol: Symbol, x: Float, y: Float, side: Float, brush: Brush, alpha: Float = 1f) {
    translate(x - side / 2, y - side / 2) {
        val box = drawContext.size
        drawContext.size = Size(side, side)
        drawSymbol(symbol, brush, alpha)
        drawContext.size = box
    }
}

private fun DrawScope.sparkleEye(x: Float, y: Float, side: Float) = symbolAt(Symbol.SPARKLE, x, y, side, InkBrush)

private fun DrawScope.arc(fromX: Float, fromY: Float, midX: Float, midY: Float, toX: Float, toY: Float, line: Stroke) {
    val path = Path().apply {
        moveTo(fromX, fromY)
        quadraticTo(midX, midY, toX, toY)
    }
    drawPath(path, Ink, style = line)
}

/** Лицо рисуется только контурами. blink от 0 до 1 закрывает глаза. */
internal fun DrawScope.drawFace(mood: Mood, brush: Brush, blink: Float) = drawFace(mood, brush, blink, null)

private fun DrawScope.drawFace(mood: Mood, brush: Brush, blink: Float, reaction: Reaction?) {
    val s = size.minDimension
    val line = Stroke(s * .065f, cap = StrokeCap.Round)
    val eyeY = s * .38f
    val left = s * .3f
    val right = s * .7f
    val closed = blink > .5f
    drawCircle(brush, radius = s / 2)

    fun closedEye(x: Float) = arc(x - s * .1f, eyeY - s * .01f, x, eyeY + s * .09f, x + s * .1f, eyeY - s * .01f, line)
    fun blinkEye(x: Float) = arc(x - s * .09f, eyeY, x, eyeY + s * .02f, x + s * .09f, eyeY, line)
    fun dotEye(x: Float) = drawOval(
        Ink, Offset(x - s * .06f, eyeY - s * .08f), Size(s * .12f, s * .16f),
    )

    when (reaction) {
        Reaction.WINK -> {
            // Если рожица и так подмигивает правым глазом, подмигнёт левым.
            if (mood == Mood.WINKING) {
                arc(s * .2f, s * .4f, s * .3f, s * .28f, s * .4f, s * .4f, line)
                sparkleEye(right, eyeY, s * .3f)
            } else {
                sparkleEye(left, eyeY, s * .3f)
                arc(s * .58f, s * .4f, s * .68f, s * .28f, s * .78f, s * .4f, line)
            }
            arc(s * .25f, s * .62f, s * .5f, s * .9f, s * .75f, s * .62f, line)
            return
        }
        Reaction.LAUGH -> {
            arc(s * .2f, s * .42f, s * .3f, s * .26f, s * .4f, s * .42f, line)
            arc(s * .6f, s * .42f, s * .7f, s * .26f, s * .8f, s * .42f, line)
            val mouth = Path().apply {
                moveTo(s * .26f, s * .57f)
                quadraticTo(s * .5f, s * 1.02f, s * .74f, s * .57f)
                close()
            }
            drawPath(mouth, Ink)
            return
        }
        Reaction.HEARTS -> {
            symbolAt(Symbol.HEART, left, eyeY, s * .27f, HeartBrush)
            symbolAt(Symbol.HEART, right, eyeY, s * .27f, HeartBrush)
            arc(s * .27f, s * .61f, s * .5f, s * .86f, s * .73f, s * .61f, line)
            return
        }
        Reaction.SURPRISED -> {
            drawOval(Ink, Offset(left - s * .075f, eyeY - s * .1f), Size(s * .15f, s * .2f))
            drawOval(Ink, Offset(right - s * .075f, eyeY - s * .1f), Size(s * .15f, s * .2f))
            drawOval(Ink, Offset(s * .43f, s * .62f), Size(s * .14f, s * .17f))
            return
        }
        else -> Unit
    }

    when (mood) {
        Mood.SLEEPY -> {
            closedEye(left)
            closedEye(right)
            arc(s * .42f, s * .68f, s * .5f, s * .71f, s * .58f, s * .68f, line)
            val z = Stroke(s * .035f, cap = StrokeCap.Round)
            val zx = s * .68f
            val zy = s * .1f
            val zs = s * .1f
            val path = Path().apply {
                moveTo(zx, zy)
                lineTo(zx + zs, zy)
                lineTo(zx, zy + zs)
                lineTo(zx + zs, zy + zs)
            }
            drawPath(path, Ink, style = z)
        }
        Mood.AWAKE -> {
            if (closed) {
                blinkEye(left)
                blinkEye(right)
            } else {
                dotEye(left)
                dotEye(right)
            }
            arc(s * .34f, s * .63f, s * .5f, s * .75f, s * .66f, s * .63f, line)
        }
        Mood.HAPPY -> {
            if (closed) {
                blinkEye(left)
                blinkEye(right)
            } else {
                sparkleEye(left, eyeY, s * .28f)
                sparkleEye(right, eyeY, s * .28f)
            }
            arc(s * .27f, s * .61f, s * .5f, s * .86f, s * .73f, s * .61f, line)
        }
        Mood.WINKING -> {
            if (closed) blinkEye(left) else sparkleEye(left, eyeY, s * .3f)
            arc(s * .58f, s * .4f, s * .68f, s * .28f, s * .78f, s * .4f, line)
            arc(s * .25f, s * .62f, s * .5f, s * .9f, s * .75f, s * .62f, line)
        }
    }
}

/**
 * Живая рожица. Моргание и дыхание только перерисовывают её свой слой,
 * поэтому экран вокруг не пересобирается. Лицо всегда светлое и читается в любой теме.
 */
@Composable
fun Smiley(size: Dp, modifier: Modifier = Modifier, mood: Mood = Mood.WINKING) {
    val brush by rememberHoloBrush(5000, 220f, DarkPalette.holo)
    val transition = rememberInfiniteTransition(label = "smiley")
    val blink = transition.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 4200
                0f at 3900
                1f at 3980
                1f at 4080
                0f at 4160
            },
        ),
        label = "blink",
    )
    val breath = transition.animateFloat(
        initialValue = 1f,
        targetValue = if (mood == Mood.SLEEPY) 1.035f else 1.015f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath",
    )
    val pop = remember { Animatable(1f) }
    val spin = remember { Animatable(0f) }
    val burst = remember { Animatable(0f) }
    var reaction by remember { mutableStateOf<Reaction?>(null) }
    var taps by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    var lastMood by remember { mutableStateOf(mood) }
    val bounce = spring<Float>(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)

    // Новое настроение и нажатие дают один и тот же весёлый подскок.
    LaunchedEffect(mood) {
        if (mood != lastMood) {
            lastMood = mood
            pop.snapTo(.75f)
            pop.animateTo(1f, bounce)
        }
    }

    Canvas(
        modifier
            .graphicsLayer {
                val scale = pop.value * breath.value
                scaleX = scale
                scaleY = scale
                rotationZ = spin.value
            }
            .size(size)
            .clickable(remember { MutableInteractionSource() }, null) {
                running?.cancel()
                val next = if (mood == Mood.SLEEPY) Reaction.SURPRISED else CYCLE[taps++ % CYCLE.size]
                reaction = next
                running = scope.launch {
                    launch {
                        pop.snapTo(.82f)
                        pop.animateTo(1f, bounce)
                    }
                    launch {
                        burst.snapTo(0f)
                        burst.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
                        burst.snapTo(0f)
                    }
                    if (next == Reaction.SPIN) {
                        spin.snapTo(0f)
                        spin.animateTo(360f, tween(650, easing = FastOutSlowInEasing))
                        spin.snapTo(0f)
                    } else {
                        delay(850)
                    }
                    reaction = null
                }
            },
    ) {
        drawFace(mood, brush, blink.value, reaction)
        val fly = burst.value
        if (fly > 0f) {
            val s = this.size.minDimension
            val center = s / 2
            for (i in 0 until 7) {
                val angle = i * 2 * PI.toFloat() / 7 + .4f
                val distance = s * (.5f + .55f * fly)
                symbolAt(
                    if (i % 3 == 1) Symbol.HEART else Symbol.SPARKLE,
                    center + cos(angle) * distance,
                    center + sin(angle) * distance,
                    s * .2f * (1f - fly * .4f),
                    BurstBrush,
                    1f - fly,
                )
            }
        }
    }
}

private val CYCLE = listOf(Reaction.WINK, Reaction.LAUGH, Reaction.HEARTS, Reaction.SPIN)

/** Неподвижная рожица для календаря: на экране их может быть много, поэтому без анимации. */
@Composable
fun SmallSmiley(size: Dp, mood: Mood, modifier: Modifier = Modifier) {
    val brush = remember { Brush.linearGradient(DarkPalette.holo) }
    Canvas(modifier.size(size)) { drawFace(mood, brush, 0f) }
}
