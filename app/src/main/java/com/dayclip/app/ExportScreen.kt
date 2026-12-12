package com.dayclip.app

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.min

private enum class ExportTab(val label: Int) {
    VIDEO(R.string.tab_video), CAPTION(R.string.tab_caption),
}

@Composable
fun ExportScreen(day: LocalDate, back: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val all by ClipRepository.clips.collectAsStateWithLifecycle()
    val state by ExportManager.state.collectAsStateWithLifecycle()
    val clips = ClipRepository.forDay(all, day)
    var o by remember { mutableStateOf(prefs.loadOptions(day)) }
    val has4k = clips.any { it.is4k }
    val scope = rememberCoroutineScope()
    var poster by remember { mutableStateOf<Uri?>(null) }
    var tab by remember { mutableStateOf(ExportTab.VIDEO) }

    DisposableEffect(Unit) { onDispose { ExportManager.reset() } }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar(stringResource(R.string.export), back)
        poster?.let {
            Finished(it, "image/jpeg", R.string.poster_saved)
            return@Column
        }
        AnimatedContent(
            state,
            contentKey = { it.javaClass },
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
            label = "export",
        ) { s ->
            when (s) {
                is ExportState.Running -> Progress { ExportManager.cancel(context) }
                is ExportState.Done -> Finished(s.uri, "video/mp4", R.string.saved_album)
                else -> Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                        clips.firstOrNull()?.let { Preview(it, o) }

                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ExportTab.entries.forEach { t ->
                                Choice(stringResource(t.label), tab == t, Modifier.weight(1f)) { tab = t }
                            }
                        }
                        when (tab) {
                            ExportTab.VIDEO -> VideoTab(o, has4k) { o = it }
                            ExportTab.CAPTION -> CaptionEditor(o) { o = it }
                        }

                        (s as? ExportState.Failed)?.let {
                            Text(it.message, Modifier.padding(top = 12.dp), color = Color(0xFFD9534F))
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                poster = withContext(Dispatchers.IO) {
                                    val colors = clips.map { ClipColors.of(context, it) }
                                    val w = if (o.format == VideoFormat.VERTICAL) 1080 else 1920
                                    val h = if (o.format == VideoFormat.VERTICAL) 1920 else 1080
                                    DayPoster.save(context, DayPoster.render(context, clips, colors, w, h), "daywink_${day}_poster_${System.currentTimeMillis()}.jpg")
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(48.dp),
                        shape = Sharp, enabled = clips.isNotEmpty(),
                    ) { Text(stringResource(R.string.save_poster)) }
                    PrimaryButton(
                        stringResource(R.string.build_video), Icons.Default.Movie,
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp), enabled = clips.isNotEmpty(),
                    ) {
                        val options = o.copy(uhd = o.uhd && has4k)
                        prefs.saveOptions(day, options)
                        ExportManager.start(context, day, clips, options)
                    }
                }
            }
        }
    }
}

@Composable
private fun EffectsEditor(o: ExportOptions, onChange: (ExportOptions) -> Unit) {
    SectionTitle(Symbol.HEART, stringResource(R.string.look))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VideoMode.entries.forEach { m ->
            Choice(stringResource(m.label), o.mode == m, Modifier.weight(1f)) { onChange(o.copy(mode = m)) }
        }
    }
    if (o.mode == VideoMode.GRID) {
        Text(stringResource(R.string.grid_hint), Modifier.padding(top = 8.dp), color = Ui.muted, fontSize = 13.sp)
        return
    }
    Spacer(Modifier.height(6.dp))
    SwitchRow(stringResource(R.string.effect_strip), o.colorStrip) { onChange(o.copy(colorStrip = it)) }
    SwitchRow(stringResource(R.string.effect_stop), o.stopMotion) { onChange(o.copy(stopMotion = it)) }
    SwitchRow(stringResource(R.string.effect_floaters), o.floaters) { onChange(o.copy(floaters = it)) }
    SwitchRow(stringResource(R.string.effect_card), o.endCard) { onChange(o.copy(endCard = it)) }
    Tag(stringResource(R.string.transition), Modifier.padding(top = 10.dp, bottom = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Transition.entries.forEach { t ->
            Choice(stringResource(t.label), o.transition == t, Modifier.weight(1f)) { onChange(o.copy(transition = t)) }
        }
    }
}

