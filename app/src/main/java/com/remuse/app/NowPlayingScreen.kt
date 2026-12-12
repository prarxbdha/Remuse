package com.remuse.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CROSSFADE_MS = 900
private const val MENU_TIMEOUT_MS = 5000L
private const val VOLUME_TIMEOUT_MS = 1200L
private const val DRIFT_INTERVAL_MS = 60_000L

@Composable
fun NowPlayingScreen(
    repository: NowPlayingRepository,
    settings: Settings,
    onOpenSettings: () -> Unit,
) {
    val nowPlaying by repository.nowPlaying.collectAsStateWithLifecycle()
    var menuOpen by remember { mutableStateOf(false) }
    var menuTouches by remember { mutableIntStateOf(0) }
    var volume by remember { mutableFloatStateOf(0f) }
    var volumeVisible by remember { mutableStateOf(false) }
    var volumeTouches by remember { mutableIntStateOf(0) }
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    BackHandler(enabled = menuOpen) { menuOpen = false }
    LaunchedEffect(menuOpen, menuTouches) {
        if (menuOpen) {
            delay(MENU_TIMEOUT_MS)
            menuOpen = false
        }
    }
    LaunchedEffect(volumeTouches) {
        delay(VOLUME_TIMEOUT_MS)
        volumeVisible = false
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { repository.togglePlayPause() },
                    onLongPress = { menuOpen = true },
                )
            }
            .pointerInput(Unit) {
                val skipDistance = 72.dp.toPx()
                var total = Offset.Zero
                var horizontal: Boolean? = null
                var startVolume: Float? = null
                fun settle() {
                    scope.launch {
                        pull.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                    }
                }
                detectDragGestures(
                    onDragStart = {
                        total = Offset.Zero
                        horizontal = null
                        startVolume = repository.volume()
                    },
                    onDragCancel = { settle() },
                    onDragEnd = {
                        if (horizontal == true && abs(total.x) > skipDistance) {
                            if (total.x < 0) repository.next() else repository.previous()
                        }
                        settle()
                    },
                ) { change, amount ->
                    change.consume()
                    total += amount
                    // The first movement decides the axis, so a sloppy swipe does only one thing.
                    val sideways = horizontal
                        ?: (abs(total.x) > abs(total.y)).also { horizontal = it }
                    if (sideways) {
                        scope.launch { pull.snapTo(total.x * 0.4f) }
                    } else {
                        startVolume?.let { start ->
                            volume = (start - total.y / (size.height * 0.7f)).coerceIn(0f, 1f)
                            repository.setVolume(volume)
                            volumeVisible = true
                            volumeTouches++
                        }
                    }
                }
            }
            .semantics {
                // The gestures have no visible controls, so screen readers get them by name.
                contentDescription = nowPlaying?.track?.let { "${it.title}, ${it.artist}" }
                    ?: "Nothing playing"
                customActions = listOf(
                    accessible("Play or pause") { repository.togglePlayPause() },
                    accessible("Next song") { repository.next() },
                    accessible("Previous song") { repository.previous() },
                    accessible("Open menu") { menuOpen = true },
                )
            },
    ) {
        Backdrop(nowPlaying?.artwork)

        val playing = nowPlaying
        if (playing == null) {
            if (!menuOpen) Idle()
        } else {
            Song(
                playing = playing,
                showProgress = settings.showProgress,
                drift = settings.burnInDrift,
                coverSize = min(maxWidth * 0.8f, maxHeight * 0.6f),
                titleLines = if (maxHeight > maxWidth) 2 else 1,
                pull = { pull.value },
            )
        }

        AnimatedVisibility(
            visible = volumeVisible,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(400)),
        ) { VolumeLine { volume } }

        AnimatedVisibility(menuOpen, enter = fadeIn(tween(250)), exit = fadeOut(tween(250))) {
            Menu(
                playing = nowPlaying,
                onDismiss = { menuOpen = false },
                onShuffle = { repository.toggleShuffle(); menuTouches++ },
                onRepeat = { repository.cycleRepeat(); menuTouches++ },
                onSettings = { menuOpen = false; onOpenSettings() },
            )
        }
    }
}

private fun accessible(label: String, action: () -> Unit) =
    CustomAccessibilityAction(label) { action(); true }

