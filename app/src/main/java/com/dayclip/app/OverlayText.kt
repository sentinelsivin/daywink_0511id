package com.dayclip.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.min

/** Подпись кадра: свой текст и отметка времени, у каждой части свой шрифт и размер. */
data class Caption(val custom: String, val stamp: String) {
    val isEmpty: Boolean get() = custom.isEmpty() && stamp.isEmpty()
}

/** Подпись на видео. Один и тот же текст показывается в превью и попадает в готовый файл. */
object OverlayText {
    const val SIZE_RATIO = 0.042f
    const val MARGIN_RATIO = 0.05f
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

    fun caption(time: LocalDateTime, o: ExportOptions): Caption {
        val stamp = listOf(date(time, o), if (o.showTime) time.format(timeFormat) else "")
            .filter { it.isNotEmpty() }.joinToString("  ·  ")
        return Caption(o.customText.trim(), stamp)
    }

    /** Дата всегда цифрами: 04.11 или 04.11.2026. */
    private fun date(time: LocalDateTime, o: ExportOptions): String = listOfNotNull(
        "%02d.%02d".format(time.dayOfMonth, time.monthValue).takeIf { o.showDay },
        time.year.toString().takeIf { o.showYear },
    ).joinToString(".")

    /** Куски подписи из цифр и знаков: их размер подгоняется под буквы шрифта. */
    fun signRanges(text: String, font: CaptionFont): List<IntRange> {
        if (font.signScale == 1f) return emptyList()
        return Regex("[^\\p{L}\\n]+").findAll(text).map { it.range }.toList()
    }

    private class Tracking(private val value: Float) : MetricAffectingSpan() {
        override fun updateDrawState(paint: TextPaint) {
            paint.letterSpacing = value
        }

        override fun updateMeasureState(paint: TextPaint) {
            paint.letterSpacing = value
        }
    }

    /** Возвращает картинку с текстом по размеру надписи или null, если подпись выключена. */
    fun render(context: Context, caption: Caption, o: ExportOptions, frameW: Int, frameH: Int): Bitmap? {
        if (caption.isEmpty) return null
        val base = min(frameW, frameH) * SIZE_RATIO
        val styled = SpannableStringBuilder()
        fun part(text: String, font: CaptionFont, size: TextSize) {
            val start = styled.length
            styled.append(text)
            val end = styled.length
            val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            styled.setSpan(TypefaceSpan(font.typeface(context)), start, end, flags)
            styled.setSpan(AbsoluteSizeSpan((base * font.scale * size.factor).toInt()), start, end, flags)
            styled.setSpan(Tracking(font.tracking), start, end, flags)
            signRanges(text, font).forEach {
                styled.setSpan(RelativeSizeSpan(font.signScale), start + it.first, start + it.last + 1, flags)
            }
        }
        if (caption.custom.isNotEmpty()) part(caption.custom, o.textFont, o.textSize)
        if (caption.custom.isNotEmpty() && caption.stamp.isNotEmpty()) styled.append("\n")
        if (caption.stamp.isNotEmpty()) part(caption.stamp, o.stampFont, o.stampSize)

        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = base
            setShadowLayer(base * 0.14f, 0f, base * 0.05f, Color.argb(190, 0, 0, 0))
        }
        val maxWidth = (frameW * 0.86f).toInt()
        val pad = ceil(base * 0.3f).toInt()
        val width = min(maxWidth, ceil(StaticLayout.getDesiredWidth(styled, paint)).toInt() + 1)
        val align = when (o.position.h) {
            -1 -> Layout.Alignment.ALIGN_NORMAL
            1 -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_CENTER
        }
        val layout = StaticLayout.Builder.obtain(styled, 0, styled.length, paint, width).setAlignment(align).build()
        val bitmap = Bitmap.createBitmap(width + pad * 2, layout.height + pad * 2, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            translate(pad.toFloat(), pad.toFloat())
            layout.draw(this)
        }
        return bitmap
    }
}
