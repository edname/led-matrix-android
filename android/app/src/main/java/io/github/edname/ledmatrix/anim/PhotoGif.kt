package io.github.edname.ledmatrix.anim

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** One picture, 0xRRGGBB (the top byte is ignored), row by row. */
class Picture(val px: IntArray, val w: Int, val h: Int)

/**
 * Turns photos, GIFs and videos from the phone into a small GIF for the strip: cut out a window, shrink it, reduce the
 * colours, and keep the file at a size that uploads in a reasonable time. No Android classes, so it can be unit tested.
 */
object PhotoGif {
    /** Source frames are sampled at this step. */
    const val STEP_CS = 10
    const val MAX_SECONDS = 10
    const val MAX_BYTES = 120_000

    class Result(val gif: ByteArray, val frames: List<ByteArray>, val palette: IntArray, val seconds: Int) {
        /** Average time per frame, for the preview. */
        val delayMs get() = seconds * 1000L / frames.size
    }

    /**
     * Shrinks the window that starts at ([left], [top]) and is [width] source pixels wide to [w]×[h] by averaging the
     * area under each LED. Everything outside the picture is black.
     */
    fun shrink(p: Picture, left: Float, top: Float, width: Float, w: Int, h: Int): IntArray {
        val step = width / w
        return IntArray(w * h) { i ->
            val x0 = left + (i % w) * step; val y0 = top + (i / w) * step
            var r = 0f; var g = 0f; var b = 0f
            for (y in max(0, floor(y0).toInt()) until min(p.h, ceil(y0 + step).toInt())) {
                val wy = min(y + 1f, y0 + step) - max(y.toFloat(), y0)
                for (x in max(0, floor(x0).toInt()) until min(p.w, ceil(x0 + step).toInt())) {
                    val a = wy * (min(x + 1f, x0 + step) - max(x.toFloat(), x0))
                    if (a <= 0f) continue
                    val c = p.px[y * p.w + x]
                    r += a * (c shr 16 and 0xFF); g += a * (c shr 8 and 0xFF); b += a * (c and 0xFF)
                }
            }
            val s = step * step
            rgb(r / s, g / s, b / s)
        }
    }

    /** Stronger colours and darker shadows: LEDs make dark greys glow, so photos look pale without it. */
    fun vivid(px: IntArray): IntArray = IntArray(px.size) { i ->
        val c = px[i]
        val v = floatArrayOf((c shr 16 and 0xFF).toFloat(), (c shr 8 and 0xFF).toFloat(), (c and 0xFF).toFloat())
        val grey = 0.3f * v[0] + 0.59f * v[1] + 0.11f * v[2]
        for (k in 0..2) v[k] = 255f * ((grey + (v[k] - grey) * 1.4f).coerceIn(0f, 255f) / 255f).pow(1.4f)
        rgb(v[0], v[1], v[2])
    }

    private fun rgb(r: Float, g: Float, b: Float) =
        (r.roundToInt().coerceIn(0, 255) shl 16) or (g.roundToInt().coerceIn(0, 255) shl 8) or b.roundToInt().coerceIn(0, 255)

    /**
     * Makes the GIF. A single frame becomes a still picture; an animation is a list of frames [STEP_CS] apart. The strip
     * counts program time in whole seconds, so short animations are repeated until the length is close to a whole number.
     */
    fun make(frames: List<IntArray>, w: Int, h: Int, maxBytes: Int = MAX_BYTES): Result {
        require(frames.isNotEmpty()) { "no frames" }
        if (frames.size == 1) return encode(listOf(frames[0], frames[0]), 256, w, h, 3)
        var last: Result? = null
        for ((colors, skip) in STEPS) {
            val some = frames.filterIndexed { i, _ -> i % skip == 0 }
            if (some.size < 2) break
            val all = List(loops(frames.size)) { some }.flatten()
            last = encode(all, colors, w, h, whole(loops(frames.size) * frames.size))
            if (last.gif.size <= maxBytes) return last
        }
        return last ?: encode(frames, 16, w, h, whole(frames.size))
    }

