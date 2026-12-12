package com.remuse.app

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF15100E)
private val Paper = Color(0xFFF3EEE6)
private val PaperDim = Color(0xFFB3A9A0)
private val Accent = Color(0xFFD9774F)

private val Heading = TextStyle(
    color = Paper, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, lineHeight = 34.sp,
)
private val Body = TextStyle(color = PaperDim, fontSize = 16.sp, lineHeight = 24.sp)
private val Label = TextStyle(color = Paper, fontSize = 17.sp, lineHeight = 23.sp)
private val Small = TextStyle(color = PaperDim, fontSize = 14.sp, lineHeight = 20.sp)

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Background).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 40.dp),
            content = content,
        )
    }
}

@Composable
fun OnboardingScreen() {
    val context = LocalContext.current
    Page {
        BasicText("Let Remuse see what’s playing", style = Heading)
        Spacer(Modifier.height(16.dp))
        BasicText(
            "Android shares the current song only with apps that have notification access. " +
                "Remuse uses it to read the title, artist and cover, and to control your player. " +
                "It has no internet permission, so nothing leaves this phone.",
            style = Body,
        )
        Spacer(Modifier.height(28.dp))
        PrimaryButton("Turn on notification access") { openAccessSettings(context) }

        if (isUnsupportedLowRamPhone(context)) {
            Spacer(Modifier.height(24.dp))
            BasicText(
                "This phone reports itself as a low-memory device. On Android 10 and older, " +
                    "those phones do not allow notification access, so Remuse may not work here.",
                style = Small.copy(color = Accent),
            )
        }
        if (Build.VERSION.SDK_INT >= 33) {
            Spacer(Modifier.height(24.dp))
            BasicText(
                "If the switch is greyed out, open App info, tap the three dots at the top, " +
                    "choose Allow restricted settings, then try again.",
                style = Small,
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                "Open App info",
                style = Label.copy(color = Accent),
                modifier = Modifier
                    .clickable(role = Role.Button) { openAppInfo(context) }
                    .padding(vertical = 12.dp),
            )
        }
    }
}

@Composable
fun SettingsScreen(settings: Settings, onChange: (Settings) -> Unit) {
    Page {
        BasicText("Settings", style = Heading)
        Spacer(Modifier.height(20.dp))
        Toggle("Progress bar", "A thin line under the artist", settings.showProgress) {
            onChange(settings.copy(showProgress = it))
        }
        Toggle("Keep screen on", "While Remuse is open", settings.keepScreenOn) {
            onChange(settings.copy(keepScreenOn = it))
        }
        Toggle("Burn-in drift", "Shifts the picture slightly every minute", settings.burnInDrift) {
            onChange(settings.copy(burnInDrift = it))
        }
        Spacer(Modifier.height(28.dp))
        BasicText("Gestures", style = Label.copy(fontWeight = FontWeight.SemiBold))
        Spacer(Modifier.height(8.dp))
        Gesture("Swipe left", "Next song")
        Gesture("Swipe right", "Previous song")
        Gesture("Swipe up or down", "Volume")
        Gesture("Double tap", "Play or pause")
        Gesture("Hold", "Shuffle, repeat, settings")
    }
}

@Composable
private fun Gesture(gesture: String, result: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        BasicText(gesture, style = Body, modifier = Modifier.weight(1f))
        BasicText(result, style = Body.copy(color = Paper), modifier = Modifier.weight(1.2f))
    }
}

@Composable
private fun Toggle(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            BasicText(title, style = Label)
            BasicText(detail, style = Small)
        }
        val knob by animateDpAsState(if (on) 22.dp else 2.dp, label = "knob")
        Box(
            Modifier
                .size(width = 48.dp, height = 28.dp)
                .clip(CircleShape)
                .background(if (on) Accent else Color(0xFF3B322E)),
        ) {
            Box(
                Modifier
                    .offset(x = knob, y = 2.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Paper),
            )
        }
    }
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Accent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 15.dp),
    ) {
        BasicText(
            text,
            style = TextStyle(
                color = Background, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

private fun openAccessSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= 30) {
        val component = ComponentName(context, MediaListenerService::class.java)
        val detail = Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            SystemSettings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString(),
        )
        if (context.tryStart(detail)) return
    }
    if (context.tryStart(Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) return
    context.tryStart(Intent(SystemSettings.ACTION_SETTINGS))
}

private fun openAppInfo(context: Context) {
    context.tryStart(
        Intent(
            SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ),
    )
}

private fun Context.tryStart(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

private fun isUnsupportedLowRamPhone(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    return manager.isLowRamDevice && Build.VERSION.SDK_INT <= 29
}
