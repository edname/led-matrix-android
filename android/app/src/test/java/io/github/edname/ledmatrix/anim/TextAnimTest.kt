package io.github.edname.ledmatrix.anim

import io.github.edname.ledmatrix.proto.Loy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class TextAnimTest {
    private val w = 96
    private val h = 20
    private val palette = intArrayOf(0, 0xFF0000, 0x00FF00, 0x0000FF)
    /** Five solid 10×14 "letters", centred. */
    private val word = List(5) { Glyph(20 + it * 12, 3, 10, 14, BooleanArray(140) { true }) }

    private fun visible(f: ByteArray) = f.filter { it.toInt() != 0 }.toSet().size
    private fun make(e: TextAnim.Effect, speed: Float = 1f, pages: List<List<Glyph>> = listOf(word)) =
        TextAnim.frames(pages, e, w, h, speed) { it + 1 }

    @Test fun lettersComeAndGoOneByOne() {
        val seen = make(TextAnim.Effect.TYPE).map { visible(it) }
        assertEquals(0, seen.first())
        assertEquals(5, seen.max())
        seen.zipWithNext { a, b -> assertTrue("one letter at a time: $a -> $b", kotlin.math.abs(a - b) <= 1) }
        assertEquals(0, seen.last())
    }

    @Test fun everyEffectLastsWholeSecondsAndShowsTheWholeWord() {
        val full = ByteArray(w * h).also { f -> word.forEachIndexed { i, g -> for (y in 0 until g.h) for (x in 0 until g.w) f[(g.y + y) * w + g.x + x] = (i + 1).toByte() } }
        for (e in TextAnim.Effect.entries) for (speed in listOf(0.6f, 1f, 1.7f)) {
            val fr = make(e, speed)
            assertEquals("$e", 0, fr.size * TextAnim.DELAY_CS % 100)
            assertTrue("$e $speed shows the word", fr.any { it.contentEquals(full) } || e == TextAnim.Effect.SCROLL && fr.any { visible(it) == 5 })
        }
    }

    /** Blinks without a pause, also over the loop, and never faster than 1.5 times a second. */
    @Test fun blinkingNeverStops() {
        for ((speed, rounds) in mapOf(0.6f to 1, 1f to 2, 1.7f to 3)) {
            val on = make(TextAnim.Effect.BLINK, speed).map { visible(it) == 5 }
            assertEquals(25, on.size)
            assertEquals(rounds, on.indices.count { on[it] && !on[(it + on.size - 1) % on.size] })
            assertTrue(on.count { it } in 14..17)
        }
        val two = make(TextAnim.Effect.BLINK, pages = listOf(word.take(2), word.drop(2))).map { visible(it) }
        assertEquals(setOf(0, 2, 3), two.toSet())
    }

    /** For a sign in the street: the word never disappears. */
    @Test fun steadyTextIsAlwaysVisible() {
        val fr = make(TextAnim.Effect.STEADY)
        assertTrue(fr.all { visible(it) == 5 })
        val two = make(TextAnim.Effect.STEADY, pages = listOf(word.take(2), word.drop(2)))
        assertTrue(two.all { visible(it) in 2..3 })
    }

    @Test fun framedTextStaysSmall() {
        for (e in TextAnim.Effect.entries) for (b in Border.entries) {
            val iw = b.innerWidth(w); val ih = b.innerHeight(h)
            val fr = b.around(TextAnim.frames(listOf(word.map { Glyph(it.x, 0, it.w, 14, it.bits) }), e, iw, ih, 1f) { it % 8 + 1 }, w, h, IntArray(8) { it + 1 }, 1f)
            val size = Gif.encode(fr, palette, w, h, TextAnim.DELAY_CS).size
            println("framed $e $b: ${fr.size} frames, $size bytes")
            assertTrue("$e $b: $size bytes", size < 54_000)
        }
    }

    @Test fun pagesFollowEachOther() {
        val fr = make(TextAnim.Effect.FLY, pages = listOf(word.take(2), word.drop(2)))
        val sets = fr.map { f -> f.map { it.toInt() }.filter { it != 0 }.toSet() }
        assertTrue(sets.none { s -> s.any { it <= 2 } && s.any { it > 2 } })
        assertTrue(setOf(1, 2) in sets && setOf(3, 4, 5) in sets)
    }

    @Test fun gifDecodesToTheSameFrames() {
        val noise = Random(1).let { r -> List(3) { ByteArray(w * h) { r.nextInt(4).toByte() } } }   // fills the LZW table
        val frames = make(TextAnim.Effect.DISSOLVE) + noise
        val gif = Gif.encode(frames, palette, w, h, TextAnim.DELAY_CS)
        val back = decode(gif)
        assertEquals(frames.size, back.size)
        frames.zip(back).forEach { (a, b) -> assertArrayEquals(a, b) }
    }

    @Test fun lzwTableOverflow() {
        val big = 200
        val f = Random(2).let { r -> ByteArray(big * big) { r.nextInt(16).toByte() } }
        assertArrayEquals(f, decode(Gif.encode(listOf(f), palette, big, big, 8)).single())
    }

    @Test fun sizeAndDurationForTheStrip() {
        val fr = make(TextAnim.Effect.FLY)
        val gif = Gif.encode(fr, palette, w, h, TextAnim.DELAY_CS)
        File("build/text-anim-test.gif").writeBytes(gif)
        assertEquals(Triple(w, h, fr.size * TextAnim.DELAY_CS / 100), Loy.gifInfo(gif))
        assertTrue("${gif.size} bytes", gif.size < 54_000)
    }

    @Test fun longestTextStaysSmall() {
        // 40 letters at the slowest speed, with ragged edges like real glyphs
        fun letter(x: Int) = Glyph(x, 3, 10, 14, BooleanArray(140) { (it % 10 + it / 10 * 3) % 7 != 0 })
        val pages = List(5) { List(8) { letter(it * 12) } }
        val line = listOf(List(40) { letter(it * 12) })
        for (e in TextAnim.Effect.entries) {
            val fr = TextAnim.frames(if (e == TextAnim.Effect.SCROLL) line else pages, e, w, h, 0.6f) { it % 8 + 1 }
            val size = Gif.encode(fr, palette, w, h, TextAnim.DELAY_CS).size
            assertTrue("$e: $size bytes", size < if (e == TextAnim.Effect.SCROLL) 160_000 else 70_000)
        }
    }

    /** A small independent GIF reader: opaque frames, possibly partial, with a global table. */
    internal fun decode(g: ByteArray): List<ByteArray> {
        fun u(i: Int) = g[i].toInt() and 0xFF
        var i = 13 + 3 * (2 shl (u(10) and 7))
        val out = mutableListOf<ByteArray>()
        fun le(k: Int) = u(k) or (u(k + 1) shl 8)
        val gw = le(6)
        var screen = ByteArray(gw * le(8))
        while (u(i) != 0x3B) {
            if (u(i) == 0x21) { i += 2; while (u(i) != 0) i += u(i) + 1; i++; continue }
            assertEquals(0x2C, u(i))
            val x = le(i + 1); val y = le(i + 3); val fw = le(i + 5); val fh = le(i + 7)
            i += 10
            val min = u(i++)
            val data = mutableListOf<Int>()
            while (u(i) != 0) { for (k in 1..u(i)) data += u(i + k); i += u(i) + 1 }
            i++
            val part = unlzw(data.toIntArray(), min)
            assertEquals(fw * fh, part.size)
            screen = screen.copyOf()
            part.forEachIndexed { k, v -> screen[(y + k / fw) * gw + x + k % fw] = v }
            out += screen
        }
        return out
    }

    private fun unlzw(d: IntArray, min: Int): ByteArray {
        val clear = 1 shl min
        var size = min + 1; var pos = 0
        val out = mutableListOf<Byte>()
        val table = ArrayList<ByteArray>()
        fun reset() { table.clear(); for (k in 0 until clear + 2) table += byteArrayOf(k.toByte()); size = min + 1 }
        reset()
        var prev: ByteArray? = null
        while (true) {
            var code = 0
            for (k in 0 until size) code = code or ((d[(pos + k) / 8] shr ((pos + k) % 8) and 1) shl k)
            pos += size
            if (code == clear) { reset(); prev = null; continue }
            if (code == clear + 1) return out.toByteArray()
            val p = prev
            val cur = if (code < table.size) table[code] else p!! + p[0]
            out += cur.toList()
            if (p != null && table.size < 4096) table += p + cur[0]
            if (table.size == 1 shl size && size < 12) size++
            prev = cur
        }
    }
}
