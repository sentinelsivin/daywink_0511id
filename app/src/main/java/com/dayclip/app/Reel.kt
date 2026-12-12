package com.dayclip.app

import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlin.math.min

/** Цельный ролик дня: один плеер проигрывает кусочки подряд и сообщает, какой сейчас идёт. */
class ReelController(context: Context, soundOn: Boolean) {
    val player: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        repeatMode = Player.REPEAT_MODE_ALL
        volume = if (soundOn) 1f else 0f
        playWhenReady = true
    }
    var index by mutableIntStateOf(0)
        private set
    var aspect by mutableFloatStateOf(9f / 16f)
        private set
    var playing by mutableStateOf(true)
        private set
    var sound by mutableStateOf(soundOn)
        private set

    /** Читается только при рисовании шкалы, поэтому экран не пересобирается. */
    var progress by mutableFloatStateOf(0f)

    init {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                index = player.currentMediaItemIndex
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width.toFloat() / videoSize.height
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        })
    }

    fun load(uris: List<Uri>) {
        player.setMediaItems(uris.map { MediaItem.fromUri(it) })
        player.prepare()
        index = player.currentMediaItemIndex
    }

    fun toggle() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun toggleSound() {
        sound = !sound
        player.volume = if (sound) 1f else 0f
    }

    fun seek(i: Int) {
        player.seekTo(i, 0)
        player.play()
    }

    fun tick() {
        val duration = player.duration
        progress = if (duration > 0) player.currentPosition.toFloat() / duration else 0f
    }
}

@Composable
fun rememberReel(uris: List<Uri>, soundOn: Boolean = false): ReelController {
    val context = LocalContext.current
    val reel = remember { ReelController(context, soundOn) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var resume = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    resume = reel.player.playWhenReady
                    reel.player.pause()
                }
                Lifecycle.Event.ON_RESUME -> if (resume) reel.player.play()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            reel.player.release()
        }
    }
    LaunchedEffect(uris) { reel.load(uris) }
    LaunchedEffect(reel) {
        while (true) {
            if (reel.playing) reel.tick()
            delay(80)
        }
    }
    return reel
}

/** Видео с подписью поверх. TextureView живёт внутри экрана, поэтому его можно обрезать и анимировать. */
@Composable
fun ReelView(
    reel: ReelController,
    caption: Caption,
    o: ExportOptions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier.clickable(remember { MutableInteractionSource() }, null) { reel.toggle() },
        contentAlignment = Alignment.Center,
    ) {
        val fitHeight = min(maxHeight.value, maxWidth.value / reel.aspect)
        val fitWidth = fitHeight * reel.aspect
        Box(Modifier.size(fitWidth.dp, fitHeight.dp).clip(Sharp).background(Color.Black)) {
            AndroidView(
                factory = { TextureView(it).also { view -> reel.player.setVideoTextureView(view) } },
                modifier = Modifier.fillMaxSize(),
            )
            CaptionOverlay(caption, o, min(fitWidth, fitHeight))
        }
        if (!reel.playing) {
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(Color(0x88000000)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.PlayArrow, stringResource(R.string.play), tint = Color.White, modifier = Modifier.size(32.dp))
            }
        }
    }
}

/** Шкала: столько штучек, сколько снято кусочков. Одна рисовка на все, сколько бы их ни было. */
@Composable
fun PieceBar(reel: ReelController, count: Int, modifier: Modifier = Modifier) {
    val track = Ui.hairline
    val fillA = Ui.accentSoft
    val fillB = Ui.violet
    Canvas(
        modifier
            .fillMaxWidth()
            .height(26.dp)
            .pointerInput(count) {
                detectTapGestures { offset ->
                    if (count > 0) reel.seek((offset.x / size.width * count).toInt().coerceIn(0, count - 1))
                }
            },
    ) {
        val pieces = count.coerceAtLeast(1)
        val gap = (if (pieces > 24) 2.dp else 4.dp).toPx()
        val height = 7.dp.toPx()
        val top = (size.height - height) / 2
        val width = (size.width - gap * (pieces - 1)) / pieces
        val corner = CornerRadius(2.dp.toPx())
        val fill = Brush.horizontalGradient(listOf(fillA, fillB), 0f, size.width)
        for (i in 0 until pieces) {
            val x = i * (width + gap)
            drawRoundRect(track, Offset(x, top), Size(width, height), corner)
            val part = when {
                count == 0 -> 0f
                i < reel.index -> 1f
                i == reel.index -> reel.progress.coerceIn(0f, 1f)
                else -> 0f
            }
            if (part > 0f) drawRoundRect(fill, Offset(x, top), Size(width * part, height), corner)
        }
    }
}

private val fontFamilies = HashMap<CaptionFont, FontFamily>()

val CaptionFont.family: FontFamily
    get() = fontFamilies.getOrPut(this) { res?.let { FontFamily(Font(it)) } ?: FontFamily.SansSerif }

