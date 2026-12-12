package com.dayclip.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.min

private val CLIP_LENGTHS = listOf(3, 5, 10, 15, 30)

private data class Taken(val uri: Uri, val time: LocalDateTime)

@Composable
fun CameraScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasPermission(context, Manifest.permission.CAMERA)) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (granted) {
        CameraContent(onClose)
    } else {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.camera_needed), fontSize = 18.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { request.launch(Manifest.permission.CAMERA) }, shape = Sharp) { Text(stringResource(R.string.allow)) }
        }
    }
}

private fun hasPermission(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
@Composable
private fun CameraContent(onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(context) }
    val today = remember { LocalDate.now() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // TextureView: только он обрезается по скруглённым углам кадра.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    var front by remember { mutableStateOf(false) }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var capture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var seconds by remember { mutableIntStateOf(prefs.clipSeconds) }
    var progress by remember { mutableFloatStateOf(0f) }
    var rotation by remember { mutableIntStateOf(Surface.ROTATION_0) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var toast by remember { mutableStateOf<String?>(null) }
    var o by remember { mutableStateOf(prefs.loadOptions(today)) }
    var editing by remember { mutableStateOf(false) }
    var taken by remember { mutableStateOf<Taken?>(null) }
    var lastTaken by remember { mutableStateOf<Taken?>(null) }
    val isRecording = recording != null

    LaunchedEffect(front) {
        val cameraProvider = ProcessCameraProvider.awaitInstance(context)
        provider = cameraProvider
        val quality = if (prefs.record4k) Quality.UHD else Quality.FHD
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(quality)))
            .build()
        val videoCapture = VideoCapture.withOutput(recorder)
        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        cameraProvider.unbindAll()
        val bound = cameraProvider.bindToLifecycle(owner, selector, preview, videoCapture)
        camera = bound
        capture = videoCapture
        zoom = 1f
        bound.cameraInfo.zoomState.observe(owner) {
            minZoom = it.minZoomRatio
            maxZoom = it.maxZoomRatio
        }
    }

    // Интерфейс всегда вертикальный, а ориентацию клипа определяем по положению телефона.
    DisposableEffect(Unit) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                rotation = when (degrees) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
            }
        }
        listener.enable()
        onDispose {
            listener.disable()
            recording?.stop()
            // Камера выключается сразу, как только экран закрыт, а не когда свернут весь телефон.
            provider?.unbindAll()
        }
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2000)
            toast = null
        }
    }

    fun start() {
        val videoCapture = capture ?: return
        val now = LocalDateTime.now()
        videoCapture.targetRotation = rotation
        val options = MediaStoreOutputOptions
            .Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(ClipRepository.newClipValues(now))
            .setDurationLimitMillis(seconds * 1000L)
            .build()
        var pending = videoCapture.output.prepareRecording(context, options)
        if (hasPermission(context, Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        progress = 0f
        recording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Status -> {
                    progress = event.recordingStats.recordedDurationNanos / 1e9f / seconds
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    progress = 0f
                    val ok = !event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                    val uri = event.outputResults.outputUri
                    if (ok && uri != Uri.EMPTY) {
                        taken = Taken(uri, now).also { lastTaken = it }
                    } else if (!ok) {
                        toast = context.getString(R.string.record_failed)
                    }
                    scope.launch {
                        ClipRepository.refresh(context)
                        CameraWidget.refresh(context)
                    }
                }
            }
        }
    }

    fun retake() {
        val clip = taken ?: return
        taken = null
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { context.contentResolver.delete(clip.uri, null, null) } }
            ClipRepository.refresh(context)
            CameraWidget.refresh(context)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            // Кадр 9:16 показывает ровно то, что попадёт в видео, а кнопки лежат под ним.
            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                val frameH = min(maxHeight.value, maxWidth.value * 16f / 9f)
                val frameW = frameH * 9f / 16f
                Box(Modifier.size(frameW.dp, frameH.dp).clip(RoundedCornerShape(22.dp)).background(Color.Black)) {
                    AndroidView({ previewView }, Modifier.fillMaxSize())
                    CaptionOverlay(OverlayText.caption(LocalDateTime.now(), o), o, min(frameW, frameH))

                    Box(
                        Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                            .background(Color(0x66000000), Sharp).padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        Tag(
                            stringResource(if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) R.string.horizontal else R.string.vertical),
                            color = Color.White,
                        )
                    }
                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                        RoundIcon(enabled = !isRecording, onClick = onClose) {
                            Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White)
                        }
                    }

                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AnimatedVisibility(
                            toast != null,
                            enter = fadeIn() + scaleIn(initialScale = .9f), exit = fadeOut(),
                        ) {
                            Text(
                                toast.orEmpty(),
                                Modifier.padding(bottom = 12.dp)
                                    .background(Color(0xCC000000), Sharp).padding(horizontal = 14.dp, vertical = 8.dp),
                                color = Color.White,
                            )
                        }
                        // Объективы: кнопки только для того, что есть у этой камеры.
                        val stops = buildList {
                            if (minZoom < 0.95f) add(minZoom)
                            add(1f)
                            if (maxZoom >= 2f) add(2f)
                            if (maxZoom >= 5f) add(5f)
                        }
                        if (stops.size > 1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                stops.forEach { stop ->
                                    val active = zoom == stop
                                    Box(
                                        Modifier.size(42.dp).clip(CircleShape)
                                            .background(if (active) Color.White else Color(0x77000000))
                                            .clickable {
                                                zoom = stop
                                                camera?.cameraControl?.setZoomRatio(stop)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            if (stop < 1f) "%.1f".format(stop).replace(',', '.') else "${stop.toInt()}x",
                                            color = if (active) Color.Black else Color.White,
                                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CLIP_LENGTHS.forEach { length ->
                    Choice(stringResource(R.string.seconds_short, length), seconds == length, Modifier.weight(1f)) {
                        if (!isRecording) {
                            seconds = length
                            prefs.clipSeconds = length
                        }
                    }
                }
            }

            val accent = Ui.accent
            val ring = Ui.text
            val core by animateDpAsState(if (isRecording) 32.dp else 62.dp, tween(160), label = "core")
            val corner by animateDpAsState(if (isRecording) 6.dp else 31.dp, tween(160), label = "corner")
            Box(Modifier.fillMaxWidth().padding(bottom = 14.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.align(Alignment.CenterStart).padding(start = 40.dp)) {
                    PanelIcon(enabled = !isRecording, onClick = { editing = true }) {
                        Icon(Icons.Default.Edit, stringResource(R.string.caption))
                    }
                }
                Box(
                    Modifier.size(80.dp).clip(CircleShape).clickable {
                        if (isRecording) recording?.stop() else start()
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 5.dp.toPx()
                        val inset = stroke / 2
                        val arc = Size(size.width - stroke, size.height - stroke)
                        drawArc(ring, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                        drawArc(
                            Color(0xFFA78BFA), -90f, 360f * progress.coerceIn(0f, 1f), false,
                            Offset(inset, inset), arc, style = Stroke(stroke),
                        )
                    }
                    Box(Modifier.size(core).clip(RoundedCornerShape(corner)).background(accent))
                }
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 40.dp)) {
                    PanelIcon(enabled = !isRecording, onClick = { front = !front }) {
                        Icon(Icons.Default.Cameraswitch, stringResource(R.string.switch_camera))
                    }
                }
            }
        }

        AnimatedVisibility(
            taken != null,
            enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 8 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 8 },
        ) {
            lastTaken?.let { shot ->
                Review(shot, OverlayText.caption(shot.time, o), o, onKeep = onClose, onRetake = ::retake)
            }
        }
    }

    if (editing) {
        CaptionSheet(
            o,
            onChange = {
                o = it
                prefs.saveOptions(today, it)
            },
            onClose = { editing = false },
        )
    }
}

