package io.github.edname.ledmatrix.anim

import io.github.edname.ledmatrix.proto.Loy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class PhotoGifTest {
    private val w = 96
    private val h = 20

    /** Moving colour waves with camera-like noise: harder to compress than most real clips. */
    private fun clip(n: Int): List<IntArray> {
        val r = Random(5)
        return List(n) { t -> IntArray(w * h) { i ->
            fun v(k: Float) = (127 + 110 * sin(i % w * k + i / w * 0.2f + t * 0.3f) + r.nextInt(-9, 10)).toInt().coerceIn(0, 255)
            (v(0.05f) shl 16) or (v(0.08f) shl 8) or v(0.03f)
        } }
    }

    @Test fun shrinkAveragesTheArea() {
        val p = Picture(IntArray(16) { if (it % 2 == 0) 0xFFFFFF else 0 }, 4, 4)
        assertArrayEquals(IntArray(4) { 0x808080 }, PhotoGif.shrink(p, 0f, 0f, 4f, 2, 2))
        assertArrayEquals(p.px, PhotoGif.shrink(p, 0f, 0f, 4f, 4, 4))
    }

    @Test fun outsideThePictureIsBlack() {
        val p = Picture(IntArray(16) { 0xFF0000 }, 4, 4)
        val out = PhotoGif.shrink(p, -4f, 0f, 12f, 12, 4)
        out.forEachIndexed { i, c -> assertEquals(if (i % 12 in 4..7) 0xFF0000 else 0, c) }
    }

    @Test fun enlargesTinyPictures() {
        val p = Picture(intArrayOf(0x10, 0x20), 2, 1)
        assertArrayEquals(intArrayOf(0x10, 0x10, 0x20, 0x20), PhotoGif.shrink(p, 0f, 0f, 2f, 4, 1))
    }

    @Test fun fewColoursAreKeptExactly() {
        val colors = intArrayOf(0, 0xFFFFFF, 0xFF0000, 0x00D040)
        val f = IntArray(w * h) { colors[it % 4] }
        val r = PhotoGif.make(listOf(f), w, h)
        assertEquals(colors.toSet(), r.palette.toSet())
        assertArrayEquals(f, IntArray(f.size) { r.palette[r.frames[0][it].toInt() and 0xFF] })
    }

    @Test fun photoWith256ColoursSurvivesTheGif() {
        val r = Random(3)
        val res = PhotoGif.make(listOf(IntArray(w * h) { r.nextInt(0x1000000) }), w, h)
        assertEquals(256, res.palette.size)
        assertEquals(Triple(w, h, 3), Loy.gifInfo(res.gif))
        TextAnimTest().decode(res.gif).zip(res.frames).forEach { (a, b) -> assertArrayEquals(b, a) }
    }

    @Test fun longClipFitsTheLimit() {
        val r = PhotoGif.make(clip(100), w, h)
        File("build/photo-test.gif").writeBytes(r.gif)
        assertTrue("${r.gif.size} bytes", r.gif.size <= PhotoGif.MAX_BYTES)
        assertEquals(10, r.seconds)
        assertEquals(r.frames.size, TextAnimTest().decode(r.gif).size)
    }

    @Test fun lengthIsCloseToWholeSeconds() {
        for (n in 2..100) {
            val total = PhotoGif.loops(n) * n * PhotoGif.STEP_CS / 100f
            assertTrue("$n frames: $total s", total <= 10f)
            // The rest is made up by playing slightly faster or slower.
            if (n >= 6) assertTrue("$n frames: $total s", abs(total - Math.round(total)) / total <= 0.15f)
        }
        for (n in listOf(6, 13, 24, 34, 57, 100)) {
            val r = PhotoGif.make(List(n) { t -> IntArray(w * h) { if ((it + t) % 7 == 0) 0xFFFFFF else 0 } }, w, h)
            val g = r.gif
            val cs = (0 until g.size - 6).filter { g[it] == 0x21.toByte() && g[it + 1] == 0xF9.toByte() && g[it + 2] == 4.toByte() }
                .sumOf { (g[it + 4].toInt() and 0xFF) + (g[it + 5].toInt() and 0xFF shl 8) }
            assertEquals("$n frames", r.seconds * 100, cs)
        }
    }

    @Test fun vividKeepsBlackAndWhite() =
        assertArrayEquals(intArrayOf(0, 0xFFFFFF), PhotoGif.vivid(intArrayOf(0, 0xFFFFFF)))
}
