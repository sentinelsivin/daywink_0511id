package com.dayclip.app

import android.app.Activity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle

@Composable
fun CalendarScreen(go: (Screen) -> Unit, back: () -> Unit) {
    val all by ClipRepository.clips.collectAsStateWithLifecycle()
    var month by remember { mutableStateOf(YearMonth.now()) }
    val byDay = all.groupBy { it.day }
    val today = LocalDate.now()
    val context = LocalContext.current
    var palette by remember { mutableStateOf(false) }
    val dayColors by produceState(emptyMap<LocalDate, List<Color>>(), all, palette) {
        if (palette) {
            value = withContext(Dispatchers.IO) {
                all.groupBy { it.day }.mapValues { (_, clips) -> clips.map { Color(ClipColors.of(context, it)) } }
            }
        }
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar(stringResource(R.string.calendar), back)
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(R.string.view_frames), !palette, Modifier.weight(1f)) { palette = false }
            Choice(stringResource(R.string.view_colors), palette, Modifier.weight(1f)) { palette = true }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { month = month.minusMonths(1) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.prev_month))
            }
            val title = month.month.getDisplayName(TextStyle.FULL_STANDALONE, AppLocale)
                .replaceFirstChar { it.titlecase() }
            Text("$title ${month.year}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < YearMonth.now()) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_month))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            java.time.DayOfWeek.values().forEach {
                Tag(it.getDisplayName(TextStyle.SHORT_STANDALONE, AppLocale), Modifier.weight(1f))
            }
        }
        AnimatedContent(
            month,
            Modifier.weight(1f),
            transitionSpec = {
                val sign = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(240)) { sign * it / 4 } + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(tween(200)) { -sign * it / 4 } + fadeOut(tween(160)))
            },
            label = "month",
        ) { shown ->
            val leading = shown.atDay(1).dayOfWeek.value - 1
            val cells = List(leading) { null } + (1..shown.lengthOfMonth()).map { shown.atDay(it) }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                cells.chunked(7).forEach { week ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (i in 0 until 7) {
                            val date = week.getOrNull(i)
                            Box(Modifier.weight(1f).aspectRatio(0.72f)) {
                                if (date != null) DayCell(date, byDay[date].orEmpty(), date == today, dayColors[date].takeIf { palette }) { go(Screen.Day(date)) }
                            }
                        }
                    }
                }
                val days = byDay.keys.count { YearMonth.from(it) == shown }
                Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    SymbolIcon(Symbol.STAR, 14.dp, Ui.accentSoft)
                    Spacer(Modifier.padding(start = 8.dp))
                    Tag(stringResource(R.string.days_shot, days))
                }
            }
        }
    }
}

@Composable
private fun DayCell(date: LocalDate, clips: List<Clip>, isToday: Boolean, colors: List<Color>?, onClick: () -> Unit) {
    var modifier = Modifier.fillMaxSize().clip(Sharp).background(Ui.surface1)
    if (isToday) modifier = modifier.border(2.dp, Ui.accentSoft, Sharp)
    if (clips.isNotEmpty()) modifier = modifier.clickable(onClick = onClick)
    Box(modifier) {
        if (colors != null) {
            val shades = if (colors.size > 1) colors else colors + colors
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(shades)))
        } else {
            clips.firstOrNull()?.let { Thumbnail(it, Modifier.fillMaxSize()) }
        }
        if (clips.isNotEmpty()) {
            SmallSmiley(17.dp, Mood.of(clips.size), Modifier.align(Alignment.BottomEnd).padding(3.dp))
        }
        Text(
            date.dayOfMonth.toString(),
            Modifier.padding(3.dp).background(
                if (clips.isNotEmpty()) Color(0x88000000) else Color.Transparent, Sharp,
            ).padding(horizontal = 3.dp),
            color = if (clips.isEmpty()) Ui.muted else Color.White,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp, lineHeight = 20.sp),
        )
    }
}

@Composable
fun SettingsScreen(back: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var reminders by remember { mutableStateOf(prefs.remindersOn) }
    var digest by remember { mutableStateOf(prefs.digestOn) }
    var from by remember { mutableIntStateOf(prefs.fromHour) }
    var to by remember { mutableIntStateOf(prefs.toHour) }
    var every by remember { mutableIntStateOf(prefs.everyHours) }
    var uhd by remember { mutableStateOf(prefs.record4k) }
    var choosingLanguage by remember { mutableStateOf(false) }

    fun apply() {
        prefs.remindersOn = reminders
        prefs.digestOn = digest
        prefs.fromHour = from
        prefs.toHour = to
        prefs.everyHours = every
        prefs.record4k = uhd
        Reminders.schedule(context)
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar(stringResource(R.string.settings), back) {
            IconButton(onClick = { choosingLanguage = true }) {
                Icon(Icons.Default.Language, stringResource(R.string.language))
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SectionTitle(Symbol.MOON, stringResource(R.string.theme))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    Choice(stringResource(mode.label), ThemeState.mode == mode, Modifier.weight(1f)) {
                        ThemeState.mode = mode
                        prefs.themeMode = mode
                    }
                }
            }

            SectionTitle(Symbol.CLOUD, stringResource(R.string.reminders))
            SwitchRow(stringResource(R.string.remind_to_shoot), reminders) { reminders = it; apply() }
            Text(stringResource(R.string.remind_hint), color = Ui.muted, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            HourRow(stringResource(R.string.from), from, 0, to - 1) { from = it; apply() }
            HourRow(stringResource(R.string.until), to, from + 1, 23) { to = it; apply() }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1 to stringResource(R.string.every_hour), 2 to stringResource(R.string.every_2h), 3 to stringResource(R.string.every_3h)).forEach { (value, label) ->
                    Choice(label, every == value, Modifier.weight(1f)) { every = value; apply() }
                }
            }
            Spacer(Modifier.height(8.dp))
            SwitchRow(stringResource(R.string.evening_digest), digest) { digest = it; apply() }

            SectionTitle(Symbol.SPARKLE, stringResource(R.string.shoot_quality))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("1080p", !uhd, Modifier.weight(1f)) { uhd = false; apply() }
                Choice("4K", uhd, Modifier.weight(1f)) { uhd = true; apply() }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.storage_note),
                color = Ui.muted, fontSize = 13.sp,
            )
            Spacer(Modifier.height(20.dp))
        }
    }

    if (choosingLanguage) LanguageDialog { choosingLanguage = false }
}

@Composable
private fun LanguageDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    val current = remember { Language.current(context) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Ui.surface1,
        title = { Text(stringResource(R.string.language), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { language ->
                    val label = when (language) {
                        AppLanguage.SYSTEM -> stringResource(R.string.language_system)
                        AppLanguage.RUSSIAN -> "Русский"
                        AppLanguage.ENGLISH -> "English"
                    }
                    Choice(label, language == current, Modifier.fillMaxWidth()) {
                        onClose()
                        if (language != current) Language.set(activity, language)
                    }
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun HourRow(label: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 16.sp)
        IconButton(onClick = { onChange(value - 1) }, enabled = value > min) { Icon(Icons.Default.Remove, stringResource(R.string.earlier)) }
        Text("%02d:00".format(value), fontSize = 16.sp)
        IconButton(onClick = { onChange(value + 1) }, enabled = value < max) { Icon(Icons.Default.Add, stringResource(R.string.later)) }
    }
}