/** Просмотр сразу после записи. Это единственный момент, когда кусочек можно переснять. */
@Composable
private fun Review(
    shot: Taken,
    caption: Caption,
    o: ExportOptions,
    onKeep: () -> Unit,
    onRetake: () -> Unit,
) {
    val reel = rememberReel(remember(shot) { listOf(shot.uri) }, soundOn = true)
    BackHandler(onBack = onKeep)
    Column(Modifier.fillMaxSize().background(Ui.background).systemBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HoloText(stringResource(R.string.shot), androidx.compose.material3.MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.size(10.dp))
            Tag(shot.time.format(ClipTimeFormat))
        }
        Spacer(Modifier.height(10.dp))
        ReelView(reel, caption, o, Modifier.weight(1f).fillMaxWidth())
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onRetake, Modifier.weight(1f).height(58.dp), shape = Sharp) {
                Text(stringResource(R.string.retake), color = Ui.text, fontSize = 16.sp)
            }
            PrimaryButton(stringResource(R.string.keep), Icons.Default.Check, Modifier.weight(1f), onClick = onKeep)
        }
    }
}

@Composable
private fun PanelIcon(enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    IconButton(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.clip(CircleShape).background(Ui.surface2),
        content = content,
    )
}

@Composable
private fun RoundIcon(enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    IconButton(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.clip(CircleShape).background(Color(0x66000000)),
        content = content,
    )
}
