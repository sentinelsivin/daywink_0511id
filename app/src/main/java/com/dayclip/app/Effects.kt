@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.dayclip.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.res.ResourcesCompat
import androidx.media3.effect.CanvasOverlay
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Цвет дня: у каждого кусочка свой главный цвет. Считается один раз и запоминается. */
object ClipColors {
    fun of(context: Context, clip: Clip): Int {
        val prefs = context.applicationContext.getSharedPreferences("colors", Context.MODE_PRIVATE)
        if (prefs.contains(clip.name)) return prefs.getInt(clip.name, Color.GRAY)
        val color = runCatching {
            dominant(context.contentResolver.loadThumbnail(clip.uri, Size(96, 96), null))
        }.getOrDefault(Color.GRAY)
        prefs.edit().putInt(clip.name, color).apply()
        return color
    }

    /** Самый заметный оттенок кадра: насыщенные пиксели весят больше серых. */
    private fun dominant(bitmap: Bitmap): Int {
        val bins = 12
        val weight = FloatArray(bins)
        val sumHue = FloatArray(bins)
        val sumSat = FloatArray(bins)
        val sumVal = FloatArray(bins)
        val hsv = FloatArray(3)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.copy(Bitmap.Config.ARGB_8888, false).getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (pixel in pixels) {
            Color.colorToHSV(pixel, hsv)
            val w = .05f + hsv[1] * hsv[2]
            val bin = (hsv[0] / 360f * bins).toInt().coerceIn(0, bins - 1)
            weight[bin] += w
            sumHue[bin] += hsv[0] * w
            sumSat[bin] += hsv[1] * w
            sumVal[bin] += hsv[2] * w
        }
        val best = weight.indices.maxBy { weight[it] }
        val w = weight[best].coerceAtLeast(.001f)
        val saturation = (sumSat[best] / w * 1.35f).coerceIn(0f, 1f)
        val value = (sumVal[best] / w).coerceIn(.35f, .95f)
        return Color.HSVToColor(floatArrayOf(sumHue[best] / w, saturation, value))
    }
}

private class VideoFloater(val symbol: Symbol, val x: Float, val y: Float, val size: Float, val phase: Float, val period: Float)

private val VideoFloaters = listOf(
    VideoFloater(Symbol.SPARKLE, .10f, .16f, .075f, 0f, 6f),
    VideoFloater(Symbol.STAR, .82f, .10f, .05f, 2f, 7.5f),
    VideoFloater(Symbol.CLOUD, .62f, .28f, .09f, 1.6f, 7.5f),
    VideoFloater(Symbol.HEART, .86f, .50f, .055f, 3f, 6f),
    VideoFloater(Symbol.SPARKLE, .08f, .60f, .05f, 1f, 5f),
    VideoFloater(Symbol.STAR, .70f, .72f, .065f, .4f, 5f),
    VideoFloater(Symbol.CLOUD, .16f, .80f, .075f, 2.4f, 6f),
)

private fun symbolPath(symbol: Symbol, side: Float, x: Float, y: Float): Path {
    val matrix = Matrix().apply {
        setScale(side / 24f, side / 24f)
        postTranslate(x, y)
    }
    return Path(symbol.path.asAndroidPath()).apply { transform(matrix) }
}

