@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.dayclip.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.GaussianBlurWithFrameOverlaid
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.min

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val day: LocalDate, val percent: Int) : ExportState
    data class Done(val day: LocalDate, val uri: Uri) : ExportState
    data class Failed(val day: LocalDate, val message: String) : ExportState
}

object ExportManager {
    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state

    internal var job: Pair<List<Clip>, ExportOptions>? = null
    internal var day: LocalDate = LocalDate.MIN

    internal fun set(s: ExportState) { _state.value = s }
    fun reset() { if (_state.value !is ExportState.Running) _state.value = ExportState.Idle }

    fun start(context: Context, day: LocalDate, clips: List<Clip>, options: ExportOptions) {
        if (_state.value is ExportState.Running) return
        this.day = day
        job = clips to options
        set(ExportState.Running(day, 0))
        ContextCompat.startForegroundService(context, Intent(context, ExportService::class.java))
    }

    fun cancel(context: Context) {
        context.startService(Intent(context, ExportService::class.java).setAction(ExportService.ACTION_CANCEL))
    }
}

/** Сборка идёт в сервисе переднего плана, поэтому не обрывается, если свернуть приложение. */
class ExportService : Service() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Language.wrap(base))
    }

    companion object {
        const val ACTION_CANCEL = "cancel"
        private const val CHANNEL = "export"
        private const val NOTIFICATION_ID = 7
        private const val CARD_MS = 2500L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var tempFile: File? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            transformer?.cancel()
            finish(ExportState.Idle)
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.export_channel), NotificationManager.IMPORTANCE_LOW),
        )
        startForeground(NOTIFICATION_ID, notification(0), type)

        val (clips, options) = ExportManager.job ?: run { stopSelf(); return START_NOT_STICKY }
        scope.launch {
            try {
                run(clips, options)
            } catch (e: Exception) {
                fail(getString(R.string.export_failed, e.message ?: e.javaClass.simpleName))
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun run(clips: List<Clip>, o: ExportOptions) {
        val short = if (o.uhd) 2160 else 1080
        val long = short * 16 / 9
        val w = if (o.format == VideoFormat.VERTICAL) short else long
        val h = if (o.format == VideoFormat.VERTICAL) long else short
        val bitrate = if (o.uhd) 40_000_000 else 14_000_000

        val totalMs = clips.sumOf { it.durationMs }
        // Временный файл плюс копия в галерею: нужно место на оба.
        val needBytes = totalMs / 1000 * (bitrate / 8) * 2 + 50_000_000
        val freeBytes = StatFs(cacheDir.path).availableBytes
        if (freeBytes < needBytes) {
            fail(getString(R.string.no_space, needBytes / 1_000_000, freeBytes / 1_000_000))
            return
        }

        val prefs = Prefs(this)
        val composition = withContext(Dispatchers.IO) {
            if (o.mode == VideoMode.GRID && clips.size >= 2) gridComposition(clips, o, w, h)
            else dayComposition(clips, o, w, h, prefs)
        }

        val out = File(cacheDir, "export.mp4").also { it.delete() }
        tempFile = out
        val t = Transformer.Builder(this)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(
                DefaultEncoderFactory.Builder(this)
                    .setEnableFallback(true)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                    .build(),
            )
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    scope.launch { publish(out, o) }
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    fail(getString(R.string.export_failed, exportException.errorCodeName))
                }
            })
            .build()
        transformer = t
        t.start(composition, out.absolutePath)
        pollProgress(t)
    }

    private fun pollProgress(t: Transformer) {
        val holder = ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                if (transformer !== t) return
                if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val percent = holder.progress.coerceIn(0, 99)
                    ExportManager.set(ExportState.Running(ExportManager.day, percent))
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(percent))
                }
                handler.postDelayed(this, 300)
            }
        })
    }

    private fun dayComposition(clips: List<Clip>, o: ExportOptions, w: Int, h: Int, prefs: Prefs): Composition {
        val colors = clips.map { ClipColors.of(this, it) }
        var startUs = 0L
        val items = ArrayList<EditedMediaItem>()
        clips.forEachIndexed { i, clip ->
            val overlay = dayOverlay(clip, i, colors, startUs, o, w, h)
            startUs += clip.durationMs * 1000
            items += EditedMediaItem.Builder(MediaItem.fromUri(clip.uri))
                .setRemoveAudio(!o.keepAudio || prefs.isMuted(clip))
                .setEffects(Effects(emptyList(), videoEffects(clip, o, w, h, overlay)))
                .build()
        }
        if (o.endCard) items += endCard(clips, colors, w, h)
        val sequence = EditedMediaItemSequence.Builder(items)
            .experimentalSetForceAudioTrack(o.keepAudio)
            .build()
        return Composition.Builder(sequence).build()
    }

    /** Подвижный слой нужен только эффектам. Обычная подпись рисуется один раз и ничего не замедляет. */
    private fun dayOverlay(
        clip: Clip, index: Int, colors: List<Int>, startUs: Long, o: ExportOptions, w: Int, h: Int,
    ): DayOverlay? {
        if (!o.colorStrip && !o.floaters && o.transition == Transition.NONE) return null
        val bitmap = OverlayText.render(this, OverlayText.caption(clip.time, o), o, w, h)
        val margin = min(w, h) * OverlayText.MARGIN_RATIO
        val x = bitmap?.let {
            when (o.position.h) {
                -1 -> margin
                1 -> w - margin - it.width
                else -> (w - it.width) / 2f
            }
        } ?: 0f
        val y = bitmap?.let {
            when (o.position.v) {
                1 -> margin
                -1 -> h - margin * 1.5f - it.height
                else -> (h - it.height) / 2f
            }
        } ?: 0f
        return DayOverlay(
            bitmap, x, y, colors.takeIf { o.colorStrip }, index, o.floaters, o.transition,
            clip.durationMs * 1000, startUs, colors[index], colors.getOrElse(index + 1) { colors[index] },
        )
    }

    private fun endCard(clips: List<Clip>, colors: List<Int>, w: Int, h: Int): EditedMediaItem {
        val file = File(cacheDir, "card.jpg")
        file.outputStream().use { DayPoster.render(this, clips, colors, w, h).compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val item = MediaItem.Builder().setUri(Uri.fromFile(file)).setImageDurationMs(CARD_MS).build()
        return EditedMediaItem.Builder(item)
            .setDurationUs(CARD_MS * 1000)
            .setFrameRate(30)
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)),
                ),
            )
            .build()
    }

    /** День одним кадром: каждый кусочек идёт в своей ячейке, а все вместе играют одновременно. */
    private fun gridComposition(clips: List<Clip>, o: ExportOptions, w: Int, h: Int): Composition {
        val usable = clips.filter { it.durationMs >= 1200 }.ifEmpty { clips }
        val shown = DayPoster.sample(usable, 9)
        val seconds = min(shown.minOf { it.durationMs }, 4000L)
        val n = shown.size
        val across = when {
            n <= 3 -> 1
            n <= 6 -> 2
            else -> 3
        }
        val lines = (n + across - 1) / across
        val rowCount = if (h >= w) lines else across
        val perRow = (0 until rowCount).map { row -> n / rowCount + if (row < n % rowCount) 1 else 0 }
        val cells = ArrayList<RectF>()
        perRow.forEachIndexed { row, count ->
            val cellH = h.toFloat() / rowCount
            val cellW = w.toFloat() / count
            for (i in 0 until count) cells += RectF(i * cellW, row * cellH, (i + 1) * cellW, (row + 1) * cellH)
        }
        val stamp = o.copy(customText = "", showDay = false, showYear = false)
        val sequences = shown.mapIndexed { i, clip ->
            val cw = cells[i].width().toInt() / 2 * 2
            val ch = cells[i].height().toInt() / 2 * 2
            val effects = ArrayList<Effect>()
            effects += Presentation.createForWidthAndHeight(cw, ch, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
            OverlayText.render(this, OverlayText.caption(clip.time, stamp), stamp, cw, ch)?.let { bitmap ->
                val settings = StaticOverlaySettings.Builder()
                    .setBackgroundFrameAnchor(-.9f, -.9f)
                    .setOverlayFrameAnchor(-1f, -1f)
                    .build()
                val overlay: TextureOverlay = BitmapOverlay.createStaticBitmapOverlay(bitmap, settings)
                effects += OverlayEffect(ImmutableList.of(overlay))
            }
            val item = MediaItem.Builder().setUri(clip.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setEndPositionMs(seconds).build(),
                )
                .build()
            EditedMediaItemSequence.Builder(
                EditedMediaItem.Builder(item).setRemoveAudio(true).setEffects(Effects(emptyList(), effects)).build(),
            ).build()
        }
        val settings = object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<androidx.media3.common.util.Size>) =
                androidx.media3.common.util.Size(w, h)

            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                val cell = cells[inputId]
                return StaticOverlaySettings.Builder()
                    .setBackgroundFrameAnchor(cell.centerX() / w * 2 - 1, 1 - cell.centerY() / h * 2)
                    .setOverlayFrameAnchor(0f, 0f)
                    .build()
            }
        }
        return Composition.Builder(sequences).setVideoCompositorSettings(settings).build()
    }

    private fun videoEffects(clip: Clip, o: ExportOptions, w: Int, h: Int, overlay: DayOverlay?): List<Effect> {
        val effects = ArrayList<Effect>()
        if (o.stopMotion) effects += FrameDropEffect.createDefaultFrameDropEffect(8f)
        val outAspect = w.toFloat() / h
        val srcAspect = displayAspect(clip) ?: outAspect
        if (o.fit == FitMode.CROP || abs(srcAspect - outAspect) < 0.02f) {
            effects += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        } else {
            // Кадр другой ориентации: вписываем его целиком, а эффект сам достраивает вокруг размытый фон до размера видео.
            val fitW = if (srcAspect > outAspect) w else even(h * srcAspect)
            val fitH = if (srcAspect > outAspect) even(w / srcAspect) else h
            effects += Presentation.createForWidthAndHeight(fitW, fitH, Presentation.LAYOUT_STRETCH_TO_FIT)
            effects += GaussianBlurWithFrameOverlaid(30f, fitW.toFloat() / w, fitH.toFloat() / h)
            effects += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_STRETCH_TO_FIT)
        }
        if (overlay != null) {
            effects += OverlayEffect(ImmutableList.of<TextureOverlay>(overlay))
            return effects
        }
        OverlayText.render(this, OverlayText.caption(clip.time, o), o, w, h)?.let { bitmap ->
            val margin = min(w, h) * OverlayText.MARGIN_RATIO
            val hSign = o.position.h.toFloat()
            val vSign = o.position.v.toFloat()
            val settings = StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor(hSign * (1 - 2 * margin / w), vSign * (1 - 2 * margin / h))
                .setOverlayFrameAnchor(hSign, vSign)
                .build()
            val overlay: TextureOverlay = BitmapOverlay.createStaticBitmapOverlay(bitmap, settings)
            effects += OverlayEffect(ImmutableList.of(overlay))
        }
        return effects
    }

    private fun even(value: Float) = value.toInt() / 2 * 2

    /** Пропорции с учётом поворота: вертикальное видео часто хранится как горизонтальное с меткой 90°. */
    private fun displayAspect(clip: Clip): Float? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(this, clip.uri)
            val cw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toFloat()
            val ch = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toFloat()
            val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation % 180 != 0) ch / cw else cw / ch
        } finally {
            r.release()
        }
    }.getOrNull()

    private suspend fun publish(file: File, o: ExportOptions) {
        try {
            val uri = withContext(Dispatchers.IO) {
                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss"))
                val tag = if (o.format == VideoFormat.VERTICAL) "9x16" else "16x9"
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "daywink_${ExportManager.day}_${tag}_$stamp.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, ClipRepository.EXPORT_PATH)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val target = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error(getString(R.string.gallery_rejected))
                contentResolver.openOutputStream(target)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                contentResolver.update(target, values, null, null)
                target
            }
            finish(ExportState.Done(ExportManager.day, uri))
        } catch (e: Exception) {
            fail(getString(R.string.not_saved, e.message.orEmpty()))
        }
    }

    private fun fail(message: String) = finish(ExportState.Failed(ExportManager.day, message))

    private fun finish(state: ExportState) {
        transformer = null
        tempFile?.delete()
        ExportManager.job = null
        ExportManager.set(state)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(percent: Int) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_notify)
        .setContentTitle(getString(R.string.building_video))
        .setProgress(100, percent, false)
        .setOngoing(true)
        .setSilent(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    override fun onDestroy() {
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
