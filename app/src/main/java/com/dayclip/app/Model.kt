package com.dayclip.app

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.res.ResourcesCompat
import java.time.LocalDate
import java.time.LocalDateTime

/** Язык приложения: русский или английский, по языку телефона. */
val isRussian: Boolean get() = java.util.Locale.getDefault().language == "ru"
val AppLocale: java.util.Locale
    get() = if (isRussian) java.util.Locale.forLanguageTag("ru") else java.util.Locale.ENGLISH

data class Clip(
    val id: Long,
    val uri: Uri,
    val name: String,
    /** Точный момент съёмки, берётся из имени файла. */
    val time: LocalDateTime,
    val durationMs: Long,
    val width: Int,
    val height: Int,
) {
    val day: LocalDate get() = time.toLocalDate()
    val is4k: Boolean get() = minOf(width, height) >= 2160
}

enum class VideoFormat(val label: Int) { VERTICAL(R.string.format_vertical), HORIZONTAL(R.string.format_horizontal) }
enum class FitMode(val label: Int) { BLUR(R.string.fit_blur), CROP(R.string.fit_crop) }

enum class VideoMode(val label: Int) { NORMAL(R.string.mode_video), GRID(R.string.mode_grid) }

/** reach: во сколько раз фигура больше кадра, когда полностью его открывает. */
enum class Transition(val label: Int, val symbol: Symbol?, val reach: Float) {
    NONE(R.string.transition_none, null, 0f),
    STAR(R.string.transition_star, Symbol.STAR, 6f),
    HEART(R.string.transition_heart, Symbol.HEART, 3.4f),
    SPARKLE(R.string.transition_sparkle, Symbol.SPARKLE, 9f),
}

enum class TextSize(val label: Int, val factor: Float) {
    SMALL(R.string.size_small, 1f), MEDIUM(R.string.size_medium, 1.3f), LARGE(R.string.size_large, 1.7f),
}
enum class TextPosition(val label: String, val h: Int, val v: Int) {
    TOP_LEFT("↖", -1, 1), TOP_RIGHT("↗", 1, 1), CENTER("●", 0, 0),
    BOTTOM_LEFT("↙", -1, -1), BOTTOM_RIGHT("↘", 1, -1),
}

/**
 * Шрифты подписи. В Drowner и Cethik нет русских букв, поэтому свой текст на русском покажется обычным шрифтом.
 * В Retrogression нет цифр: они подставляются из системного шрифта.
 */
