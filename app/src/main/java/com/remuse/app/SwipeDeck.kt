package com.remuse.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Moves the current song with the finger. Past the threshold it slides away, and the next one
 * slides in from the other side.
 *
 * Players do not share the next cover in advance, so it can only come in once they have changed
 * song. Use from the main thread.
 */
class SwipeDeck(private val live: StateFlow<NowPlaying?>) {
    /** Horizontal position of the song, in pixels. */
    var offset by mutableFloatStateOf(0f)
        private set

    /** The song on its way out. It stays on screen even if the player has already moved on. */
    var leaving by mutableStateOf<NowPlaying?>(null)
        private set

    /** Goes up each time a new song slides in. */
    var page by mutableIntStateOf(0)
        private set

    private var motion: Job? = null

    /** Returns true if this movement crossed [threshold] and so called [skip]. */
    fun drag(
        scope: CoroutineScope,
        amount: Float,
        threshold: Float,
        width: Float,
        song: NowPlaying?,
        skip: (forward: Boolean) -> Unit,
    ): Boolean {
        if (song == null || leaving != null) return false
        motion?.cancel()
        offset += amount
        if (abs(offset) < threshold) return false

        val direction = sign(offset)
        leaving = song
        skip(direction < 0)
        motion = scope.launch {
            slide(direction * width, tween(180, easing = FastOutLinearInEasing))
            awaitChangeFrom(song)
            // If nothing changed, as at the end of a queue, the same song comes back in.
            offset = -direction * width
            leaving = null
            page++
            slide(0f, spring(stiffness = Spring.StiffnessMediumLow))
        }
        return true
    }

    /** The finger was lifted before the threshold. */
    fun release(scope: CoroutineScope) {
        if (leaving != null) return
        motion?.cancel()
        motion = scope.launch { slide(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
    }

    private suspend fun awaitChangeFrom(song: NowPlaying) {
        withTimeoutOrNull(SONG_WAIT_MS) { live.first { it?.track != song.track } } ?: return
        withTimeoutOrNull(COVER_WAIT_MS) { live.first { it?.artworkPending != true } }
    }

    private suspend fun slide(
        target: Float,
        spec: AnimationSpec<Float>,
    ) {
        Animatable(offset).animateTo(target, spec) { offset = value }
    }

    private companion object {
        const val SONG_WAIT_MS = 1500L
        const val COVER_WAIT_MS = 600L
    }
}
