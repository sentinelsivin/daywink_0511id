package com.dayclip.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun DayScreen(day: LocalDate, go: (Screen) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val all by ClipRepository.clips.collectAsStateWithLifecycle()
    val clips = ClipRepository.forDay(all, day)
    val o = remember { prefs.loadOptions(day) }
    var toDelete by remember { mutableStateOf<Clip?>(null) }
    var mutedVersion by remember { mutableIntStateOf(0) }
    val delete = rememberClipDeleter()
    val reel = rememberReel(remember(clips.map { it.id }) { clips.map { it.uri } }, soundOn = true)
    val current = clips.getOrNull(reel.index) ?: clips.lastOrNull()

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar(day.format(DateTimeFormatter.ofPattern(stringResource(R.string.pattern_long), AppLocale)), back)
        if (current == null) {
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SymbolIcon(Symbol.CLOUD, 48.dp, Ui.muted)
                Text(stringResource(R.string.day_empty), color = Ui.muted)
            }
        } else {
            PieceBar(reel, clips.size, Modifier.padding(horizontal = 16.dp))
            ReelView(
                reel, OverlayText.caption(current.time, o), o,
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            )
            val seconds = clips.sumOf { it.durationMs } / 1000
            Tag(
                stringResource(R.string.pieces_total, clips.size, "%d:%02d".format(seconds / 60, seconds % 60)),
                Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(clips, key = { _, clip -> clip.id }) { index, clip ->
                    val muted = mutedVersion >= 0 && prefs.isMuted(clip)
                    Box(Modifier.size(92.dp, 128.dp).clip(Sharp).clickable { reel.seek(index) }.animateItem()) {
                        Thumbnail(clip, Modifier.fillMaxSize())
                        Text(
                            clip.time.format(ClipTimeFormat),
                            Modifier.align(Alignment.TopStart).padding(5.dp)
                                .background(Color(0x99000000), Sharp)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                            color = Color.White, fontSize = 12.sp,
                        )
                        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x88000000))) {
                            IconButton(
                                onClick = {
                                    prefs.setMuted(clip, !muted)
                                    mutedVersion++
                                },
                                modifier = Modifier.weight(1f).height(34.dp),
                            ) {
                                Icon(
                                    if (muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                    stringResource(if (muted) R.string.video_sound_on else R.string.video_sound_off),
                                    Modifier.size(18.dp), tint = Color.White,
                                )
                            }
                            IconButton(onClick = { toDelete = clip }, modifier = Modifier.weight(1f).height(34.dp)) {
                                Icon(Icons.Default.Delete, stringResource(R.string.delete), Modifier.size(18.dp), tint = Color.White)
                            }
                        }
                    }
                }
            }
            PrimaryButton(stringResource(R.string.export), Icons.Default.FileUpload, Modifier.padding(16.dp)) {
                reel.player.pause()
                go(Screen.Export(day))
            }
        }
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