/** Подпись поверх кадра. Размеры считаются от короткой стороны, как и в готовом видео. */
@Composable
fun CaptionOverlay(caption: Caption, o: ExportOptions, shortDp: Float) {
    if (caption.isEmpty) return
    val density = LocalDensity.current
    val alignment = when (o.position) {
        TextPosition.TOP_LEFT -> Alignment.TopStart
        TextPosition.TOP_RIGHT -> Alignment.TopEnd
        TextPosition.CENTER -> Alignment.Center
        TextPosition.BOTTOM_LEFT -> Alignment.BottomStart
        TextPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
    }
    val base = shortDp * OverlayText.SIZE_RATIO
    val styled = buildAnnotatedString {
        fun part(text: String, font: CaptionFont, size: TextSize) {
            val start = length
            val fontSize = with(density) { (base * font.scale * size.factor).dp.toSp() }
            withStyle(
                SpanStyle(
                    fontFamily = font.family,
                    fontSize = fontSize,
                    fontWeight = if (font.res == null) FontWeight.Medium else FontWeight.Normal,
                    letterSpacing = font.tracking.em,
                ),
            ) { append(text) }
            OverlayText.signRanges(text, font).forEach {
                addStyle(SpanStyle(fontSize = fontSize * font.signScale), start + it.first, start + it.last + 1)
            }
        }
        if (caption.custom.isNotEmpty()) part(caption.custom, o.textFont, o.textSize)
        if (caption.custom.isNotEmpty() && caption.stamp.isNotEmpty()) append("\n")
        if (caption.stamp.isNotEmpty()) part(caption.stamp, o.stampFont, o.stampSize)
    }
    Box(Modifier.fillMaxSize().padding((shortDp * OverlayText.MARGIN_RATIO).dp), contentAlignment = alignment) {
        Text(
            styled,
            style = TextStyle(
                color = Color.White,
                shadow = Shadow(Color(0xBE000000), blurRadius = 4f),
                textAlign = when (o.position.h) {
                    -1 -> TextAlign.Start
                    1 -> TextAlign.End
                    else -> TextAlign.Center
                },
            ),
        )
    }
}

/** Настройки подписи: одни и те же на главной, в камере и в экспорте. Время и свой текст настраиваются отдельно. */
@Composable
fun CaptionEditor(o: ExportOptions, onChange: (ExportOptions) -> Unit) {
    Column {
        SectionTitle(Symbol.STAR, stringResource(R.string.time_and_date))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(R.string.time), o.showTime, Modifier.weight(1f)) { onChange(o.copy(showTime = !o.showTime)) }
            Choice(stringResource(R.string.day), o.showDay, Modifier.weight(1.6f)) { onChange(o.copy(showDay = !o.showDay)) }
            Choice(stringResource(R.string.year), o.showYear, Modifier.weight(1f)) { onChange(o.copy(showYear = !o.showYear)) }
        }
        FontRow(o.stampFont, null) { onChange(o.copy(stampFont = it)) }
        SizeRow(o.stampSize) { onChange(o.copy(stampSize = it)) }

        SectionTitle(Symbol.HEART, stringResource(R.string.own_text))
        OutlinedTextField(
            o.customText, { onChange(o.copy(customText = it)) },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.own_text)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        FontRow(o.textFont, R.string.text_font_note) { onChange(o.copy(textFont = it)) }
        SizeRow(o.textSize) { onChange(o.copy(textSize = it)) }

        SectionTitle(Symbol.SPARKLE, stringResource(R.string.where_to_show))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextPosition.entries.forEach { p ->
                PositionChoice(p, o.position == p, Modifier.weight(1f)) { onChange(o.copy(position = p)) }
            }
        }
    }
}

@Composable
private fun FontRow(selected: CaptionFont, note: Int?, onChange: (CaptionFont) -> Unit) {
    Tag(stringResource(R.string.font), Modifier.padding(top = 14.dp, bottom = 8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CaptionFont.entries.forEach { f ->
            val label = if (f.res == null) stringResource(R.string.font_neutral) else f.label
            Choice(label, selected == f, font = f.family) { onChange(f) }
        }
    }
    if (note != null && isRussian && !selected.cyrillic) {
        Text(stringResource(note), Modifier.padding(top = 6.dp), color = Ui.muted, fontSize = 12.sp)
    }
}

@Composable
private fun SizeRow(selected: TextSize, onChange: (TextSize) -> Unit) {
    Tag(stringResource(R.string.size), Modifier.padding(top = 14.dp, bottom = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextSize.entries.forEach { s ->
            Choice(stringResource(s.label), selected == s, Modifier.weight(1f)) { onChange(s) }
        }
    }
}

@Composable
private fun PositionChoice(p: TextPosition, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val line = if (selected) Color.White else Ui.muted
    val background = if (selected) Ui.accent else Ui.surface2
    Box(
        modifier.clip(Sharp).background(background).clickable(onClick = onClick).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(30.dp, 22.dp)) {
            val stroke = 1.5.dp.toPx()
            drawRoundRect(line, style = Stroke(stroke), cornerRadius = CornerRadius(2.dp.toPx()))
            val barW = size.width * .42f
            val barH = 3.dp.toPx()
            val pad = 4.dp.toPx()
            val x = when (p.h) {
                -1 -> pad
                1 -> size.width - pad - barW
                else -> (size.width - barW) / 2
            }
            val y = when (p.v) {
                1 -> pad
                -1 -> size.height - pad - barH
                else -> (size.height - barH) / 2
            }
            drawRect(line, Offset(x, y), Size(barW, barH))
        }
    }
}

@Composable
fun SwitchRow(text: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 16.sp)
        Switch(value, onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptionSheet(o: ExportOptions, onChange: (ExportOptions) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Ui.surface1,
        shape = Sharp,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            HoloText(stringResource(R.string.caption), androidx.compose.material3.MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.caption_hint), color = Ui.muted, fontSize = 13.sp)
            CaptionEditor(o, onChange)
        }
    }
}
