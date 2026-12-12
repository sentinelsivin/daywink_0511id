package com.dayclip.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface Screen {
    data object Home : Screen
    data object Camera : Screen
    data object Calendar : Screen
    data object Settings : Screen
    data class Day(val date: LocalDate) : Screen
    data class Export(val date: LocalDate) : Screen
}

class MainActivity : ComponentActivity() {
    private val open = mutableStateOf<String?>(null)

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(Language.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeState.mode = Prefs(this).themeMode
        open.value = intent.getStringExtra(Reminders.EXTRA_OPEN)
        setContent { DayclipTheme { App(open) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open.value = intent.getStringExtra(Reminders.EXTRA_OPEN)
    }
}

private const val MOVE_MS = 280

private fun moveForward(): ContentTransform =
    (slideInHorizontally(tween(MOVE_MS, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(MOVE_MS))) togetherWith
        (slideOutHorizontally(tween(MOVE_MS, easing = FastOutSlowInEasing)) { -it / 4 } + fadeOut(tween(MOVE_MS / 2)))

private fun moveBack(): ContentTransform =
    (slideInHorizontally(tween(MOVE_MS, easing = FastOutSlowInEasing)) { -it / 4 } + fadeIn(tween(MOVE_MS))) togetherWith
        (slideOutHorizontally(tween(MOVE_MS, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(MOVE_MS)))

/** Камера раскрывается из кнопки съёмки внизу экрана. */
private fun cameraMove(opening: Boolean): ContentTransform {
    val origin = androidx.compose.ui.graphics.TransformOrigin(.5f, .9f)
    return if (opening) {
        (scaleIn(tween(MOVE_MS), .85f, origin) + fadeIn(tween(MOVE_MS))) togetherWith fadeOut(tween(MOVE_MS / 2))
    } else {
        fadeIn(tween(MOVE_MS)) togetherWith (scaleOut(tween(MOVE_MS), .9f, origin) + fadeOut(tween(MOVE_MS)))
    }
}

@Composable
private fun App(open: MutableState<String?>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    var forward by remember { mutableStateOf(true) }
    val go: (Screen) -> Unit = {
        forward = true
        stack.add(it)
    }
    val back: () -> Unit = {
        if (stack.size > 1) {
            forward = false
            stack.removeAt(stack.lastIndex)
        }
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        scope.launch { ClipRepository.refresh(context) }
    }
    LaunchedEffect(Unit) {
        val wanted = buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.POST_NOTIFICATIONS)
                add(Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permissions.launch(wanted.toTypedArray())
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { ClipRepository.refresh(context) }
                Reminders.schedule(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Переход из уведомления или виджета.
    LaunchedEffect(open.value) {
        val target = open.value ?: return@LaunchedEffect
        open.value = null
        stack.removeRange(1, stack.size)
        if (target == Reminders.OPEN_CAMERA) go(Screen.Camera)
        else runCatching { LocalDate.parse(target) }.getOrNull()?.let { go(Screen.Day(it)) }
    }

    BackHandler(enabled = stack.size > 1, onBack = back)

    val onCamera = stack.last() == Screen.Camera
    val dark = Ui.isDark
    LaunchedEffect(dark) {
        val style = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        (context as ComponentActivity).enableEdgeToEdge(style, style)
    }

    // Фон общий для всех экранов: при переходах он стоит на месте, а символы не останавливаются.
    Box(Modifier.fillMaxSize().background(Ui.background).grain(if (Ui.isDark) .05f else .025f)) {
        if (!onCamera) FloatingSymbols(Modifier.fillMaxSize())
        AnimatedContent(
            stack.last(),
            transitionSpec = {
                when {
                    targetState == Screen.Camera -> cameraMove(opening = true)
                    initialState == Screen.Camera -> cameraMove(opening = false)
                    forward -> moveForward()
                    else -> moveBack()
                }
            },
            label = "screens",
        ) { screen ->
            when (screen) {
                Screen.Home -> HomeScreen(go)
                Screen.Camera -> CameraScreen(back)
                Screen.Calendar -> CalendarScreen(go, back)
                Screen.Settings -> SettingsScreen(back)
                is Screen.Day -> DayScreen(screen.date, go, back)
                is Screen.Export -> ExportScreen(screen.date, back)
            }
        }
    }
}
