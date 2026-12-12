package com.dayclip.app

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(go: (Screen) -> Unit) {
    val context = LocalContext.current
    val all by ClipRepository.clips.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val clips = ClipRepository.forDay(all, today)
    val prefs = remember { Prefs(context) }
    var o by remember { mutableStateOf(prefs.loadOptions(today)) }
    var editing by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Clip?>(null) }
    val delete = rememberClipDeleter()
    val reel = rememberReel(remember(clips.map { it.id }) { clips.map { it.uri } })
    val current = clips.getOrNull(reel.index) ?: clips.lastOrNull()

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                HoloText(stringResource(R.string.today), MaterialTheme.typography.displayLarge)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DecoRow()
                    Spacer(Modifier.size(12.dp))
                Tag(today.format(DateTimeFormatter.ofPattern(stringResource(R.string.pattern_home), AppLocale)))
                }
            }
            if (clips.isNotEmpty()) Smiley(62.dp, mood = Mood.of(clips.size))
        }
        Spacer(Modifier.height(12.dp))

        PieceBar(reel, clips.size)

        if (current == null) {
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Smiley(92.dp, mood = Mood.SLEEPY)
                Spacer(Modifier.height(18.dp))
                Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.empty_hint), color = Ui.muted, textAlign = TextAlign.Center)
            }
        } else {
            ReelView(
                reel, OverlayText.caption(current.time, o), o,
                Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tag(stringResource(R.string.piece_of, reel.index + 1, clips.size), Modifier.weight(1f))
                IconButton(onClick = reel::toggleSound) {
                    Icon(
                        if (reel.sound) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                        stringResource(if (reel.sound) R.string.sound_off else R.string.sound_on),
                    )
                }
                IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, stringResource(R.string.caption)) }
                IconButton(onClick = { go(Screen.Day(today)) }) { Icon(Icons.Default.GridView, stringResource(R.string.all_pieces)) }
                IconButton(onClick = { toDelete = current }) { Icon(Icons.Default.Delete, stringResource(R.string.delete_piece)) }
            }
            PrimaryButton(stringResource(R.string.build_day), Icons.Default.Movie, Modifier.animateContentSize()) {
                go(Screen.Export(today))
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavItem(Symbol.MOON, stringResource(R.string.calendar), Modifier.weight(1f)) { go(Screen.Calendar) }
            Shutter { go(Screen.Camera) }
            NavItem(Symbol.CLOUD, stringResource(R.string.settings), Modifier.weight(1f)) { go(Screen.Settings) }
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
    toDelete?.let { clip ->
        DeleteDialog(
            clip,
            onConfirm = {
                delete(clip)
                toDelete = null
            },
            onDismiss = { toDelete = null },
        )
    }
}

@Composable
private fun NavItem(symbol: Symbol, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(Sharp).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SymbolIcon(symbol, 24.dp, Ui.muted)
        Spacer(Modifier.height(4.dp))
        Tag(label)
    }
}

@Composable
private fun Shutter(onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .9f else 1f, tween(110), label = "shutter")
    val ring = Ui.text
    val fill = Ui.accent
    Box(
        Modifier.size(76.dp).graphicsLayer {
            scaleX = scale
            scaleY = scale
        }.clip(CircleShape).clickable(source, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            drawCircle(ring, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
            drawCircle(fill, radius = size.minDimension / 2 - 8.dp.toPx())
        }
        SymbolIcon(Symbol.SPARKLE, 26.dp, androidx.compose.ui.graphics.Color.White)
    }
}
