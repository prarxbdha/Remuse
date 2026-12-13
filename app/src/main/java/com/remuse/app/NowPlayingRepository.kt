package com.remuse.app

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationManagerCompat
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Track(val title: String, val artist: String, val durationMs: Long)

data class Playback(
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val updatedAt: Long = 0,
    val speed: Float = 1f,
) {
    fun positionNow(): Long =
        if (!isPlaying || updatedAt == 0L) positionMs
        else positionMs + ((SystemClock.elapsedRealtime() - updatedAt) * speed).toLong()
}

/** How the current player lets others change shuffle or repeat, if it does. */
sealed interface ModeControl {
    data object Unavailable : ModeControl

    /** The standard media-session command. [mode] is a PlaybackStateCompat constant. */
    data class Standard(val mode: Int) : ModeControl

    /** The player's own button. Its icon and label are the only sign of the current state. */
    data class Custom(
        val action: String,
        val label: String,
        val icon: Int,
        val packageName: String,
    ) : ModeControl
}

data class NowPlaying(
    val track: Track,
    val artwork: Artwork?,
    val playback: Playback,
    val shuffle: ModeControl,
    val repeat: ModeControl,
    /** True while [artwork] is still the last song's, because the new cover has not arrived. */
    val artworkPending: Boolean = false,
)

