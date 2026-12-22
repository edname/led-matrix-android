package io.github.edname.ledmatrix.anim

import io.github.edname.ledmatrix.proto.LiveDiff
import io.github.edname.ledmatrix.proto.Loy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class MusicTest {
    private val rate = 44100
    private val hop = 1024

    private fun run(seconds: Float, signal: (Float) -> Float): List<Sound> {
        val sp = Spectrum(rate)
        return List((seconds * rate / hop).toInt()) { k ->
            sp.feed(ShortArray(hop) { ((signal((k * hop + it) / rate.toFloat())).coerceIn(-1f, 1f) * 32767).toInt().toShort() })
        }
    }

    private fun tone(hz: Float, amp: Float = 0.1f) = { t: Float -> amp * sin(2 * PI * hz * t).toFloat() }

    /** 120 beats a minute: a kick on every beat, a melody and some hiss. */
    private fun song(t: Float): Float {
        val b = t % 0.5f
        val kick = 0.5f * exp(-b * 14) * sin(2 * PI * 80 * b).toFloat()
        val note = floatArrayOf(330f, 440f, 554f, 660f)[(t * 4).toInt() % 4]
        val n = t % 0.25f
        return kick + 0.12f * exp(-n * 6) * sin(2 * PI * note * t).toFloat() + 0.02f * exp(-n * 25) * (noise.nextFloat() * 2 - 1)
    }
    private val noise = Random(5)

    @Test fun silenceAndRoomNoiseStayDark() {
        val r = Random(1)
        for (s in run(1f) { 0f } + run(1f) { (r.nextFloat() - 0.5f) * 0.0006f }) {
            assertEquals(0f, s.level, 0.02f); assertTrue(!s.beat)
        }
    }

    @Test fun toneLightsItsOwnBand() {
        fun top(hz: Float) = run(0.5f, tone(hz)).last().bands.let { b -> b.indices.maxBy { b[it] } }
        val low = top(100f); val mid = top(1000f); val high = top(8000f)
        assertTrue("$low < $mid < $high", low < 5 && mid in 15..19 && high in 27..31)
    }

    @Test fun quietAndLoudMusicBothFillThePicture() {
        for (amp in listOf(0.01f, 0.5f)) assertTrue(run(0.5f, tone(440f, amp)).last().bands.max() > 0.95f)
    }

    @Test fun findsTheBeat() {
        val beats = run(8f, ::song).drop(43).count { it.beat }
        assertTrue("$beats beats in 7 s at 120 bpm", beats in 12..16)
    }

    @Test fun visualsMoveWithTheSongAndUseFewColours() {
        val sounds = run(4f, ::song)
        for (k in Visuals.Kind.entries) {
            val v = Visuals(96, 20, Random(3))
            val frames = sounds.map { v.render(k, it, hop / rate.toFloat()) }
            assertTrue("$k", frames.all { f -> f.all { it in 0..4 } })
            assertTrue("$k moves", frames.map { it.contentHashCode() }.toSet().size > 10)
            File("build/visual-$k.gif").writeBytes(
                Gif.encode(frames.filterIndexed { i, _ -> i % 3 == 0 }, intArrayOf(0, 0x00D040, 0xFFD800, 0xFF0000, 0xFFFFFF), 96, 20, 7))
        }
    }

    @Test fun visualsFitOtherSizes() {
        for ((w, h) in listOf(64 to 64, 32 to 16, 128 to 32)) for (k in Visuals.Kind.entries) {
            val v = Visuals(w, h, Random(3)); run(1f, ::song).forEach { v.render(k, it, 0.023f) }
        }
    }

    /** Draws packets the way the strip does and checks that it ends up with the wanted picture. */
    @Test fun liveDiffConverges() {
        val r = Random(4); val w = 96; val h = 20
        val d = LiveDiff(w, h); val strip = IntArray(w * h) { 77 }
        val colors = intArrayOf(0, Loy.rgb(255, 0, 0), Loy.rgb(0, 255, 0), Loy.rgb(0, 0, 255), Loy.rgb(255, 255, 255))
        repeat(5) { round ->
            val want = IntArray(w * h) { colors[r.nextInt(5)] }
            var packets = 0
            while (true) {
                val p = d.next(want) ?: break
                packets++
                assertTrue("one BLE frame", Loy.frame(p.payload, 1).size <= Loy.SINGLE_FRAME_MAX)
                if (round == 2 && packets == 1) { d.lost(p); continue }        // not confirmed: must be repeated
                draw(strip, w, p.payload)
            }
            assertTrue("$packets packets", packets <= 6)
            assertArrayEquals(want, strip)
        }
        assertNull(d.next(strip.copyOf()))
    }

    private fun draw(strip: IntArray, w: Int, b: ByteArray) {
        val (tag, v) = Loy.tlvs(b).single()
        assertEquals(0x32, tag)
        fun u(i: Int, n: Int) = (0 until n).sumOf { (v[i + it].toInt() and 0xFF) shl (8 * it) }
        val color = u(1, 3); val x0 = u(4, 2); val y0 = u(6, 2); val x1 = u(8, 2); val y1 = u(10, 2)
        val row = (x1 - x0) / 8 + 1
        for (y in y0..y1) for (x in x0..x1) {
            val bit = v[12 + (y - y0) * row + (x - x0) / 8].toInt() shr (7 - (x - x0) % 8) and 1
            if (bit == 1) strip[y * w + x] = color
        }
    }
}
