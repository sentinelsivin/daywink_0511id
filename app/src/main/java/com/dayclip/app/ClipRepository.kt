package com.dayclip.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Клипы лежат в общей папке Movies/Daywink/Clips, поэтому переживают удаление приложения.
 * Отдельной базы нет: источник правды это сами файлы, а время съёмки записано в их именах.
 */
object ClipRepository {
    const val CLIPS_PATH = "Movies/Daywink/Clips/"
    const val EXPORT_PATH = "Movies/Daywink/"
    /** Клипы, снятые в первой версии приложения, тоже показываем. */
    private val OLD_CLIPS_PATHS = arrayOf("Movies/Smidge/Clips/", "Movies/Daylet/Clips/", "Movies/Denyok/Clips/", "Movies/Dayclip/Clips/")
    private val nameFormat = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    private val nameRegex = Regex("""clip_(\d{8}_\d{6}).*""")

    private val _clips = MutableStateFlow<List<Clip>>(emptyList())
    val clips: StateFlow<List<Clip>> = _clips

    suspend fun refresh(context: Context) {
        _clips.value = withContext(Dispatchers.IO) { query(context) }
    }

    fun query(context: Context): List<Clip> {
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.ORIENTATION,
        )
        val result = ArrayList<Clip>()
        context.contentResolver.query(
            collection, projection,
            "${MediaStore.Video.Media.RELATIVE_PATH} IN (?, ?, ?, ?, ?)", arrayOf(CLIPS_PATH, *OLD_CLIPS_PATHS), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                val time = parseTime(name) ?: continue
                val id = c.getLong(0)
                val rotated = c.getInt(5) % 180 != 0
                result += Clip(
                    id, ContentUris.withAppendedId(collection, id), name, time,
                    c.getLong(2),
                    // Вертикальное видео хранится как горизонтальное с меткой поворота.
                    if (rotated) c.getInt(4) else c.getInt(3),
                    if (rotated) c.getInt(3) else c.getInt(4),
                )
            }
        }
        return result.sortedBy { it.time }
    }

    fun parseTime(name: String): LocalDateTime? =
        nameRegex.matchEntire(name)?.let {
            runCatching { LocalDateTime.parse(it.groupValues[1], nameFormat) }.getOrNull()
        }

    fun newClipValues(now: LocalDateTime): ContentValues = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "clip_${now.format(nameFormat)}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, CLIPS_PATH)
        put(MediaStore.Video.Media.DATE_TAKEN, now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
    }

    fun forDay(all: List<Clip>, day: LocalDate) = all.filter { it.day == day }
}
