package io.github.edname.ledmatrix.proto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.Calendar

/** Golden frames: the exact bytes a real strip accepted (ACK 00) when sent from tools/loy_ble.py. */
class LoyTest {
    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun getDevInfoAll() = assertArrayEquals(
        hex("aa 55 ff ff 0e 00 01 00 c1 03 0a 00 1b 00 04 00 06 00 ff 03"), Loy.frame(Loy.getDevInfoAll(), 1, Loy.TYPE_GET))

    @Test fun timeSync() {
        val c = Calendar.getInstance().apply { set(2026, 11, 17, 19, 36, 22); set(Calendar.MILLISECOND, 518) }
        assertArrayEquals(hex("aa 55 ff ff 11 00 02 00 c1 02 05 09 1a 00 0c 11 13 24 16 06 02 6d 04"), Loy.frame(Loy.timeSync(c), 2))
    }

    @Test fun drawMode() = assertArrayEquals(hex("aa 55 ff ff 09 00 03 00 c1 02 30 01 90 8d 04"), Loy.frame(Loy.drawMode, 3))

    @Test fun clear() = assertArrayEquals(
        hex("aa 55 ff ff 15 00 04 00 c1 02 32 0d 01 00 00 00 00 00 00 00 00 5f 00 13 00 8b 04"),
        Loy.frame(Loy.fillRect(0, 0, 0, 95, 19), 4))

    @Test fun redDiagonal() = assertArrayEquals(
        hex("aa 55 ff ff 18 00 05 00 c1 02 32 10 00 ff 00 00 00 00 00 00 03 00 03 00 80 40 20 10 14 06"),
        Loy.frame(Loy.drawPoints(Loy.rgb(255, 0, 0), listOf(0 to 0, 1 to 1, 2 to 2, 3 to 3)), 5))

    @Test fun greenLine() = assertArrayEquals(
        hex("aa 55 ff ff 15 00 06 00 c1 02 32 0d 00 00 ff 00 04 00 00 00 07 00 00 00 f0 14 06"),
        Loy.frame(Loy.drawPoints(Loy.rgb(0, 255, 0), listOf(4 to 0, 5 to 0, 6 to 0, 7 to 0)), 6))

    @Test fun blueColumn() = assertArrayEquals(
        hex("aa 55 ff ff 18 00 07 00 c1 02 32 10 00 00 00 ff 00 00 04 00 00 00 07 00 80 80 80 80 2b 07"),
        Loy.frame(Loy.drawPoints(Loy.rgb(0, 0, 255), listOf(0 to 4, 0 to 5, 0 to 6, 0 to 7)), 7))

    @Test fun yellowSquare() = assertArrayEquals(
        hex("aa 55 ff ff 15 00 08 00 c1 02 32 0d 01 ff ff 00 00 0a 00 0a 00 0f 00 0f 00 4d 06"),
        Loy.frame(Loy.fillRect(Loy.rgb(255, 255, 0), 10, 10, 15, 15), 8))

    @Test fun pgmPlayOne() = assertArrayEquals(
        hex("aa55ffff46000400c102363e0100000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f303132333435363738393a3b690b"),
        Loy.frame(Loy.pgmPlay(1, (1..60).toList(), 0), 4))

    /** Same GIF upload as tools/loy_proto.py produced; all 15 frames were acknowledged by the strip. */
    @Test fun gifProgramMatchesPython() {
        val gif = File("src/main/assets/gifs/test-96x20.gif").readBytes()
        val frames = Loy.programFrames(Loy.gifProgram(gif, 96, 20, timeSync = 2), 3)
        assertEquals(15, frames.size)
        val sha = MessageDigest.getInstance("SHA-256").digest(frames.reduce { a, b -> a + b }).joinToString("") { "%02x".format(it) }
        assertEquals("6bcdf0d848198c654cebc9be62dcac155f7529f16e8f5531e446e967e6895989", sha)
    }

    @Test fun assemblerSplitFrameAndDevInfo() {
        val f = Loy.frame(hex("1b 16 00 60 00 14 00 07 00 03 08 19 00 00 01 00 ff 01 00 01 02 03 04 05 04 02 00 01 06 02 00 08"), 1, 0x83, 0x81)
        val a = Loy.Assembler()
        assertEquals(0, a.feed(f.copyOfRange(0, 7)).size)
        val got = a.feed(f.copyOfRange(7, f.size))
        assertEquals(1, got.size)
        val d = Loy.parseDevInfo(got[0].payload)
        assertEquals(96, d.width); assertEquals(20, d.height); assertEquals(1, d.power); assertEquals(8, d.light)
    }

    @Test fun ackOk() {
        val a = Loy.Assembler().feed(hex("aa 55 ff ff 07 00 02 00 81 82 00 09 04"))
        assertEquals(1, a.size); assertEquals(2, a[0].sno); assertTrue(a[0].isAck && a[0].ok)
    }

    @Test fun gifInfo() {
        val (w, h, s) = Loy.gifInfo(File("src/main/assets/gifs/snowman-christmas-96x20.gif").readBytes())
        assertEquals(96, w); assertEquals(20, h); assertEquals(20, s)
    }

    @Test fun pictureCoversEveryCellOnce() {
        val w = 96; val h = 20
        val px = IntArray(w * h).also { it[0] = 0xFF0000; it[1] = 0xFF0000; it[w * h - 1] = 0x0000FF }
        val packets = Loy.picture(px, w, h)
        // 1917 black cells → 15 packets of ≤ 128, plus one red and one blue packet
        assertEquals(17, packets.size)
        var cells = 0
        for (p in packets) {
            val body = Loy.tlvs(p)[0].second
            val color = (body[1].toInt() and 0xFF) or ((body[2].toInt() and 0xFF) shl 8) or ((body[3].toInt() and 0xFF) shl 16)
            val x0 = body[4].toInt() and 0xFF; val y0 = body[6].toInt() and 0xFF
            val x1 = body[8].toInt() and 0xFF; val y1 = body[10].toInt() and 0xFF
            val rowBytes = (x1 - x0 + 8) / 8
            for (r in 0..(y1 - y0)) for (c in 0..(x1 - x0)) {
                if ((body[12 + r * rowBytes + c / 8].toInt() shr (7 - c % 8)) and 1 == 1) {
                    cells++
                    val v = px[(y0 + r) * w + x0 + c]
                    assertEquals(Loy.rgb((v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF), color)
                }
            }
        }
        assertEquals(w * h, cells)
    }
}
