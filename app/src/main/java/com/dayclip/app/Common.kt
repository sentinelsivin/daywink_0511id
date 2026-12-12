package com.dayclip.app

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

val ClipTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun Tag(text: String, modifier: Modifier = Modifier, color: Color = Ui.muted) {
    Text(text.uppercase(AppLocale), modifier, color = color, style = TagStyle)
}

@Composable
fun TopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
        actions()
    }
}

/** Выбор из нескольких вариантов: все варианты видны сразу, без выпадающих меню. */
@Composable
fun Choice(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    font: FontFamily? = null,
    onClick: () -> Unit,
) {
    val background by animateColorAsState(if (selected) Ui.accent else Ui.surface2, tween(180), label = "choice")
    Box(
        modifier
            .clip(Sharp)
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Длинная подпись уменьшается под ширину кнопки, а не обрезается.
        BasicText(
            label,
            style = TextStyle(
                color = if (selected) Color.White else Ui.text,
                fontFamily = font,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp, stepSize = .5.sp),
        )
    }
}

/** Кнопка чуть проседает под пальцем: анимируется только слой, без пересборки экрана. */
@Composable
fun PrimaryButton(text: String, icon: ImageVector?, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .97f else 1f, tween(110), label = "press")
    Button(
        onClick = onClick, enabled = enabled, interactionSource = source,
        modifier = modifier.fillMaxWidth().height(58.dp).graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        shape = Sharp,
        colors = ButtonDefaults.buttonColors(containerColor = Ui.accent, contentColor = Color.White),
    ) {
        if (icon != null) {
            Icon(icon, null)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun SectionTitle(symbol: Symbol, text: String, modifier: Modifier = Modifier) {
    Row(modifier.padding(top = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        SymbolIcon(symbol, 14.dp, Ui.accentSoft)
        Spacer(Modifier.width(8.dp))
        Tag(text)
    }
}

private val thumbCache = LruCache<Long, Bitmap>(120)

@Composable
fun Thumbnail(
    clip: Clip,
    modifier: Modifier = Modifier,
    scale: ContentScale = ContentScale.Crop,
    background: Color = Ui.surface2,
) {
    val context = LocalContext.current
    val bitmap by produceState(thumbCache.get(clip.id), clip.id) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.loadThumbnail(clip.uri, Size(480, 480), null) }
                    .getOrNull()?.also { thumbCache.put(clip.id, it) }
            }
        }
    }
    Box(modifier.background(background)) {
        bitmap?.let {
            Image(it.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = scale)
        }
    }
}

/** Удаление кусочка. Файл, снятый до переустановки приложения, система разрешит удалить только через свой диалог. */
@Composable
fun rememberClipDeleter(): (Clip) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val systemDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) scope.launch { ClipRepository.refresh(context) }
    }
    return { clip ->
        scope.launch {
            val deleted = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.delete(clip.uri, null, null) > 0
                } catch (_: SecurityException) {
                    false
                }
            }
            if (deleted) {
                ClipRepository.refresh(context)
                CameraWidget.refresh(context)
            } else if (Build.VERSION.SDK_INT >= 30) {
                val sender = MediaStore.createDeleteRequest(context.contentResolver, listOf(clip.uri)).intentSender
                systemDelete.launch(IntentSenderRequest.Builder(sender).build())
            }
        }
    }
}

@Composable
fun DeleteDialog(clip: Clip, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ui.surface1,
        title = { Text(stringResource(R.string.delete_title, clip.time.format(ClipTimeFormat)), style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(R.string.delete_text)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
