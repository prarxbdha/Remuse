package com.remuse.app

import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private lateinit var repository: NowPlayingRepository
    private lateinit var settingsStore: SettingsStore
    private var hasAccess by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        repository = NowPlayingRepository.get(this)
        settingsStore = SettingsStore(this)
        hasAccess = repository.hasAccess()
        setContent { App() }
    }

    override fun onResume() {
        super.onResume()
        // The person may be coming back from the notification access screen.
        hasAccess = repository.hasAccess()
        repository.connect()
    }

    @Composable
    private fun App() {
        var showSettings by rememberSaveable { mutableStateOf(false) }
        val settings by settingsStore.settings.collectAsStateWithLifecycle()
        val screen = when {
            !hasAccess -> Screen.Onboarding
            showSettings -> Screen.Settings
            else -> Screen.NowPlaying
        }

        BackHandler(enabled = screen == Screen.Settings) { showSettings = false }

        LaunchedEffect(screen, settings.keepScreenOn) {
            val playing = screen == Screen.NowPlaying
            with(WindowCompat.getInsetsController(window, window.decorView)) {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (playing) hide(WindowInsetsCompat.Type.systemBars())
                else show(WindowInsetsCompat.Type.systemBars())
            }
            if (playing && settings.keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        Crossfade(screen, animationSpec = tween(350), label = "screen") {
            when (it) {
                Screen.Onboarding -> OnboardingScreen()
                Screen.Settings -> SettingsScreen(settings, settingsStore::update)
                Screen.NowPlaying -> NowPlayingScreen(
                    repository = repository,
                    settings = settings,
                    onOpenSettings = { showSettings = true },
                )
            }
        }
    }

    private enum class Screen { Onboarding, Settings, NowPlaying }
}
