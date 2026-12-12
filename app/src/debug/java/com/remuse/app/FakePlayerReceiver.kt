package com.remuse.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log

/**
 * Debug builds only. A pretend player, for trying the screen on an emulator with no music app:
 *
 *   adb shell am broadcast -n com.remuse.app.debug/com.remuse.app.FakePlayerReceiver --es mode standard
 *
 * Modes: standard (normal shuffle/repeat commands), custom (the player's own buttons),
 * noart (no cover), stop.
 */
class FakePlayerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        player?.release()
        player = null
        val mode = intent.getStringExtra("mode") ?: "standard"
        if (mode != "stop") player = FakePlayer(context.applicationContext, mode)
    }

    private companion object {
        var player: FakePlayer? = null
    }
}

private class FakePlayer(context: Context, private val mode: String) {
    private class Song(val title: String, val artist: String, val from: Int, val to: Int)

    private val songs = listOf(
        Song("Paper Lanterns", "The Night Shift", 0xFFE8743B.toInt(), 0xFF3A1C71.toInt()),
        Song("Salt and Static", "Mara Quill", 0xFF11998E.toInt(), 0xFFF2E6B8.toInt()),
        Song(
            "A Considerably Longer Song Title That Needs More Than One Line (Live)",
            "Orchard Committee", 0xFFF8F8F4.toInt(), 0xFFBFD8E8.toInt(),
        ),
    )
    private var index = 0
    private var playing = true
    private var shuffle = 0
    private var repeat = 0

    private val session = MediaSessionCompat(context, "fake").apply {
        setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() = set("play") { playing = true }
            override fun onPause() = set("pause") { playing = false }
            override fun onSkipToNext() = set("next") { index = (index + 1) % songs.size }
            override fun onSkipToPrevious() =
                set("previous") { index = (index + songs.size - 1) % songs.size }
            override fun onSetShuffleMode(shuffleMode: Int) =
                set("shuffle") { shuffle = shuffleMode }
            override fun onSetRepeatMode(repeatMode: Int) = set("repeat") { repeat = repeatMode }
            override fun onCustomAction(action: String, extras: Bundle?) = set(action) {
                if (action == "TOGGLE_SHUFFLE") shuffle = 1 - shuffle
                if (action == "TOGGLE_REPEAT") repeat = (repeat + 1) % 3
            }
        })
        isActive = true
    }

    init {
        set("start") {}
    }

    fun release() = session.release()

    private fun set(what: String, change: () -> Unit) {
        change()
        Log.i("FakePlayer", "$what: song=$index playing=$playing shuffle=$shuffle repeat=$repeat")
        val song = songs[index]
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, song.artist)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, 200_000)
                .apply {
                    if (mode != "noart") {
                        putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, cover(song))
                    }
                }
                .build(),
        )
        val state = PlaybackStateCompat.Builder().setState(
            if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
            70_000, 1f, SystemClock.elapsedRealtime(),
        )
        var actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
        if (mode == "custom") {
            state.addCustomAction(
                "TOGGLE_SHUFFLE", if (shuffle == 0) "Turn shuffle on" else "Turn shuffle off",
                R.drawable.ic_shuffle,
            )
            state.addCustomAction(
                "TOGGLE_REPEAT",
                listOf("Turn repeat on", "Repeat one song", "Turn repeat off")[repeat],
                if (repeat == 2) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
            )
        } else {
            actions = actions or PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE or
                PlaybackStateCompat.ACTION_SET_REPEAT_MODE
            session.setShuffleMode(shuffle)
            session.setRepeatMode(repeat)
        }
        session.setPlaybackState(state.setActions(actions).build())
    }

    private fun cover(song: Song): Bitmap {
        val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 640f, 640f, song.from, song.to, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 640f, 640f, paint)
        paint.shader = null
        paint.color = song.to
        canvas.drawCircle(220f, 240f, 130f, paint)
        paint.color = song.from
        canvas.drawCircle(430f, 430f, 90f, paint)
        return bitmap
    }
}
