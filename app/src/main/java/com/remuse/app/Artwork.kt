package com.remuse.app

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.support.v4.media.MediaMetadataCompat
import kotlin.math.max
import kotlin.math.min

/** A cover and the small pre-blurred copy used as the background. */
class Artwork(val cover: Bitmap, val backdrop: Bitmap, val fingerprint: Int)

object ArtworkLoader {
    private const val MAX_COVER = 1080
    private const val BACKDROP = 96
    private const val BLUR_RADIUS = 9

    /** Finds the cover for [metadata]. Null if the player has not supplied one (yet). */
    fun load(context: Context, metadata: MediaMetadataCompat, packageName: String): Bitmap? =
        metadata.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadataCompat.METADATA_KEY_ART)
            ?: URI_KEYS.firstNotNullOfOrNull { key ->
                metadata.getString(key)?.let { decode(context, Uri.parse(it)) }
            }
            ?: metadata.getBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON)
            ?: MediaListenerService.notificationArt(packageName)

    private val URI_KEYS = listOf(
        MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI,
        MediaMetadataCompat.METADATA_KEY_ART_URI,
        MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI,
    )

    private fun decode(context: Context, uri: Uri): Bitmap? {
        // Remuse has no internet permission, so web addresses are skipped.
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = max(1, min(bounds.outWidth, bounds.outHeight) / MAX_COVER)
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        }.getOrNull()
    }

    /** Runs on a background thread. [current] is returned unchanged if the picture is the same. */
    fun prepare(source: Bitmap, current: Artwork?): Artwork {
        val readable = source.readable()
        val side = min(readable.width, readable.height)
        val square = Bitmap.createBitmap(
            readable, (readable.width - side) / 2, (readable.height - side) / 2, side, side,
        )
        val small = shrink(square, BACKDROP)
        val pixels = IntArray(BACKDROP * BACKDROP)
        small.getPixels(pixels, 0, BACKDROP, 0, 0, BACKDROP, BACKDROP)

        // Players resend the same cover as a new object many times per song.
        val fingerprint = pixels.contentHashCode() * 31 + side
        if (current != null && current.fingerprint == fingerprint) return current

        repeat(3) { boxBlur(pixels, BACKDROP, BLUR_RADIUS) }
        val backdrop = Bitmap.createBitmap(BACKDROP, BACKDROP, Bitmap.Config.ARGB_8888)
        backdrop.setPixels(pixels, 0, BACKDROP, 0, 0, BACKDROP, BACKDROP)

        val cover = if (side > MAX_COVER) shrink(square, MAX_COVER) else square
        return Artwork(cover, backdrop, fingerprint)
    }

    private fun Bitmap.readable(): Bitmap =
        if (Build.VERSION.SDK_INT >= 26 && config == Bitmap.Config.HARDWARE) {
            copy(Bitmap.Config.ARGB_8888, false)
        } else {
            this
        }

    /** Halves repeatedly, so that every source pixel contributes and the result does not alias. */
    private fun shrink(source: Bitmap, target: Int): Bitmap {
        var bitmap = source
        while (bitmap.width / 2 >= target) {
            bitmap = Bitmap.createScaledBitmap(bitmap, bitmap.width / 2, bitmap.height / 2, true)
        }
        return Bitmap.createScaledBitmap(bitmap, target, target, true)
    }

    /** One horizontal and one vertical running-average pass. Three of these approximate a Gaussian. */
    internal fun boxBlur(pixels: IntArray, size: Int, radius: Int) {
        val line = IntArray(size)
        for (vertical in listOf(false, true)) {
            for (row in 0 until size) {
                fun index(i: Int) = if (vertical) i * size + row else row * size + i
                var r = 0
                var g = 0
                var b = 0
                fun add(i: Int, sign: Int) {
                    val p = pixels[index(i.coerceIn(0, size - 1))]
                    r += sign * (p shr 16 and 0xFF)
                    g += sign * (p shr 8 and 0xFF)
                    b += sign * (p and 0xFF)
                }
                for (i in -radius..radius) add(i, 1)
                val window = 2 * radius + 1
                for (i in 0 until size) {
                    line[i] = (0xFF shl 24) or (r / window shl 16) or (g / window shl 8) or (b / window)
                    add(i + radius + 1, 1)
                    add(i - radius, -1)
                }
                for (i in 0 until size) pixels[index(i)] = line[i]
            }
        }
    }
}
