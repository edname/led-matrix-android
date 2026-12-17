package io.github.edname.ledmatrix.proto

import java.io.ByteArrayOutputStream
import java.util.Calendar

/**
 * LOY SPACE BLE protocol (docs/protocol.md). A faithful port of tools/loy_proto.py; both were checked against a real
 * 96×20 strip (firmware V2.9.1#V15). Pure functions, covered by JVM unit tests.
 */
object Loy {
    const val SERVICE = "0000fff0-0000-1000-8000-00805f9b34fb"
    const val CHAR_WRITE = "0000fff2-0000-1000-8000-00805f9b34fb"
    const val CHAR_NOTIFY = "0000fff1-0000-1000-8000-00805f9b34fb"
    const val CCCD = "00002902-0000-1000-8000-00805f9b34fb"
    val NAME_PREFIXES = listOf("YS", "TL")
    const val WRITE_CHUNK = 180
    const val FLAGS_ACK = 0xC1
    const val TYPE_SET = 2
    const val TYPE_GET = 3
    const val CHUNK = 960
    const val SINGLE_FRAME_MAX = 997

    /** Strip colour: R in the low byte, so the bytes go on air as R G B. */
    fun rgb(r: Int, g: Int, b: Int): Int = r + (g shl 8) + (b shl 16)

    private fun ByteArrayOutputStream.le(v: Int, n: Int) { for (i in 0 until n) write((v shr (8 * i)) and 0xFF) }
    private fun ByteArrayOutputStream.b(vararg v: Int) { for (x in v) write(x and 0xFF) }
    private fun build(f: ByteArrayOutputStream.() -> Unit) = ByteArrayOutputStream().apply(f).toByteArray()

    /** TLV length: < 128 → 1 byte; `81 n`; `82 lo hi`. */
    fun tlvLen(n: Int): ByteArray = when {
        n < 128 -> byteArrayOf(n.toByte())
        n < 256 -> byteArrayOf(0x81.toByte(), n.toByte())
        else -> byteArrayOf(0x82.toByte(), (n and 0xFF).toByte(), ((n shr 8) and 0xFF).toByte())
    }

    /** `AA 55 FF FF LEN SNO FLAGS TYPE PAYLOAD SUM`, all little-endian; SUM = sum of the preceding bytes. */
    fun frame(payload: ByteArray, sno: Int, type: Int = TYPE_SET, flags: Int = FLAGS_ACK): ByteArray {
        val hasSum = (flags shr 7) == 1
        val head = build {
            b(0xAA, 0x55, 0xFF, 0xFF)
            le(payload.size + (if (hasSum) 2 else 0) + 4, 2)
            le(sno and 0xFFFF, 2)
            b(flags, type)
            write(payload)
        }
        if (!hasSum) return head
        val sum = head.sumOf { it.toInt() and 0xFF } and 0xFFFF
        return head + byteArrayOf((sum and 0xFF).toByte(), (sum shr 8).toByte())
    }

    fun power(on: Boolean) = build { b(0x04, 0x02, 0x00, if (on) 1 else 0) }
    fun light(v: Int) = build { b(0x06, 0x02, 0x00, if (v == 0) 15 else v.coerceIn(1, 15)) }
    fun game(id: Int) = build { b(0x30, 0x01, id + 128) }
    /** Free-draw mode (game 16). */
    val drawMode get() = game(16)
    fun getDevInfoAll() = build { b(0x0A, 0x00, 0x1B, 0x00, 0x04, 0x00, 0x06, 0x00) }
    fun getPgmPlay() = build { b(0x36, 0x00) }