    private val STEPS = listOf(128 to 1, 64 to 1, 32 to 1, 64 to 2, 32 to 2, 16 to 2, 16 to 3)

    private fun whole(frames: Int) = max(1, (frames * STEP_CS / 100f).roundToInt())

    /** How many times to repeat an animation of [n] frames: the fewest that end within 5 % of a whole second. */
    internal fun loops(n: Int): Int {
        fun error(k: Int): Float { val s = k * n * STEP_CS / 100f; return abs(s - whole(k * n)) / s }
        val options = (1..6).filter { it == 1 || it * n * STEP_CS <= 600 }
        return options.firstOrNull { error(it) <= 0.05f } ?: options.minBy { error(it) }
    }

    private fun encode(frames: List<IntArray>, colors: Int, w: Int, h: Int, seconds: Int): Result {
        val palette = palette(frames, colors)
        val near = HashMap<Int, Byte>()
        val seen = HashMap<IntArray, ByteArray>()            // repeated loops share their arrays
        val idx = frames.map { f ->
            seen.getOrPut(f) { ByteArray(f.size) { i -> near.getOrPut(f[i]) { nearest(palette, f[i]).toByte() } } }
        }
        // GIF time has steps of 1/100 s; spread the rounding so that the whole is exact.
        val cs = seconds * 100
        val gif = Gif.encode(idx, palette, w, h) { i -> cs * (i + 1) / idx.size - cs * i / idx.size }
        return Result(gif, idx, palette, seconds)
    }

    private fun nearest(palette: IntArray, c: Int): Int {
        var best = 0; var bestD = Int.MAX_VALUE
        for (i in palette.indices) {
            val p = palette[i]
            val r = (p shr 16 and 0xFF) - (c shr 16 and 0xFF); val g = (p shr 8 and 0xFF) - (c shr 8 and 0xFF); val b = (p and 0xFF) - (c and 0xFF)
            val d = 3 * r * r + 6 * g * g + b * b
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    /** Median cut: at most [n] colours that represent all pixels of all frames. */
    fun palette(frames: List<IntArray>, n: Int): IntArray {
        // count, sum r, sum g, sum b per 5-bit-per-channel bucket
        val count = IntArray(1 shl 15); val sum = Array(3) { LongArray(1 shl 15) }
        for (f in frames) for (c in f) {
            val k = (c shr 9 and 0x7C00) or (c shr 6 and 0x3E0) or (c shr 3 and 0x1F)
            count[k]++
            sum[0][k] += (c shr 16 and 0xFF).toLong(); sum[1][k] += (c shr 8 and 0xFF).toLong(); sum[2][k] += (c and 0xFF).toLong()
        }
        fun ch(k: Int, c: Int) = k shr (10 - 5 * c) and 0x1F
        fun range(box: List<Int>, c: Int) = box.maxOf { ch(it, c) } - box.minOf { ch(it, c) }
        class Box(val keys: List<Int>) {
            val wide = (0..2).maxBy { range(keys, it) }
            val size = keys.sumOf { count[it].toLong() }
            /** Big and colourful boxes are split first. */
            val score = if (keys.size < 2) 0.0 else range(keys, wide) * size.toDouble().pow(0.5)
        }
        val boxes = mutableListOf(Box(count.indices.filter { count[it] > 0 }))
        while (boxes.size < n) {
            val b = boxes.maxBy { it.score }
            if (b.score == 0.0) break
            val sorted = b.keys.sortedBy { ch(it, b.wide) }
            var half = 0L; var cut = 0
            while (cut < sorted.size - 1 && (cut == 0 || half + count[sorted[cut]] <= b.size / 2)) half += count[sorted[cut++]]
            boxes.remove(b); boxes += Box(sorted.subList(0, cut)); boxes += Box(sorted.subList(cut, sorted.size))
        }
        return boxes.map { b ->
            fun avg(c: Int) = b.keys.sumOf { sum[c][it] }.toFloat() / b.size
            rgb(avg(0), avg(1), avg(2))
        }.toIntArray()
    }
}
