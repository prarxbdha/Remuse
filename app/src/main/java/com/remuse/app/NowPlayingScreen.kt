package com.remuse.app

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.key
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
import androidx.compose.ui.platform.LocalView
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

private const val CROSSFADE_MS = 900

/** How far the cover must be dragged to change song, as a share of the screen's shorter side. */
private const val SKIP_THRESHOLD = 0.6f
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
    val deck = remember { SwipeDeck(repository.nowPlaying) }
    val view = LocalView.current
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
                    onLongPress = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        menuOpen = true
                    },
                )
            }
            .pointerInput(Unit) {
                var horizontal: Boolean? = null
                var total = Offset.Zero
                var startVolume: Float? = null
                var ignore = false
                detectDragGestures(
                    onDragStart = {
                        horizontal = null
                        total = Offset.Zero
                        startVolume = repository.volume()
                        ignore = false
                    },
                    onDragCancel = { if (horizontal == true && !ignore) deck.release(scope) },
                    onDragEnd = { if (horizontal == true && !ignore) deck.release(scope) },
                ) { change, amount ->
                    change.consume()
                    total += amount
                    // The first movement decides the axis, so a sloppy swipe does only one thing.
                    val sideways = horizontal
                        ?: (abs(total.x) > abs(total.y)).also { horizontal = it }
                    if (sideways) {
                        if (ignore) return@detectDragGestures
                        val threshold = minOf(size.width, size.height) * SKIP_THRESHOLD
                        val skipped = deck.drag(
                            scope, amount.x, threshold, size.width.toFloat(), nowPlaying,
                        ) { forward -> if (forward) repository.next() else repository.previous() }
                        // One swipe changes one song, however far the finger goes on.
                        if (skipped) ignore = true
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

        val playing = deck.leaving ?: nowPlaying
        if (playing == null) {
            if (!menuOpen) Idle()
        } else {
            Song(
                playing = playing,
                showProgress = settings.showProgress,
                drift = settings.burnInDrift,
                coverSize = min(maxWidth * 0.8f, maxHeight * 0.6f),
                titleLines = if (maxHeight > maxWidth) 2 else 1,
                pull = { deck.offset },
                page = deck.page,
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
                onShuffle = { view.tapFeedback(); repository.toggleShuffle(); menuTouches++ },
                onRepeat = { view.tapFeedback(); repository.cycleRepeat(); menuTouches++ },
                onSettings = { view.tapFeedback(); menuOpen = false; onOpenSettings() },
            )
        }
    }
}

private fun View.tapFeedback() {
    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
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
    page: Int,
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
        // A new page shows its song at once. Within a page, changes fade.
        key(page) {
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
            Crossfade(
                targetState = playing.track,
                animationSpec = tween(CROSSFADE_MS),
                modifier = Modifier.graphicsLayer { translationX = pull() },
                label = "text",
            ) { track ->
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