    fun timeSync(c: Calendar = Calendar.getInstance()) = build {
        b(0x05, 0x09); le(c.get(Calendar.YEAR) - 2000, 2)
        b(c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY),
            c.get(Calendar.MINUTE), c.get(Calendar.SECOND))
        le(c.get(Calendar.MILLISECOND), 2)
    }

    /** rt_draw type 1: filled rectangle (black = clear). */
    fun fillRect(color: Int, x0: Int, y0: Int, x1: Int, y1: Int) = build {
        b(0x32, 13, 0x01); le(color, 3); b(0); le(x0, 2); le(y0, 2); le(x1, 2); le(y1, 2)
    }

    /** rt_draw type 0: points of one colour as a 1-bit bitmap (MSB first, rows padded to bytes) in their bounding box. */
    fun drawPoints(color: Int, pts: Collection<Pair<Int, Int>>): ByteArray {
        val x0 = pts.minOf { it.first }; val x1 = pts.maxOf { it.first }
        val y0 = pts.minOf { it.second }; val y1 = pts.maxOf { it.second }
        val w = x1 - x0 + 1; val h = y1 - y0 + 1
        val set = pts.toHashSet()
        val body = build {
            b(0); le(color, 3); le(x0, 2); le(y0, 2); le(x1, 2); le(y1, 2)
            for (row in 0 until h) {
                var acc = 0; var shift = 7
                for (col in 0 until w) {
                    if (Pair(x0 + col, y0 + row) in set) acc = acc or (1 shl shift)
                    if (shift == 0) { write(acc); acc = 0; shift = 7 } else shift--
                }
                if (shift < 7) write(acc)
            }
        }
        return byteArrayOf(0x32) + tlvLen(body.size) + body
    }

    /**
     * A whole picture as rt_draw bitmap packets: every cell gets its colour, black included, ≤ [perPacket] points per
     * packet (the vendor app sends at most 129). [pixels] are 0xRRGGBB, row by row; 0 = off.
     */
    fun picture(pixels: IntArray, w: Int, h: Int, perPacket: Int = 128): List<ByteArray> {
        val byColor = LinkedHashMap<Int, MutableList<Pair<Int, Int>>>()
        for (y in 0 until h) for (x in 0 until w) {
            val v = pixels.getOrElse(y * w + x) { 0 }
            byColor.getOrPut(rgb((v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF)) { mutableListOf() } += x to y
        }
        return byColor.flatMap { (c, pts) -> pts.chunked(perPacket).map { drawPoints(c, it) } }
    }

    /** Playlist: model 0 plays the list, model 1 loops the single program at `index` of the list. */
    fun pgmPlay(model: Int, ids: List<Int>, index: Int = 255): ByteArray =
        byteArrayOf(0x36) + tlvLen(ids.size + 2) + build { b(model, index); ids.forEach { b(it - 1) } }

    private fun a(tag: Int, v: Int) = byteArrayOf(tag.toByte(), 1, v.toByte())

    /** A GIF program for slot `idPro` (verified sequence: docs/protocol.md). The device decodes the GIF itself. */
    fun gifProgram(gif: ByteArray, w: Int, h: Int, idPro: Int = 1, playLoop: Int = 1, timeSync: Int = 3,
                   speed: Int = 14, showNow: Boolean = true): List<ByteArray> {
        require(gif.size > 3 && gif[0] == 'G'.code.toByte() && gif[1] == 'I'.code.toByte() && gif[2] == 'F'.code.toByte()) { "not a GIF" }
        val pro = idPro - 1; val keep = 1
        val blocks = mutableListOf<ByteArray>()
        blocks += build {
            b(0x08, 0x02, 0x00, pro); write(a(0x09, keep)); write(a(0x0C, pro))
            b(0x1C, 6, 0, 0); le(playLoop, 2); le(timeSync, 2)
            b(0x0D, 0x01, 0, 0x1D, 9); le(0, 2); le(0, 2); le(w, 2); le(h, 2); b(0)
        }
        val ids = build { write(a(0x09, keep)); write(a(0x0C, pro)); write(a(0x0D, 0)); write(a(0x0E, 0)) }
        blocks += build { write(ids); b(0x14, 3, 1, speed - 1, 3); b(0x11, 4, 0, 1, 0, 10) }
        val count = (gif.size + CHUNK - 1) / CHUNK
        for (i in 0 until count) {
            val part = gif.copyOfRange(i * CHUNK, minOf(gif.size, (i + 1) * CHUNK))
            blocks += build {
                write(ids); b(0x12, 7); le(count, 2); le(i, 2); le(CHUNK, 2); b(0)
                b(0x13); write(tlvLen(part.size)); write(part)
            }
        }
        if (showNow) blocks += build { b(0x18, 4, 2, pro, 0, 0xFF) }
        return blocks
    }

    /** One frame if everything fits, otherwise one frame per block with consecutive SNOs. */
    fun programFrames(blocks: List<ByteArray>, sno: Int): List<ByteArray> =
        if (blocks.sumOf { it.size } <= SINGLE_FRAME_MAX) listOf(frame(blocks.reduce { x, y -> x + y }, sno))
        else blocks.mapIndexed { i, b -> frame(b, sno + i) }

    /** GIF logical screen size and duration in seconds (sum of the Graphic Control Extension delays). */
    fun gifInfo(gif: ByteArray): Triple<Int, Int, Int> {
        val w = (gif[6].toInt() and 0xFF) or ((gif[7].toInt() and 0xFF) shl 8)
        val h = (gif[8].toInt() and 0xFF) or ((gif[9].toInt() and 0xFF) shl 8)
        var cs = 0
        var i = 0
        while (i + 5 < gif.size) {
            if (gif[i] == 0x21.toByte() && gif[i + 1] == 0xF9.toByte() && gif[i + 2] == 4.toByte()) {
                cs += (gif[i + 4].toInt() and 0xFF) or ((gif[i + 5].toInt() and 0xFF) shl 8); i += 6
            } else i++
        }
        return Triple(w, h, maxOf(1, (cs + 50) / 100))
    }

    // ---- responses ----

    class Frame(val sno: Int, val flags: Int, val type: Int, val payload: ByteArray) {
        /** A response to our request (TYPE | 0x80); TYPE 6 frames are unsolicited device messages. */
        val isAck get() = type and 0x80 != 0
        val ok get() = payload.size == 1 && payload[0].toInt() == 0
    }

    fun tlvs(b: ByteArray): List<Pair<Int, ByteArray>> {
        val out = mutableListOf<Pair<Int, ByteArray>>()
        var i = 0
        while (i + 2 <= b.size) {
            val t = b[i].toInt() and 0xFF
            var n = b[i + 1].toInt() and 0xFF; var hl = 1
            if (n == 0x81 && i + 2 < b.size) { n = b[i + 2].toInt() and 0xFF; hl = 2 }
            else if (n == 0x82 && i + 3 < b.size) { n = (b[i + 2].toInt() and 0xFF) or ((b[i + 3].toInt() and 0xFF) shl 8); hl = 3 }
            val s = i + 1 + hl
            if (s + n > b.size) break
            out += t to b.copyOfRange(s, s + n)
            i = s + n
        }
        return out
    }

    /** Reassembles frames from notifications (a frame may span several, or several may share one). */
    class Assembler {
        private var buf = ByteArray(0)
        fun feed(data: ByteArray): List<Frame> {
            buf += data
            val out = mutableListOf<Frame>()
            while (true) {
                var i = -1
                for (k in 0 until buf.size - 1) if (buf[k] == 0xAA.toByte() && buf[k + 1] == 0x55.toByte()) { i = k; break }
                if (i < 0) { buf = if (buf.isNotEmpty() && buf.last() == 0xAA.toByte()) byteArrayOf(0xAA.toByte()) else ByteArray(0); return out }
                if (i > 0) buf = buf.copyOfRange(i, buf.size)
                if (buf.size < 6) return out
                val total = 6 + ((buf[4].toInt() and 0xFF) or ((buf[5].toInt() and 0xFF) shl 8))
                if (buf.size < total) return out
                val f = buf.copyOfRange(0, total)
                buf = buf.copyOfRange(total, buf.size)
                if (total < 12) continue
                val sum = f.copyOfRange(0, total - 2).sumOf { it.toInt() and 0xFF } and 0xFFFF
                val got = (f[total - 2].toInt() and 0xFF) or ((f[total - 1].toInt() and 0xFF) shl 8)
                if (sum != got) continue
                out += Frame((f[6].toInt() and 0xFF) or ((f[7].toInt() and 0xFF) shl 8), f[8].toInt() and 0xFF,
                    f[9].toInt() and 0xFF, f.copyOfRange(10, total - 2))
            }
        }
    }

    data class DevInfo(val text: String = "", val width: Int = 96, val height: Int = 20,
                       val power: Int = -1, val light: Int = -1)

    fun parseDevInfo(payload: ByteArray, prev: DevInfo = DevInfo()): DevInfo {
        var d = prev
        for ((t, v) in tlvs(payload)) when (t) {
            0x0A -> d = d.copy(text = String(v, Charsets.US_ASCII))
            0x1B -> if (v.size >= 5) d = d.copy(width = (v[1].toInt() and 0xFF) or ((v[2].toInt() and 0xFF) shl 8),
                height = (v[3].toInt() and 0xFF) or ((v[4].toInt() and 0xFF) shl 8))
            0x04 -> if (v.size >= 2) d = d.copy(power = v[1].toInt() and 0xFF)
            0x06 -> if (v.size >= 2) d = d.copy(light = v[1].toInt() and 0xFF)
        }
        return d
    }

    /** pgm_play response: model, index, program ids (1-based). */
    fun parsePgmPlay(payload: ByteArray): Triple<Int, Int, List<Int>>? =
        tlvs(payload).firstOrNull { it.first == 0x36 }?.second?.takeIf { it.size >= 2 }?.let { v ->
            Triple(v[0].toInt() and 0xFF, v[1].toInt() and 0xFF, v.drop(2).map { (it.toInt() and 0xFF) + 1 })
        }
}
