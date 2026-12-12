package com.remuse.app

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Settings(
    val showProgress: Boolean = false,
    val keepScreenOn: Boolean = true,
    val burnInDrift: Boolean = true,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        Settings().let {
            Settings(
                showProgress = prefs.getBoolean(PROGRESS, it.showProgress),
                keepScreenOn = prefs.getBoolean(SCREEN_ON, it.keepScreenOn),
                burnInDrift = prefs.getBoolean(DRIFT, it.burnInDrift),
            )
        },
    )
    val settings = state.asStateFlow()

    fun update(settings: Settings) {
        state.value = settings
        prefs.edit {
            putBoolean(PROGRESS, settings.showProgress)
            putBoolean(SCREEN_ON, settings.keepScreenOn)
            putBoolean(DRIFT, settings.burnInDrift)
        }
    }

    private companion object {
        const val PROGRESS = "show_progress"
        const val SCREEN_ON = "keep_screen_on"
        const val DRIFT = "burn_in_drift"
    }
}