enum class CaptionFont(
    val label: String,
    val res: Int?,
    val cyrillic: Boolean,
    val scale: Float,
    /** Размер цифр и знаков относительно букв: нужен, если цифры подставляются из другого шрифта. */
    val signScale: Float = 1f,
    /** Расстояние между буквами в долях размера шрифта. */
    val tracking: Float = 0f,
) {
    NEUTRAL("", null, true, 1f),
    UNBOUNDED("Unbounded", R.font.unbounded, true, .85f),
    RETROGRESSION("Retrogression", R.font.retrogression, true, 1.5f, signScale = .62f),
    EXPOSURE("Exposure", R.font.exposure, true, 1.1f),
    DROWNER("Drowner", R.font.drowner, false, 1.15f, tracking = .07f),
    CETHIK("Cethik", R.font.cethik, false, 1.35f, tracking = .05f);

    fun typeface(context: Context): Typeface =
        res?.let { ResourcesCompat.getFont(context, it) } ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

data class ExportOptions(
    val format: VideoFormat = VideoFormat.VERTICAL,
    val fit: FitMode = FitMode.BLUR,
    val showDay: Boolean = true,
    val showYear: Boolean = true,
    val showTime: Boolean = true,
    val stampFont: CaptionFont = CaptionFont.NEUTRAL,
    val stampSize: TextSize = TextSize.SMALL,
    val textFont: CaptionFont = CaptionFont.NEUTRAL,
    val textSize: TextSize = TextSize.SMALL,
    val customText: String = "",
    val position: TextPosition = TextPosition.BOTTOM_LEFT,
    val keepAudio: Boolean = true,
    val uhd: Boolean = false,
    val mode: VideoMode = VideoMode.NORMAL,
    val colorStrip: Boolean = false,
    val stopMotion: Boolean = false,
    val floaters: Boolean = false,
    val endCard: Boolean = false,
    val transition: Transition = Transition.NONE,
)

/** Все настройки хранятся на телефоне: аккаунтов и сервера нет. */
class Prefs(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("dayclip", Context.MODE_PRIVATE)

    var clipSeconds: Int
        get() = p.getInt("clipSeconds", 5)
        set(v) = p.edit().putInt("clipSeconds", v).apply()
    var record4k: Boolean
        get() = p.getBoolean("record4k", false)
        set(v) = p.edit().putBoolean("record4k", v).apply()

    var remindersOn: Boolean
        get() = p.getBoolean("remindersOn", true)
        set(v) = p.edit().putBoolean("remindersOn", v).apply()
    var fromHour: Int
        get() = p.getInt("fromHour", 9)
        set(v) = p.edit().putInt("fromHour", v).apply()
    var toHour: Int
        get() = p.getInt("toHour", 22)
        set(v) = p.edit().putInt("toHour", v).apply()
    var everyHours: Int
        get() = p.getInt("everyHours", 1)
        set(v) = p.edit().putInt("everyHours", v).apply()
    var digestOn: Boolean
        get() = p.getBoolean("digestOn", true)
        set(v) = p.edit().putBoolean("digestOn", v).apply()

    fun isMuted(clip: Clip) = clip.name in (p.getStringSet("muted", emptySet()) ?: emptySet())
    fun setMuted(clip: Clip, muted: Boolean) {
        val set = (p.getStringSet("muted", emptySet()) ?: emptySet()).toMutableSet()
        if (muted) set += clip.name else set -= clip.name
        p.edit().putStringSet("muted", set).apply()
    }

    /** Формат, позиция и прочее запоминаются между экспортами, а свой текст у каждого дня свой. */
    fun loadOptions(day: LocalDate) = ExportOptions(
        format = enumOr("format", VideoFormat.VERTICAL),
        fit = enumOr("fit", FitMode.BLUR),
        showDay = p.getBoolean("showDay", p.getBoolean("showDate", true)),
        showYear = p.getBoolean("showYear", p.getBoolean("showDate", true)),
        stampFont = enumOr("stampFont", enumOr("font", CaptionFont.NEUTRAL)),
        stampSize = enumOr("stampSize", TextSize.SMALL),
        textFont = enumOr("textFont", enumOr("font", CaptionFont.NEUTRAL)),
        textSize = enumOr("textSize", TextSize.SMALL),
        showTime = p.getBoolean("showTime", true),
        customText = p.getString("text_$day", "") ?: "",
        position = enumOr("position", TextPosition.BOTTOM_LEFT),
        keepAudio = p.getBoolean("keepAudio", true),
        uhd = p.getBoolean("uhd", false),
        mode = enumOr("mode", VideoMode.NORMAL),
        colorStrip = p.getBoolean("colorStrip", false),
        stopMotion = p.getBoolean("stopMotion", false),
        floaters = p.getBoolean("floaters", false),
        endCard = p.getBoolean("endCard", false),
        transition = enumOr("transition", Transition.NONE),
    )

    fun saveOptions(day: LocalDate, o: ExportOptions) {
        p.edit()
            .putString("format", o.format.name).putString("fit", o.fit.name)
            .putBoolean("showDay", o.showDay)
            .putBoolean("showYear", o.showYear).putBoolean("showTime", o.showTime)
            .putString("stampFont", o.stampFont.name).putString("stampSize", o.stampSize.name)
            .putString("textFont", o.textFont.name).putString("textSize", o.textSize.name)
            .putString("text_$day", o.customText).putString("position", o.position.name)
            .putBoolean("keepAudio", o.keepAudio).putBoolean("uhd", o.uhd)
            .putString("mode", o.mode.name).putBoolean("colorStrip", o.colorStrip)
            .putBoolean("stopMotion", o.stopMotion).putBoolean("floaters", o.floaters)
            .putBoolean("endCard", o.endCard).putString("transition", o.transition.name)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(key: String, default: T): T =
        p.getString(key, null)?.let { s -> enumValues<T>().firstOrNull { it.name == s } } ?: default

    var themeMode: ThemeMode
        get() = enumOr("themeMode", ThemeMode.SYSTEM)
        set(v) = p.edit().putString("themeMode", v.name).apply()
}