/** Всё, что меняется поверх кадра: символы, полоска цветов дня, подпись и переход через фигуру. */
class DayOverlay(
    private val caption: Bitmap?,
    private val captionX: Float,
    private val captionY: Float,
    private val strip: List<Int>?,
    private val index: Int,
    private val floaters: Boolean,
    private val transition: Transition,
    private val durationUs: Long,
    private val startUs: Long,
    private val openColor: Int,
    private val closeColor: Int,
) : CanvasOverlay(/* useInputFrameSize= */ true) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var firstFrameUs = -1L

    override fun onDraw(canvas: Canvas, presentationTimeUs: Long) {
        if (firstFrameUs < 0) firstFrameUs = presentationTimeUs
        val localUs = presentationTimeUs - firstFrameUs
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        if (floaters) drawFloaters(canvas, w, h, (startUs + localUs) / 1e6f)
        caption?.let {
            paint.alpha = 255
            canvas.drawBitmap(it, captionX, captionY, paint)
        }
        if (strip != null) drawStrip(canvas, w, h)
        if (transition != Transition.NONE) drawTransition(canvas, w, h, localUs)
    }

    private fun drawFloaters(canvas: Canvas, w: Float, h: Float, seconds: Float) {
        val short = min(w, h)
        paint.color = Color.WHITE
        paint.setShadowLayer(short * .01f, 0f, 0f, Color.argb(90, 0, 0, 0))
        VideoFloaters.forEach { f ->
            val lift = (sin(2 * PI * (seconds + f.phase) / f.period).toFloat() + 1f) / 2f
            val side = f.size * short * 1.3f
            paint.alpha = (120 + 90 * lift).toInt()
            canvas.save()
            canvas.rotate(lift * 12f - 6f, f.x * w + side / 2, f.y * h + side / 2)
            canvas.drawPath(symbolPath(f.symbol, side, f.x * w, f.y * h - lift * short * .035f), paint)
            canvas.restore()
        }
        paint.clearShadowLayer()
    }

    private fun drawStrip(canvas: Canvas, w: Float, h: Float) {
        val colors = strip ?: return
        val short = min(w, h)
        val side = short * .05f
        val height = short * .012f
        val bottom = h - short * .02f
        val gap = if (colors.size > 16) short * .003f else short * .007f
        val width = (w - side * 2 - gap * (colors.size - 1)) / colors.size
        val corner = height / 2
        colors.forEachIndexed { i, color ->
            val x = side + i * (width + gap)
            val active = i == index
            paint.color = color
            paint.alpha = if (active) 255 else 190
            val tall = if (active) height * 1.8f else height
            canvas.drawRoundRect(x, bottom - tall, x + width, bottom, corner, corner, paint)
        }
    }

    private fun drawTransition(canvas: Canvas, w: Float, h: Float, localUs: Long) {
        val opening = localUs.toFloat() / WINDOW_US
        val closing = (durationUs - localUs).toFloat() / WINDOW_US
        val raw = min(opening, closing)
        if (raw >= 1f) return
        val t = raw.coerceIn(0f, 1f)
        val eased = t * t * t
        val side = eased * max(w, h) * transition.reach
        val mask = Path().apply {
            addRect(0f, 0f, w, h, Path.Direction.CW)
            if (side > 1f) addPath(symbolPath(transition.symbol!!, side, (w - side) / 2, (h - side) / 2))
            fillType = Path.FillType.EVEN_ODD
        }
        paint.color = if (opening < closing) openColor else closeColor
        paint.alpha = 255
        canvas.drawPath(mask, paint)
    }

    companion object {
        private const val WINDOW_US = 600_000f
    }
}

/** Постер дня и финальная карточка: один и тот же лист с кадрами, датой и рожицей. */
object DayPoster {
    private const val PAPER = 0xFFF6F5F1.toInt()
    private const val INK = 0xFF16161A.toInt()

