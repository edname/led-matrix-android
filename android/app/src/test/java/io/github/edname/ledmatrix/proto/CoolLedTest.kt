package io.github.edname.ledmatrix.proto

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CoolLedTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun bytes(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** The strip's side of [CoolLed.compress]. */
    private fun unpack(d: ByteArray): ByteArray {
        val ring = ByteArray(512); var r = 494; var i = 0
        val out = ByteArrayOutputStream()
        fun put(b: Byte) { out.write(b.toInt()); ring[r] = b; r = (r + 1) and 511 }
        while (i < d.size) {
            val flags = d[i++].toInt()
            for (bit in 0 until 8) {
                if (i >= d.size) break
                if (flags shr bit and 1 == 1) put(d[i++]) else {
                    val b = d[i + 1].toInt() and 0xFF
                    val pos = (d[i].toInt() and 0xFF) or (b and 0xF0 shl 4); i += 2
                    for (k in 0 until (b and 15) + 3) put(ring[(pos + k) and 511])
                }
            }
        }
        return out.toByteArray()
    }

    /** Frames that a real strip accepted. */
    @Test fun commands() {
        assertEquals("01000205" + "1f03", hex(CoolLed.frame(CoolLed.getInfo())))
        assertEquals("0100020605" + "020503", hex(CoolLed.frame(CoolLed.power(true))))
        assertEquals("04ff", hex(CoolLed.light(15)))
        assertEquals("0405", hex(CoolLed.light(1)))
        assertEquals("01020003180000000000", hex(CoolLed.music(2, intArrayOf(0, 3, 24, 0, 0, 0, 0, 0))))
    }

    /** The answer of a real strip, cut in two like notifications may be. */
    @Test fun infoAnswer() {
        val a = CoolLed.Assembler()
        assertTrue(a.feed(bytes("01 00 07 1f 02")).isEmpty())
        val p = a.feed(bytes("05 ff 00 02 05 00 02 05 03")).single()
        assertEquals("1f01ff00010001", hex(p))
        val i = CoolLed.parseInfo(p)!!
        assertEquals(1, i.power)
        assertEquals(15, i.light)
    }

    @Test fun brightnessGoesBothWays() {
        for (v in 1..15) assertEquals(v, CoolLed.parseInfo(byteArrayOf(0x1F, 1) + CoolLed.light(v)[1])!!.light)
    }

    @Test fun assemblerSkipsDamagedFrames() {
        val a = CoolLed.Assembler()
        val good = CoolLed.frame(byteArrayOf(1, 2, 3, 4))
        assertEquals(1, a.feed(bytes("55 03 01 00 09 1f 03") + good).size)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), a.feed(good).single())
    }

    @Test fun compressionIsLossless() {
        val r = Random(1)
        for (d in listOf(ByteArray(0), ByteArray(1), ByteArray(2), ByteArray(5000), r.nextBytes(5000),
            ByteArray(9000) { r.nextInt(3).toByte() }, ByteArray(4000) { (it % 700).toByte() })) assertArrayEquals(d, unpack(CoolLed.compress(d)))
    }

    /** Byte for byte what tools/cool_proto.py makes; that tool was checked on a real strip. */
    @Test fun sameAsTheTestedTool() {
        val frames = List(5) { t -> IntArray(96 * 24) { k ->
            val x = k % 96; val y = k / 96
            if ((x / 9 + y / 5) % 3 != 0) ((x * 7 + t * 3) and 255 shl 16) or ((y * 11) and 255 shl 8) or (((x xor y) * 5 + t) and 255) else 0
        } }
        val u = CoolLed.upload(CoolLed.program(frames, 96, 24, 80), 1, 3)
        assertEquals("01000b0206ff561d6600005a260205020703", hex(CoolLed.frame(u.start)))
        assertEquals(14, u.parts.size)
        val all = u.parts.map { CoolLed.frame(it) }.reduce { a, b -> a + b }
        assertEquals("b8ae342234ce31616921b6fd8e1423c7c487a08dcb33f0555dbebb2891f8ca17",
            hex(MessageDigest.getInstance("SHA-256").digest(all)))
    }

    private fun dot(n: Int) = IntArray(96 * 24).also { it[n] = 0xFFFFFF }

    @Test fun longAnimationIsSplit() {
        val u = CoolLed.show(List(100) { dot(it) }, 96, 24, 100)
        assertEquals(listOf(0 to 3, 1 to 3, 2 to 3), u.map { it.start[9].toInt() to it.start[10].toInt() })
        assertEquals(10 + 28 + 20 * 4608, ((u[2].start[6].toInt() and 0xFF) shl 16) + CoolLed.u16(u[2].start, 7))
    }

    @Test fun equalFramesAreOnePicture() {
        val u = CoolLed.show(List(30) { dot(5) }, 96, 24, 100).single()
        assertEquals(1, u.parts.size)
    }

    /** Noise hardly compresses: frames are left out, the length stays, and it stays within the limits. */
    @Test fun heavyAnimationIsThinned() {
        val r = Random(3)
        val u = CoolLed.show(List(500) { IntArray(96 * 24) { r.nextInt(1 shl 24) } }, 96, 24, 100)
        assertTrue(u.sumOf { it.bytes } <= CoolLed.MAX_BYTES)
        assertTrue(u.sumOf { it.bytes } > CoolLed.MAX_BYTES / 2)
    }

    @Test fun thousandsOfFramesFitNinePrograms() {
        val u = CoolLed.show(List(2000) { dot(it) }, 96, 24, 50, Int.MAX_VALUE)
        assertEquals(9, u.size)
    }
}
