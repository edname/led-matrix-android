package io.github.edname.ledmatrix.anim

import kotlin.math.floor
import kotlin.math.roundToInt

/** A frame around the text that makes a sign easier to notice. The text gets the space left inside. */
enum class Border(val label: String) {
    NONE("No frame"), LINE("Frame"), RUNNING("Running"), STRIPES("Stripes"),
    /** On and off together with blinking text, or in turn with it: then the strip is never dark. */
    BLINK("Blinking"), SWAP("In turn");

    private val runs get() = this == RUNNING || this == STRIPES

    /** One thin line and one dark cell: the text gets as much room as possible. */
    private val top get() = if (this == NONE) 0 else 2
    private val side get() = if (this == NONE || this == STRIPES) 0 else 2

    fun innerWidth(w: Int) = w - 2 * side
    fun innerHeight(h: Int) = h - 2 * top

    /**
     * Puts the frame around finished text frames of the inner size.
     * @param colors palette indexes; several are spread along the line (rainbow) and stay in place
     * @param speed 1 = normal; lights move about one cell per frame and end where they started, so the loop is seamless
     */
    fun around(inner: List<ByteArray>, w: Int, h: Int, colors: IntArray, speed: Float): List<ByteArray> {
        if (this == NONE) return inner
        val iw = innerWidth(w); val ih = innerHeight(h); val dx = side; val dy = top
        val length = if (this == STRIPES) w else 2 * (w + h)
        val dashes = maxOf(1, (length / DASH.toFloat()).roundToInt())
        // The lights move by whole dashes per loop.
        val rounds = maxOf(1, (inner.size * speed * dashes / length).roundToInt())
        return inner.mapIndexed { k, src ->
            val f = ByteArray(w * h)
            for (y in 0 until ih) src.copyInto(f, (y + dy) * w + dx, y * iw, (y + 1) * iw)
            if (this == BLINK && !TextAnim.lit(k, speed) || this == SWAP && TextAnim.lit(k, speed)) return@mapIndexed f
            for (y in 0 until h) for (x in 0 until w) {
                val at = position(x, y, w, h)
                if (at < 0) continue
                val p = (at + 0.5f) / length * dashes - rounds * k.toFloat() / inner.size
                if (runs && p - floor(p) >= 0.5f) continue
                f[y * w + x] = colors[at * colors.size / length].toByte()
            }
            f
        }
    }

    /** Distance along the line in the direction the lights run, or -1 outside it. */
    private fun position(x: Int, y: Int, w: Int, h: Int): Int = when {
        y == 0 -> x
        y == h - 1 -> if (this == STRIPES) w - 1 - x else w + h + (w - 1 - x)
        this == STRIPES -> -1
        x == w - 1 -> w + y
        x == 0 -> 2 * w + h + (h - 1 - y)
        else -> -1
    }

    private companion object { const val DASH = 12 }
}
