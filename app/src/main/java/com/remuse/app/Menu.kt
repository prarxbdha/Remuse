package com.remuse.app

import android.content.Context
import android.support.v4.media.session.PlaybackStateCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap

/** The long-press menu. A tap outside the three items closes it. */
@Composable
fun Menu(
    playing: NowPlaying?,
    onDismiss: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onSettings: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (playing != null) {
                ShuffleItem(playing.shuffle, onShuffle)
                RepeatItem(playing.repeat, onRepeat)
            }
            MenuItem(painterResource(R.drawable.ic_settings), "Settings", onClick = onSettings)
        }
    }
}

@Composable
private fun ShuffleItem(control: ModeControl, onClick: () -> Unit) {
    val icon = painterResource(R.drawable.ic_shuffle)
    when (control) {
        is ModeControl.Standard -> {
            val on = control.mode > PlaybackStateCompat.SHUFFLE_MODE_NONE
            MenuItem(icon, if (on) "Shuffle on" else "Shuffle off", lit = on, onClick = onClick)
        }
        is ModeControl.Custom ->
            MenuItem(playerIcon(control) ?: icon, control.label, onClick = onClick)
        ModeControl.Unavailable ->
            MenuItem(icon, "No shuffle in this app", lit = false, onClick = null)
    }
}

@Composable
private fun RepeatItem(control: ModeControl, onClick: () -> Unit) {
    val icon = painterResource(R.drawable.ic_repeat)
    when (control) {
        is ModeControl.Standard -> when (control.mode) {
            PlaybackStateCompat.REPEAT_MODE_ONE ->
                MenuItem(painterResource(R.drawable.ic_repeat_one), "Repeat one", onClick = onClick)
            PlaybackStateCompat.REPEAT_MODE_ALL, PlaybackStateCompat.REPEAT_MODE_GROUP ->
                MenuItem(icon, "Repeat all", onClick = onClick)
            else -> MenuItem(icon, "Repeat off", lit = false, onClick = onClick)
        }
        is ModeControl.Custom ->
            MenuItem(playerIcon(control) ?: icon, control.label, onClick = onClick)
        ModeControl.Unavailable ->
            MenuItem(icon, "No repeat in this app", lit = false, onClick = null)
    }
}

@Composable
private fun MenuItem(icon: Painter, label: String, lit: Boolean = true, onClick: (() -> Unit)?) {
    val color = if (lit) Color.White else Color.White.copy(alpha = 0.5f)
    Column(
        Modifier
            .width(96.dp)
            .heightIn(min = 96.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        Image(icon, null, Modifier.size(30.dp), colorFilter = ColorFilter.tint(color))
        Spacer(Modifier.height(10.dp))
        BasicText(
            label,
            style = TextStyle(
                color = color,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The icon the player itself shows for this button, which changes with its state. */
@Composable
private fun playerIcon(control: ModeControl.Custom): Painter? {
    val context = LocalContext.current
    return remember(control) { loadPlayerIcon(context, control)?.let { BitmapPainter(it) } }
}

private fun loadPlayerIcon(context: Context, control: ModeControl.Custom): ImageBitmap? =
    runCatching {
        val resources = context.packageManager.getResourcesForApplication(control.packageName)
        ResourcesCompat.getDrawable(resources, control.icon, null)
            ?.toBitmap(96, 96)?.asImageBitmap()
    }.getOrNull()