@Composable
private fun Backdrop(artwork: Artwork?) {
    Crossfade(artwork, animationSpec = tween(CROSSFADE_MS), label = "backdrop") { art ->
        if (art != null) {
            Image(
                bitmap = remember(art) { art.backdrop.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.15f
                        scaleY = 1.15f
                    },
            )
        }
    }
    // Keeps white text readable over pale covers.
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.30f),
                    0.5f to Color.Black.copy(alpha = 0.35f),
                    1f to Color.Black.copy(alpha = 0.65f),
                ),
            ),
    )
}

@Composable
private fun Song(
    playing: NowPlaying,
    showProgress: Boolean,
    drift: Boolean,
    coverSize: Dp,
    titleLines: Int,
    pull: () -> Float,
) {
    val offset = rememberDrift(drift)
    val scale by animateFloatAsState(
        if (playing.playback.isPlaying) 1f else 0.92f, tween(400), label = "paused",
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = offset().x
                translationY = offset().y
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Crossfade(
            targetState = playing.artwork,
            animationSpec = tween(CROSSFADE_MS),
            modifier = Modifier
                .size(coverSize)
                .graphicsLayer {
                    translationX = pull()
                    scaleX = scale
                    scaleY = scale
                }
                .clip(RoundedCornerShape(10.dp)),
            label = "cover",
        ) { art ->
            if (art != null) {
                Image(
                    bitmap = remember(art) { art.cover.asImageBitmap() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.08f)))
            }
        }
        Spacer(Modifier.height(24.dp))
        Crossfade(playing.track, animationSpec = tween(CROSSFADE_MS), label = "text") { track ->
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText(
                    track.title,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 22.sp,
                        lineHeight = 27.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = titleLines,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    track.artist,
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showProgress && playing.track.durationMs > 0) {
            Spacer(Modifier.height(20.dp))
            Progress(playing, Modifier.width(coverSize))
        }
    }
}

@Composable
private fun Progress(playing: NowPlaying, modifier: Modifier) {
    fun fraction() =
        (playing.playback.positionNow().toFloat() / playing.track.durationMs).coerceIn(0f, 1f)

    var progress by remember { mutableFloatStateOf(fraction()) }
    LaunchedEffect(playing.playback, playing.track) {
        progress = fraction()
        while (playing.playback.isPlaying) {
            delay(1000)
            withFrameNanos { } // Waits here while the app is in the background.
            progress = fraction()
        }
    }
    Box(
        modifier
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.22f))
            .drawBehind {
                drawRect(
                    Color.White.copy(alpha = 0.85f),
                    size = Size(size.width * progress, size.height),
                )
            },
    )
}

/** Moves the still parts of the picture a few pixels every minute, to spare OLED screens. */
@Composable
private fun rememberDrift(enabled: Boolean): () -> Offset {
    val reach = with(LocalDensity.current) { 12.dp.toPx() }
    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    LaunchedEffect(enabled) {
        if (!enabled) {
            offset.animateTo(Offset.Zero, tween(600))
            return@LaunchedEffect
        }
        var step = 0
        while (true) {
            delay(DRIFT_INTERVAL_MS)
            step++
            val target = Offset(reach * sin(step * 0.9f), reach * sin(step * 0.55f))
            offset.animateTo(target, tween(4000))
        }
    }
    return { offset.value }
}

@Composable
private fun VolumeLine(volume: () -> Float) {
    Box(
        Modifier
            .padding(end = 20.dp)
            .width(4.dp)
            .fillMaxHeight(0.35f)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.25f))
            .drawBehind {
                val filled = size.height * volume()
                drawRect(
                    Color.White,
                    topLeft = Offset(0f, size.height - filled),
                    size = Size(size.width, filled),
                )
            },
    )
}

@Composable
private fun Idle() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BasicText(
            "Nothing playing",
            style = TextStyle(
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            ),
        )
        Spacer(Modifier.height(8.dp))
        BasicText(
            "Start a song in any music app on this phone. Hold anywhere for the menu.",
            style = TextStyle(
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 16.sp,
                lineHeight = 23.sp,
                textAlign = TextAlign.Center,
            ),
        )
    }
}