@Composable
private fun VideoTab(o: ExportOptions, has4k: Boolean, onChange: (ExportOptions) -> Unit) {
    SectionTitle(Symbol.SPARKLE, stringResource(R.string.format))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VideoFormat.entries.forEach { f ->
            Choice(stringResource(f.label), o.format == f, Modifier.weight(1f)) { onChange(o.copy(format = f)) }
        }
    }
    EffectsEditor(o, onChange)
    SectionTitle(Symbol.CLOUD, stringResource(R.string.other_orientation))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FitMode.entries.forEach { f ->
            Choice(stringResource(f.label), o.fit == f, Modifier.weight(1f)) { onChange(o.copy(fit = f)) }
        }
    }
    if (has4k) {
        SectionTitle(Symbol.MOON, stringResource(R.string.quality))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("1080p", !o.uhd, Modifier.weight(1f)) { onChange(o.copy(uhd = false)) }
            Choice("4K", o.uhd, Modifier.weight(1f)) { onChange(o.copy(uhd = true)) }
        }
    }
    SectionTitle(Symbol.HEART, stringResource(R.string.sound))
    SwitchRow(stringResource(R.string.keep_sound), o.keepAudio) { onChange(o.copy(keepAudio = it)) }
}

/** Превью с первым кусочком дня: подпись считается по тем же пропорциям, что и в готовом видео. */
@Composable
private fun Preview(clip: Clip, o: ExportOptions) {
    val vertical = o.format == VideoFormat.VERTICAL
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            Modifier.height(if (vertical) 300.dp else 200.dp)
                .aspectRatio(if (vertical) 9f / 16f else 16f / 9f)
                .clip(Sharp).background(Color.Black),
        ) {
            val sameShape = (clip.height > clip.width) == vertical
            if (o.fit == FitMode.BLUR && !sameShape) {
                Thumbnail(clip, Modifier.fillMaxSize().blur(14.dp))
                Thumbnail(clip, Modifier.fillMaxSize(), ContentScale.Fit, Color.Transparent)
            } else {
                Thumbnail(clip, Modifier.fillMaxSize())
            }
            CaptionOverlay(OverlayText.caption(clip.time, o), o, min(maxWidth.value, maxHeight.value))
        }
    }
}

@Composable
private fun Progress(onCancel: () -> Unit) {
    val state by ExportManager.state.collectAsStateWithLifecycle()
    val percent = (state as? ExportState.Running)?.percent ?: 100
    val smooth by animateFloatAsState(percent / 100f, tween(300), label = "progress")
    val track = Ui.hairline
    val fill = Brush.horizontalGradient(listOf(Ui.accentSoft, Ui.violet))
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HoloSymbol(Symbol.SPARKLE, 40.dp)
        Spacer(Modifier.height(14.dp))
        Text("$percent%", style = MaterialTheme.typography.displayLarge)
        Spacer(Modifier.height(16.dp))
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val corner = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = corner)
            drawRoundRect(fill, size = Size(size.width * smooth, size.height), cornerRadius = corner)
        }
        Spacer(Modifier.height(16.dp))
        Tag(stringResource(R.string.building_day))
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onCancel, shape = Sharp) { Text(stringResource(R.string.stop)) }
    }
}

@Composable
private fun Finished(uri: Uri, mime: String, message: Int) {
    val context = LocalContext.current
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow)) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Smiley(
            96.dp,
            Modifier.graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            },
        )
        Spacer(Modifier.height(16.dp))
        HoloText(stringResource(R.string.done), MaterialTheme.typography.displayLarge)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(message), color = Ui.muted, textAlign = TextAlign.Center, fontSize = 14.sp)
        Spacer(Modifier.height(32.dp))
        PrimaryButton(stringResource(R.string.open), Icons.Default.PlayArrow) {
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
        }
        Spacer(Modifier.height(10.dp))
        PrimaryButton(stringResource(R.string.share), Icons.Default.Share) {
            val send = Intent(Intent.ACTION_SEND).setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, context.getString(R.string.share_video)))
        }
    }
}