/** Follows whichever app is playing and sends commands to it. Use from the main thread. */
class NowPlayingRepository private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val manager =
        context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val listener = ComponentName(context, MediaListenerService::class.java)

    private val state = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying = state.asStateFlow()

    private val sessions = LinkedHashMap<MediaSession.Token, Session>()
    private var current: Session? = null
    private var trackJob: Job? = null
    private var connected = false

    private val sessionsChanged =
        MediaSessionManager.OnActiveSessionsChangedListener { onSessions(it.orEmpty()) }

    fun hasAccess(): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    /** Safe to call repeatedly. Does nothing until notification access has been granted. */
    fun connect() {
        if (!hasAccess()) {
            disconnect()
            return
        }
        try {
            if (!connected) {
                manager.addOnActiveSessionsChangedListener(sessionsChanged, listener, handler)
                connected = true
            }
            onSessions(manager.getActiveSessions(listener))
        } catch (_: SecurityException) {
            disconnect()
        }
    }

    private fun disconnect() {
        if (connected) manager.removeOnActiveSessionsChangedListener(sessionsChanged)
        connected = false
        onSessions(emptyList())
    }

    private fun onSessions(controllers: List<MediaController>) {
        val tokens = controllers.map { it.sessionToken }
        (sessions.keys - tokens.toSet()).forEach { sessions.remove(it)?.release() }
        tokens.forEach { token -> if (token !in sessions) sessions[token] = Session(token) }
        select()
    }

    /** Prefers what is playing. Otherwise stays on the last player, so pausing changes nothing. */
    private fun select() {
        // Some system sessions are always there with no song. A player may also blank its song for
        // a moment between tracks, which should not clear the screen.
        val candidates = sessions.values.filter {
            it.hasSong() || (it === current && it.isActive())
        }
        val next = current?.takeIf { it in candidates && it.isActive() }
            ?: candidates.firstOrNull { it.isActive() }
            ?: current?.takeIf { it in candidates }
            ?: candidates.firstOrNull()
        val changed = next !== current
        current = next
        when {
            next == null -> {
                trackJob?.cancel()
                state.value = null
            }
            changed -> refreshTrack()
            else -> refreshPlayback()
        }
    }

    fun onMediaNotification(packageName: String) {
        // The notification often arrives after the metadata, and may hold a cover that it lacked.
        val controller = current?.controller ?: return
        if (controller.packageName != packageName) return
        if (controller.metadata?.description?.iconBitmap == null) refreshTrack()
    }

    private fun refreshTrack() {
        val session = current ?: return
        val metadata = session.controller.metadata ?: return
        val track = metadata.toTrack()
        if (track.title.isEmpty()) return
        trackJob?.cancel()
        trackJob = scope.launch {
            val previous = state.value?.artwork
            val artwork = withContext(Dispatchers.Default) {
                runCatching {
                    ArtworkLoader.load(context, metadata, session.controller.packageName)
                        ?.let { ArtworkLoader.prepare(it, previous) }
                }.getOrNull()
            }
            val pending = artwork == null && previous != null
            publish(session, track, artwork ?: previous, pending)
            if (pending) {
                // Covers often follow the title by a moment. Hold the old one to avoid a flash.
                delay(ART_GRACE_MS)
                publish(session, track, null)
            }
        }
    }

    private fun publish(
        session: Session,
        track: Track,
        artwork: Artwork?,
        artworkPending: Boolean = false,
    ) {
        state.value = NowPlaying(
            track = track,
            artwork = artwork,
            playback = session.playback(),
            shuffle = session.shuffleControl(),
            repeat = session.repeatControl(),
            artworkPending = artworkPending,
        )
    }

    private fun refreshPlayback() {
        val session = current ?: return
        state.update {
            it?.copy(
                playback = session.playback(),
                shuffle = session.shuffleControl(),
                repeat = session.repeatControl(),
            )
        }
    }

    // Commands

    fun next() = command { transportControls.skipToNext() }

    fun previous() = command { transportControls.skipToPrevious() }

    fun togglePlayPause() = command {
        if (state.value?.playback?.isPlaying == true) transportControls.pause()
        else transportControls.play()
    }

    /** Volume from 0 to 1, or null if it cannot be changed. */
    fun volume(): Float? {
        val info = current?.controller?.playbackInfo ?: return null
        if (info.maxVolume <= 0) return null
        return info.currentVolume.toFloat() / info.maxVolume
    }

    fun setVolume(fraction: Float) = command {
        val info = playbackInfo
        val target = (fraction.coerceIn(0f, 1f) * info.maxVolume).roundToInt()
        if (target != info.currentVolume) setVolumeTo(target, 0)
    }

    fun toggleShuffle() = command {
        when (val control = state.value?.shuffle) {
            is ModeControl.Standard -> transportControls.setShuffleMode(
                when (control.mode) {
                    PlaybackStateCompat.SHUFFLE_MODE_ALL,
                    PlaybackStateCompat.SHUFFLE_MODE_GROUP -> PlaybackStateCompat.SHUFFLE_MODE_NONE
                    else -> PlaybackStateCompat.SHUFFLE_MODE_ALL
                },
            )
            is ModeControl.Custom -> transportControls.sendCustomAction(control.action, null)
            else -> Unit
        }
    }

    /** Off, all, one, and back to off. Players with their own button decide the order. */
    fun cycleRepeat() = command {
        when (val control = state.value?.repeat) {
            is ModeControl.Standard -> transportControls.setRepeatMode(
                when (control.mode) {
                    PlaybackStateCompat.REPEAT_MODE_ALL,
                    PlaybackStateCompat.REPEAT_MODE_GROUP -> PlaybackStateCompat.REPEAT_MODE_ONE
                    PlaybackStateCompat.REPEAT_MODE_ONE -> PlaybackStateCompat.REPEAT_MODE_NONE
                    else -> PlaybackStateCompat.REPEAT_MODE_ALL
                },
            )
            is ModeControl.Custom -> transportControls.sendCustomAction(control.action, null)
            else -> Unit
        }
    }

    private inline fun command(block: MediaControllerCompat.() -> Unit) {
        // A player can vanish, or Do Not Disturb can refuse a volume change, at any time.
        runCatching { current?.controller?.block() }
    }

    private inner class Session(token: MediaSession.Token) {
        val controller =
            MediaControllerCompat(context, MediaSessionCompat.Token.fromToken(token))

        private val callback = object : MediaControllerCompat.Callback() {
            override fun onSessionReady() = select()
            override fun onShuffleModeChanged(shuffleMode: Int) = select()
            override fun onRepeatModeChanged(repeatMode: Int) = select()
            override fun onPlaybackStateChanged(state: PlaybackStateCompat?) = select()

            override fun onMetadataChanged(metadata: MediaMetadataCompat?) {
                if (this@Session === current && hasSong()) refreshTrack() else select()
            }
        }

        init {
            controller.registerCallback(callback, handler)
        }

        fun release() = controller.unregisterCallback(callback)

        fun hasSong() = controller.metadata?.toTrack()?.title?.isNotEmpty() == true

        fun isActive() = when (controller.playbackState?.state) {
            PlaybackStateCompat.STATE_PLAYING,
            PlaybackStateCompat.STATE_BUFFERING,
            PlaybackStateCompat.STATE_CONNECTING,
            PlaybackStateCompat.STATE_FAST_FORWARDING,
            PlaybackStateCompat.STATE_REWINDING,
            PlaybackStateCompat.STATE_SKIPPING_TO_NEXT,
            PlaybackStateCompat.STATE_SKIPPING_TO_PREVIOUS,
            PlaybackStateCompat.STATE_SKIPPING_TO_QUEUE_ITEM -> true
            else -> false
        }

        fun playback(): Playback {
            val playback = controller.playbackState ?: return Playback()
            return Playback(
                isPlaying = isActive(),
                positionMs = playback.position.coerceAtLeast(0),
                updatedAt = playback.lastPositionUpdateTime,
                speed = playback.playbackSpeed,
            )
        }

        fun shuffleControl() = control(
            PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE, controller.shuffleMode, "shuffle",
        )

        fun repeatControl() = control(
            PlaybackStateCompat.ACTION_SET_REPEAT_MODE, controller.repeatMode, "repeat", "loop",
        )

        private fun control(flag: Long, mode: Int, vararg words: String): ModeControl {
            val playback = controller.playbackState ?: return ModeControl.Unavailable
            val standard = playback.actions and flag != 0L
            // A mode of -1 means the player has not told us its state.
            if (standard && mode >= 0) return ModeControl.Standard(mode)
            val custom = playback.customActions.orEmpty().firstOrNull { action ->
                words.any {
                    action.action.contains(it, ignoreCase = true) ||
                        action.name.contains(it, ignoreCase = true)
                }
            }
            return when {
                custom != null -> ModeControl.Custom(
                    custom.action, custom.name.toString(), custom.icon, controller.packageName,
                )
                standard -> ModeControl.Standard(mode)
                else -> ModeControl.Unavailable
            }
        }
    }

    companion object {
        private const val ART_GRACE_MS = 2000L

        private var instance: NowPlayingRepository? = null

        fun get(context: Context): NowPlayingRepository =
            instance ?: NowPlayingRepository(context.applicationContext).also { instance = it }
    }
}

private fun MediaMetadataCompat.toTrack(): Track {
    fun text(vararg keys: String) =
        keys.firstNotNullOfOrNull { key -> getText(key)?.toString()?.takeIf(String::isNotBlank) }
    return Track(
        title = text(
            MediaMetadataCompat.METADATA_KEY_TITLE,
            MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE,
        ).orEmpty(),
        artist = text(
            MediaMetadataCompat.METADATA_KEY_ARTIST,
            MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST,
            MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE,
        ).orEmpty(),
        durationMs = getLong(MediaMetadataCompat.METADATA_KEY_DURATION),
    )
}
