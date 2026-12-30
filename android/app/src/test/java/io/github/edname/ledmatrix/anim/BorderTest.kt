package io.github.edname.ledmatrix.anim

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BorderTest {
    private val sizes = listOf(96 to 24, 96 to 20, 64 to 16)
    private fun inner(b: Border, w: Int, h: Int, n: Int = 25) =
        List(n) { ByteArray(b.innerWidth(w) * b.innerHeight(h)) { 5 } }

    @Test fun textStaysUntouchedWithADarkGap() {
        for ((w, h) in sizes) for (b in Border.entries) {
            val iw = b.innerWidth(w); val ih = b.innerHeight(h)
            for (f in b.around(inner(b, w, h), w, h, intArrayOf(9), 1f)) {
                assertEquals("$b $w×$h", iw * ih, f.count { it.toInt() == 5 })
                val x0 = (w - iw) / 2; val y0 = (h - ih) / 2
                for (y in 0 until h) for (x in 0 until w) if (f[y * w + x].toInt() == 9) {
                    val gapX = maxOf(x0 - x, x - (x0 + iw - 1)); val gapY = maxOf(y0 - y, y - (y0 + ih - 1))
                    assertTrue("$b touches the text at $x,$y", maxOf(gapX, gapY) >= 2)
                }
            }
        }
    }

    @Test fun steadyFrameIsClosedAndStill() {
        val f = Border.LINE.around(inner(Border.LINE, 96, 24), 96, 24, intArrayOf(9), 1f)
        assertEquals(2 * (96 + 24) - 4, f[0].count { it.toInt() == 9 })
        f.forEach { assertArrayEquals(f[0], it) }
    }

    /** Every light moves by at most one cell per frame at normal speed, also from the last frame to the first. */
    @Test fun lightsRunWithoutAJump() {
        for ((w, h) in sizes) for (b in listOf(Border.RUNNING, Border.STRIPES)) for (colors in listOf(intArrayOf(9), IntArray(8) { it + 1 })) {
            val f = b.around(inner(b, w, h, 50), w, h, colors, 1f)
            fun changed(a: ByteArray, c: ByteArray) = (0 until w).count { a[it] != c[it] }        // in the top row
            val moves = f.indices.map { changed(f[it], f[(it + 1) % f.size]) }
            assertTrue("$b moves", moves.sum() > 0)
            assertTrue("$b ${colors.size} last step ${moves.last()} of ${moves.max()}", moves.last() <= moves.dropLast(1).max())
            assertTrue("$b $w×$h ${moves.max()}", moves.max() <= 2 * (w / 12 + 2) * 2)
        }
    }

    @Test fun rainbowUsesAllColours() {
        val c = IntArray(8) { it + 1 }
        for (b in Border.entries - Border.NONE) {
            val n = b.innerWidth(96) * b.innerHeight(24)
            val f = b.around(List(25) { ByteArray(n) }, 96, 24, c, 1f)
            assertEquals("$b", c.toSet(), f.flatMap { x -> x.map { it.toInt() } }.toSet() - 0)
        }
    }

    /** Blinking text of five solid letters inside each kind of blinking frame. */
    @Test fun frameBlinksWithTheTextOrInTurn() {
        for (speed in listOf(0.6f, 1f, 1.7f)) for (b in listOf(Border.BLINK, Border.SWAP)) {
            val iw = b.innerWidth(96); val ih = b.innerHeight(24)
            val word = List(5) { Glyph(it * 12, 2, 10, 12, BooleanArray(120) { true }) }
            val text = TextAnim.frames(listOf(word), TextAnim.Effect.BLINK, iw, ih, speed) { 5 }
            for (f in b.around(text, 96, 24, intArrayOf(9), speed)) {
                val textOn = f.any { it.toInt() == 5 }; val frameOn = f.any { it.toInt() == 9 }
                assertEquals("$b $speed", if (b == Border.BLINK) textOn else !textOn, frameOn)
            }
        }
    }

    @Test fun noFrameChangesNothing() {
        val f = inner(Border.NONE, 96, 20)
        assertTrue(Border.NONE.around(f, 96, 20, intArrayOf(9), 1f) === f)
    }
}
