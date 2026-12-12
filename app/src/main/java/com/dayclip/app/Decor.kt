package com.dayclip.app

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Символы нарисованы контурами: в шрифтах телефонов таких знаков может не быть. */
enum class Symbol {
    SPARKLE, STAR, CLOUD, MOON, HEART;

    val path: Path by lazy {
        when (this) {
            SPARKLE -> sparkle()
            STAR -> star()
            CLOUD -> cloud()
            MOON -> moon()
            HEART -> heart()
        }
    }
}

private const val SYMBOL_BOX = 24f

private fun sparkle() = Path().apply {
    moveTo(12f, 0f)
    cubicTo(12.8f, 7.6f, 16.4f, 11.2f, 24f, 12f)
    cubicTo(16.4f, 12.8f, 12.8f, 16.4f, 12f, 24f)
    cubicTo(11.2f, 16.4f, 7.6f, 12.8f, 0f, 12f)
    cubicTo(7.6f, 11.2f, 11.2f, 7.6f, 12f, 0f)
    close()
}

private fun star() = Path().apply {
    repeat(10) { index ->
        val radius = if (index % 2 == 0) 12f else 5f
        val angle = -PI / 2 + index * PI / 5
        val x = 12f + radius * cos(angle).toFloat()
        val y = 12.8f + radius * sin(angle).toFloat()
        if (index == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private fun cloud() = Path().apply {
    addOval(Rect(1f, 10f, 11f, 20f))
    addOval(Rect(6f, 4f, 18f, 16f))
    addOval(Rect(14f, 10f, 23f, 20f))
    addRect(Rect(6f, 13f, 19f, 20f))
}

private fun moon() = Path().apply {
    val disc = Path().apply { addOval(Rect(2f, 2f, 22f, 22f)) }
    val shade = Path().apply { addOval(Rect(9f, -1f, 25f, 17f)) }
    op(disc, shade, PathOperation.Difference)
}

private fun heart() = Path().apply {
    moveTo(12f, 22f)
    cubicTo(3f, 15f, 1f, 11f, 1f, 7.5f)
    cubicTo(1f, 4f, 3.6f, 2f, 6.6f, 2f)
    cubicTo(8.8f, 2f, 10.8f, 3.2f, 12f, 5.4f)
    cubicTo(13.2f, 3.2f, 15.2f, 2f, 17.4f, 2f)
    cubicTo(20.4f, 2f, 23f, 4f, 23f, 7.5f)
    cubicTo(23f, 11f, 21f, 15f, 12f, 22f)
    close()
}

internal fun DrawScope.drawSymbol(symbol: Symbol, brush: Brush, alpha: Float = 1f) {
    val factor = size.minDimension / SYMBOL_BOX
    scale(factor, factor, pivot = Offset.Zero) {
        drawPath(symbol.path, brush, alpha = alpha)
    }
}

@Composable
fun SymbolIcon(symbol: Symbol, size: Dp, color: Color, modifier: Modifier = Modifier) {
    val brush = remember(color) { Brush.linearGradient(listOf(color, color)) }
    Canvas(modifier.size(size)) { drawSymbol(symbol, brush) }
}

/** Плавно движущийся перелив: один на элемент, поверх него рисуется текст или символ. */
@Composable
fun rememberHoloBrush(
    periodMillis: Int = 7000,
    width: Float = 700f,
    colors: List<Color> = Ui.holo,
): State<Brush> {
    val transition = rememberInfiniteTransition(label = "holo")
    val shift = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(periodMillis, easing = LinearEasing), RepeatMode.Reverse),
        label = "holoShift",
    )
    return remember(width, colors) {
        derivedStateOf {
            val start = -width * shift.value
            Brush.linearGradient(
                colors = colors,
                start = Offset(start, 0f),
                end = Offset(start + width * 1.6f, width * .6f),
                tileMode = TileMode.Mirror,
            )
        }
    }
}

/**
 * Текст рисуется белым, а перелив накладывается поверх в своём слое: так анимация
 * только перерисовывает картинку и не пересобирает текст каждый кадр.
 */
@Composable
fun HoloText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val brush = rememberHoloBrush()
    Text(
        text,
        style = style.copy(color = Color.White),
        modifier = modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                drawRect(brush.value, blendMode = BlendMode.SrcIn)
            },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun HoloSymbol(symbol: Symbol, size: Dp, modifier: Modifier = Modifier) {
    val brush by rememberHoloBrush(4000, 120f)
    Canvas(modifier.graphicsLayer().size(size)) { drawSymbol(symbol, brush) }
}

private class Floater(
    val symbol: Symbol,
    val x: Float,
    val y: Float,
    val size: Dp,
    val delay: Float,
    val period: Float,
)

private val Floaters = listOf(
    Floater(Symbol.SPARKLE, .08f, .14f, 24.dp, 0f, 6f),
    Floater(Symbol.STAR, .80f, .08f, 15.dp, 2f, 7.5f),
    Floater(Symbol.CLOUD, .55f, .24f, 26.dp, 1.6f, 7.5f),
    Floater(Symbol.MOON, .90f, .42f, 20.dp, 3f, 6f),
    Floater(Symbol.SPARKLE, .04f, .55f, 13.dp, 1f, 5f),
    Floater(Symbol.STAR, .72f, .70f, 20.dp, .4f, 5f),
    Floater(Symbol.CLOUD, .10f, .84f, 20.dp, 2.4f, 6f),
    Floater(Symbol.HEART, .50f, .93f, 14.dp, 1.2f, 6f),
)

/** Фон из медленно парящих символов. Все периоды делят 30 секунд, поэтому цикл бесшовный. */
@Composable
fun FloatingSymbols(modifier: Modifier = Modifier) {
    val color = Ui.floater
    val time = rememberInfiniteTransition(label = "floaters").animateFloat(
        initialValue = 0f,
        targetValue = 30f,
        animationSpec = infiniteRepeatable(tween(30_000, easing = LinearEasing)),
        label = "floatersTime",
    )
    val brush = remember(color) { Brush.linearGradient(listOf(color, color)) }
    // Свой слой: символы двигаются каждый кадр, а экран поверх них при этом не перерисовывается
    Canvas(modifier.graphicsLayer()) {
        Floaters.forEach { item ->
            val wave = sin(2 * PI * (time.value + item.delay) / item.period).toFloat()
            val lift = (wave + 1f) / 2f
            val side = item.size.toPx()
            translate(item.x * size.width, item.y * size.height - lift * 18.dp.toPx()) {
                drawContext.transform.rotate(lift * 8f, Offset(side / 2, side / 2))
                val box = drawContext.size
                drawContext.size = Size(side, side)
                drawSymbol(item.symbol, brush, alpha = .18f + .17f * lift)
                drawContext.size = box
                drawContext.transform.rotate(-lift * 8f, Offset(side / 2, side / 2))
            }
        }
    }
}

/** Строчка-орнамент под заголовком. */
@Composable
fun DecoRow(modifier: Modifier = Modifier) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HoloSymbol(Symbol.SPARKLE, 5.dp)
        HoloSymbol(Symbol.SPARKLE, 11.dp)
        HoloSymbol(Symbol.CLOUD, 12.dp)
        HoloSymbol(Symbol.SPARKLE, 7.dp)
        HoloSymbol(Symbol.STAR, 12.dp)
    }
}

/**
 * Лёгкое зерно, как у киноплёнки. Рисуется под содержимым и один раз,
 * поэтому видео и анимации поверх него ничего не пересчитывают.
 */
fun Modifier.grain(alpha: Float): Modifier = drawWithCache {
    val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
    val random = Random(7)
    val pixels = IntArray(256 * 256) {
        val level = random.nextInt(256)
        (255 shl 24) or (level shl 16) or (level shl 8) or level
    }
    bitmap.setPixels(pixels, 0, 256, 0, 0, 256, 256)
    val brush = ShaderBrush(ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    onDrawBehind { drawRect(brush, alpha = alpha) }
}

