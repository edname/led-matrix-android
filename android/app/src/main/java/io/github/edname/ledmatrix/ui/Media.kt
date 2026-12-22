package io.github.edname.ledmatrix.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import io.github.edname.ledmatrix.anim.Picture
import io.github.edname.ledmatrix.anim.PhotoGif
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/** Reads a photo, GIF or video the user picked, as frames [PhotoGif.STEP_CS] apart. Slow: not for the UI thread. */
object Media {
    private const val PHOTO_SIDE = 1024
    private const val CLIP_SIDE = 320
    private const val MAX_FILE = 40_000_000
    private const val STEP_MS = PhotoGif.STEP_CS * 10
    private const val MAX_FRAMES = PhotoGif.MAX_SECONDS * 1000 / STEP_MS

    /** @param progress frames read so far and in total */
    fun load(c: Context, uri: Uri, progress: (Int, Int) -> Unit): List<Picture> {
        val type = c.contentResolver.getType(uri).orEmpty()
        return when {
            type.startsWith("video/") -> video(c, uri, progress)
            type == "image/gif" -> gif(c, uri, progress)
            else -> listOf(photo(c, uri))
        }
    }

    private fun photo(c: Context, uri: Uri): Picture {
        val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = fit(info.size.width, info.size.height, PHOTO_SIDE)
            d.setTargetSize(w, h)
        }
        return flat(b, b.width, b.height)
    }

    @Suppress("DEPRECATION") // android.graphics.Movie is the only system class that gives access to single GIF frames
    private fun gif(c: Context, uri: Uri, progress: (Int, Int) -> Unit): List<Picture> {
        val bytes = c.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_FILE) } ?: throw IOException("cannot open")
        val m = android.graphics.Movie.decodeByteArray(bytes, 0, bytes.size)
        if (m == null || m.width() <= 0 || m.duration() < 2 * STEP_MS) return listOf(photo(c, uri))
        val (w, h) = fit(m.width(), m.height(), CLIP_SIDE)
        val n = min(MAX_FRAMES, m.duration() / STEP_MS)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        canvas.scale(w.toFloat() / m.width(), h.toFloat() / m.height())
        return List(n) { i ->
            b.eraseColor(Color.TRANSPARENT)
            m.setTime(i * STEP_MS)
            m.draw(canvas, 0f, 0f)
            progress(i + 1, n)
            flat(b, w, h)
        }
    }

    private fun video(c: Context, uri: Uri, progress: (Int, Int) -> Unit): List<Picture> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(c, uri)
            fun meta(key: Int) = r.extractMetadata(key)?.toIntOrNull() ?: 0
            val turned = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            val vw = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH); val vh = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (vw <= 0 || vh <= 0) throw IOException("not a video")
            val (w, h) = if (turned) fit(vh, vw, CLIP_SIDE) else fit(vw, vh, CLIP_SIDE)
            val n = (meta(MediaMetadataRetriever.METADATA_KEY_DURATION) / STEP_MS).coerceIn(1, MAX_FRAMES)
            val out = ArrayList<Picture>(n)
            for (i in 0 until n) {
                val b = r.getScaledFrameAtTime(i * STEP_MS * 1000L, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
                if (b != null) out += flat(b, b.width, b.height)
                progress(i + 1, n)
            }
            if (out.isEmpty()) throw IOException("no frames")
            // Every frame must have the same size, whatever the decoder returned.
            return out.filter { it.w == out[0].w && it.h == out[0].h }
        } finally { r.release() }
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val o = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = read(buf)
            if (n < 0) return o.toByteArray()
            o.write(buf, 0, n)
            if (o.size() > max) throw IOException("file too large")
        }
    }

    private fun fit(w: Int, h: Int, side: Int): Pair<Int, Int> {
        val k = min(1f, side / max(w, h).toFloat())
        return max(1, (w * k).toInt()) to max(1, (h * k).toInt())
    }

    /** The bitmap on black, as plain pixels. */
    private fun flat(b: Bitmap, w: Int, h: Int): Picture {
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val c = px[i]; val a = c ushr 24
            px[i] = if (a == 255) c and 0xFFFFFF else
                ((c shr 16 and 0xFF) * a / 255 shl 16) or ((c shr 8 and 0xFF) * a / 255 shl 8) or ((c and 0xFF) * a / 255)
        }
        return Picture(px, w, h)
    }
}