    fun render(context: Context, clips: List<Clip>, colors: List<Int>, w: Int, h: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(PAPER)
        val short = min(w, h).toFloat()
        val pad = short * .06f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val day = clips.first().day

        val face = short * .17f
        canvas.save()
        canvas.translate(w - pad - face, pad)
        val brush = Brush.linearGradient(DarkPalette.holo)
        CanvasDrawScope().draw(
            Density(1f), LayoutDirection.Ltr,
            androidx.compose.ui.graphics.Canvas(canvas), ComposeSize(face, face),
        ) { drawFace(Mood.of(clips.size), brush, 0f) }
        canvas.restore()

        paint.color = INK
        paint.typeface = ResourcesCompat.getFont(context, R.font.sexsmith)
        paint.textSize = short * .105f
        val pattern = context.getString(R.string.pattern_long)
        val title = day.format(DateTimeFormatter.ofPattern(pattern, AppLocale))
        val titleY = pad + paint.textSize * .95f
        canvas.drawText(title, pad, titleY, paint)

        paint.typeface = Typeface.MONOSPACE
        paint.textSize = short * .028f
        paint.letterSpacing = .12f
        paint.color = 0xFF74747C.toInt()
        val seconds = clips.sumOf { it.durationMs } / 1000
        val sub = context.getString(R.string.pieces_total, clips.size, "%d:%02d".format(seconds / 60, seconds % 60))
        canvas.drawText(sub.uppercase(AppLocale), pad, titleY + short * .05f, paint)
        paint.letterSpacing = 0f

        val top = max(titleY + short * .09f, pad + face + short * .02f)
        val stripH = short * .02f
        val bottom = h - pad - stripH - short * .05f
        val shown = sample(clips, 16)
        drawGrid(context, canvas, shown, RectF(pad, top, w - pad, bottom), short, paint)

        val gap = short * .006f
        val width = (w - pad * 2 - gap * (colors.size - 1)) / colors.size
        val stripY = bottom + short * .025f
        colors.forEachIndexed { i, color ->
            paint.color = color
            val x = pad + i * (width + gap)
            canvas.drawRoundRect(x, stripY, x + width, stripY + stripH, stripH / 2, stripH / 2, paint)
        }
        paint.color = 0xFF74747C.toInt()
        paint.typeface = Typeface.MONOSPACE
        paint.textSize = short * .024f
        paint.letterSpacing = .12f
        val brand = "DAYWINK"
        canvas.drawText(brand, w - pad - paint.measureText(brand), h - pad * .5f, paint)
        paint.letterSpacing = 0f

        paint.color = 0xFF7C5CE0.toInt()
        val spark = short * .035f
        canvas.drawPath(symbolPath(Symbol.SPARKLE, spark, pad, h - pad * .5f - spark * .8f), paint)
        return bitmap
    }

    private fun drawGrid(context: Context, canvas: Canvas, clips: List<Clip>, area: RectF, short: Float, paint: Paint) {
        val gap = short * .012f
        val n = clips.size
        val cols = (1..min(n, 5)).minBy { c ->
            val rows = ceil(n.toFloat() / c)
            val cw = (area.width() - gap * (c - 1)) / c
            val ch = (area.height() - gap * (rows - 1)) / rows
            abs(ln(cw / ch / .78f))
        }
        val rows = ceil(n.toFloat() / cols).toInt()
        val ch = (area.height() - gap * (rows - 1)) / rows
        clips.forEachIndexed { i, clip ->
            val row = i / cols
            val inRow = if (row == rows - 1) n - row * cols else cols
            val cw = (area.width() - gap * (inRow - 1)) / inRow
            val x = area.left + (i % cols) * (cw + gap)
            val y = area.top + row * (ch + gap)
            val cell = RectF(x, y, x + cw, y + ch)
            runCatching { context.contentResolver.loadThumbnail(clip.uri, Size(640, 640), null) }.getOrNull()?.let { frame ->
                canvas.save()
                val clip4 = Path().apply { addRoundRect(cell, short * .008f, short * .008f, Path.Direction.CW) }
                canvas.clipPath(clip4)
                canvas.drawBitmap(frame, cover(frame, cell), cell, paint)
                canvas.restore()
            }
            paint.color = Color.WHITE
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            paint.textSize = short * .026f
            paint.setShadowLayer(short * .006f, 0f, 0f, Color.argb(180, 0, 0, 0))
            canvas.drawText(clip.time.format(ClipTimeFormat), x + short * .014f, y + ch - short * .016f, paint)
            paint.clearShadowLayer()
        }
    }

    private fun cover(frame: Bitmap, cell: RectF): Rect {
        val cellAspect = cell.width() / cell.height()
        val frameAspect = frame.width.toFloat() / frame.height
        return if (frameAspect > cellAspect) {
            val width = (frame.height * cellAspect).toInt()
            val left = (frame.width - width) / 2
            Rect(left, 0, left + width, frame.height)
        } else {
            val height = (frame.width / cellAspect).toInt()
            val top = (frame.height - height) / 2
            Rect(0, top, frame.width, top + height)
        }
    }

    /** Равномерная выборка: если кусочков много, берём их со всего дня. */
    fun sample(clips: List<Clip>, limit: Int): List<Clip> {
        if (clips.size <= limit) return clips
        return List(limit) { i -> clips[i * (clips.size - 1) / (limit - 1)] }
    }

    fun save(context: Context, bitmap: Bitmap, name: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Daywink/")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error(context.getString(R.string.gallery_rejected))
        resolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 93, it) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }
}
