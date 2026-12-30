package io.github.edname.ledmatrix.anim

import io.github.edname.ledmatrix.proto.CoolLed
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GifReaderTest {
    /** Everything our own writer makes comes back unchanged. */
    @Test fun readsWhatWeWrite() {
        val r = Random(5)
        for (n in listOf(2, 10, 16, 100, 256)) {
            val palette = IntArray(n) { r.nextInt(1 shl 24) }
            val frames = List(6) { k -> ByteArray(96 * 24) { i -> if (k > 0 && i % 96 > 60) 0 else r.nextInt(n).toByte() } }
            val g = GifReader(Gif.encode(frames, palette, 96, 24) { 5 + it })
            assertEquals(96 to 24, g.width to g.height)
            assertEquals(List(6) { 50 + it * 10 }, g.delays.toList())
            for (k in frames.indices) assertArrayEquals(IntArray(96 * 24) { palette[frames[k][it].toInt() and 0xFF] }, g.frames[k])
        }
    }

    /** Every pixel of every frame is the same as decoded by ffmpeg (SHA-256 of its rgb24 output). */
    @Test fun readsTheBuiltInAnimations() {
        val expected = mapOf(
            "bedtime-96x20.gif" to (420 to "c86934736bdb66d57568fb1bec7d02ee9f97bfd89caa4ec51c8b92a61331dbff"),
            "snowman-christmas-96x20.gif" to (202 to "ebccaee0dcd50bf616552e2ce9760150dce47b2ea0f6d4ec74829d9686f7fc53"),
            "test-96x20.gif" to (24 to "e1497c93ba9600bc1e316588faa90313cc0a08bf42002bc889a9b6d994ed11e7"),
        )
        for ((name, e) in expected) {
            val g = GifReader(File("src/main/assets/gifs/$name").readBytes())
            assertEquals(96 to 20, g.width to g.height)
            assertEquals(e.first, g.frames.size)
            val sha = MessageDigest.getInstance("SHA-256")
            for (f in g.frames) sha.update(ByteArray(f.size * 3) { (f[it / 3] shr (16 - 8 * (it % 3))).toByte() })
            assertEquals(e.second, sha.digest().joinToString("") { "%02x".format(it) })
        }
    }

    /** The built-in films must fit the CoolLEDU limits without losing too much of their motion. */
    @Test fun builtInAnimationsFitCoolLedU() {
        for ((name, seconds) in mapOf("bedtime-96x20.gif" to 42, "snowman-christmas-96x20.gif" to 20, "test-96x20.gif" to 2)) {
            val g = GifReader(File("src/main/assets/gifs/$name").readBytes())
            val u = CoolLed.show(g.frames.map { GifReader.center(it, 96, 20, 96, 24) }, 96, 24, g.delays.sum() / g.delays.size)
            val bytes = u.sumOf { it.bytes }
            val frames = u.sumOf { (((it.start[5].toInt() and 0xFF) shl 24) + ((it.start[6].toInt() and 0xFF) shl 16) + CoolLed.u16(it.start, 7) - 38) / 4608 }
            println("$name: ${u.size} programs, $frames frames, $bytes bytes")
            assertTrue(bytes <= CoolLed.MAX_BYTES)
            assertTrue("$name $frames", frames >= seconds * 3)
        }
    }

    @Test fun centersSmallerAndLargerPictures() {
        assertArrayEquals(intArrayOf(0, 0, 1, 2, 0, 0), GifReader.center(intArrayOf(1, 2), 2, 1, 2, 3))
        assertArrayEquals(intArrayOf(2), GifReader.center(intArrayOf(1, 2, 3), 1, 3, 1, 1))
    }
}
