package io.github.edname.ledmatrix.anim

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** One letter as a bitmap ([w]×[h], row by row) with its resting place on the strip. */
class Glyph(val x: Int, val y: Int, val w: Int, val h: Int, val bits: BooleanArray)

/** Turns letters into the frames of a looping animation. Plain Kotlin, no Android classes. */
object TextAnim {
    enum class Effect(val label: String) {
        STEADY("Always on"), FLY("Fly in"), TYPE("One by one"), DROP("Drop"), DISSOLVE("Sparkle"), SCROLL("Scroll"), BLINK("Blink")
    }

    const val DELAY_CS = 8
    /** The strip restarts a program after a whole number of seconds: 25 frames × 0.08 s = 2 s. */
    const val FRAME_STEP = 25
    private const val HOLD = 18f
    private const val GAP = 4f
    private const val BLINK_ON = 0.6f         // lit a little longer than dark, so it is easy to read

    /** On/off rounds in 2 s: 1 slow, 2 normal, 3 fast (1.5 a second, far from a strobe). */
    private fun blinks(speed: Float) = (2 * speed).roundToInt().coerceIn(1, 3)

    /** Is blinking text lit in frame [k]? The frame around it uses the same rhythm. */
    fun lit(k: Int, speed: Float): Boolean = (k % FRAME_STEP).toFloat() / FRAME_STEP * blinks(speed) % 1f < BLINK_ON

    /** Letters start one after another ([stagger] frames apart), each moving for [dur] frames. */
    private class Timing(n: Int, val dur: Float, stagger: Float) {
        val stagger = minOf(stagger, MAX_IN / maxOf(1, n))
        val length = (n - 1) * this.stagger + dur
        fun progress(t: Float, i: Int) = ((t - i * stagger) / dur).coerceIn(0f, 1f)
        companion object { const val MAX_IN = 60f }
    }

    private fun timing(e: Effect, n: Int) = when (e) {
        Effect.FLY -> Timing(n, 8f, 7f)
        Effect.TYPE -> Timing(n, 1f, 5f)
        Effect.DROP -> Timing(n, 10f, 5f)
        Effect.DISSOLVE -> Timing(n, 12f, 5f)
        else -> Timing(1, 0f, 0f)
    }

    /**
     * @param pages letters shown together; more than one page when the text does not fit the strip (SCROLL: one page
     *   of any width)
     * @param color palette index of the n-th letter, counted over all pages
     * @param speed 1 = normal, 2 = twice as fast
     * @return frames of palette indexes; 0 is the background
     */
    fun frames(pages: List<List<Glyph>>, effect: Effect, w: Int, h: Int, speed: Float, color: (Int) -> Int): List<ByteArray> {
        val shown = pages.filter { it.isNotEmpty() }
        if (shown.isEmpty()) return listOf(ByteArray(w * h))
        if (effect == Effect.SCROLL) return scroll(shown.flatten(), w, h, speed, color)

        if (effect == Effect.BLINK) return List(shown.size * FRAME_STEP) { k ->
            val p = k / FRAME_STEP
            val first = shown.take(p).sumOf { it.size }
            ByteArray(w * h).also { f -> if (lit(k, speed)) shown[p].forEachIndexed { i, g -> blit(f, w, h, g, g.x, g.y, color(first + i).toByte()) } }
        }

        val times = shown.map { timing(effect, it.size) }
        val lengths = times.map { 2 * it.length + HOLD + GAP }
        val total = lengths.sum()
        val count = roundUp(total / speed)
        val spare = count * speed - total         // the last page simply stays a little longer
        val firstLetter = shown.runningFold(0) { s, p -> s + p.size }

        return List(count) { k ->
            var t = k * speed
            var p = 0
            while (p < shown.size - 1 && t >= lengths[p]) { t -= lengths[p]; p++ }
            val hold = HOLD + if (p == shown.size - 1) spare else 0f
            val f = ByteArray(w * h)
            shown[p].forEachIndexed { i, g ->
                val c = color(firstLetter[p] + i).toByte()
                if (effect == Effect.STEADY) return@forEachIndexed blit(f, w, h, g, g.x, g.y, c)
                val a = times[p].progress(t, i)
                val b = times[p].progress(t - times[p].length - hold, i)
                if (a <= 0f || b >= 1f) return@forEachIndexed
                when (effect) {
                    Effect.FLY -> {
                        val x = if (b > 0f) lerp(g.x, -g.w, b * b) else lerp(w, g.x, 1 - (1 - a) * (1 - a))
                        blit(f, w, h, g, x, g.y, c)
                    }
                    Effect.DROP -> {
                        val y = if (b > 0f) lerp(g.y, h, b * b) else lerp(-g.h, g.y, bounce(a))
                        blit(f, w, h, g, g.x, y, c)
                    }
                    Effect.DISSOLVE -> blit(f, w, h, g, g.x, g.y, c) { x, y -> noise(x, y).let { it < a && it >= b } }
                    else -> if (b <= 0f) blit(f, w, h, g, g.x, g.y, c)
                }
            }
            f
        }
    }

    private fun scroll(line: List<Glyph>, w: Int, h: Int, speed: Float, color: (Int) -> Int): List<ByteArray> {
        val left = line.minOf { it.x }
        val travel = w + line.maxOf { it.x + it.w } - left
        val count = roundUp(travel / (2 * speed))
        return List(count) { k ->
            val shift = w - left - (travel.toFloat() * k / count).roundToInt()
            ByteArray(w * h).also { f -> line.forEachIndexed { i, g -> blit(f, w, h, g, g.x + shift, g.y, color(i).toByte()) } }
        }
    }

    private fun roundUp(frames: Float) = maxOf(1, ceil(frames / FRAME_STEP - 1e-4f).toInt()) * FRAME_STEP
    private fun lerp(a: Int, b: Int, t: Float) = (a + (b - a) * t).roundToInt()

    /** Falls down by 60 % of the time, then one small bounce. */
    private fun bounce(t: Float): Float = if (t < 0.6f) (t / 0.6f).let { it * it }
        else 1f - 0.18f * (1f - abs((t - 0.8f) / 0.2f).let { it * it })

    /** A fixed pseudo-random value 0..1 for every cell. */
    private fun noise(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) and 0xFF) / 256f
    }

    private inline fun blit(f: ByteArray, w: Int, h: Int, g: Glyph, x0: Int, y0: Int, c: Byte, show: (Int, Int) -> Boolean = { _, _ -> true }) {
        for (y in 0 until g.h) for (x in 0 until g.w) {
            val px = x0 + x; val py = y0 + y
            if (g.bits[y * g.w + x] && px in 0 until w && py in 0 until h && show(px, py)) f[py * w + px] = c
        }
    }
}
