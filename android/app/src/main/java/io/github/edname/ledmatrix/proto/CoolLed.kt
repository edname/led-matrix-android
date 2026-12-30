package io.github.edname.ledmatrix.proto

import java.io.ByteArrayOutputStream

/**
 * CoolLEDU BLE protocol (docs/protocol-coolled.md). A port of tools/cool_proto.py, which was checked against a real
 * 96×24 strip. The strip has no command for single pixels: every picture is uploaded as a program of 1–40 frames.
 * Pure functions, covered by JVM unit tests.
 */
object CoolLed {
    /** Used for both writing and notifications, in the same service FFF0 as LOY strips. */
    const val CHAR = "0000fff1-0000-1000-8000-00805f9b34fb"
    const val CHUNK = 1024
    /** The vendor app allows 40 frames per animation and nine programs at a time; we stay within that. */
    const val MAX_FRAMES = 40
    const val MAX_PROGRAMS = 9
    /** Of packed data in one upload: about half a minute. */
    const val MAX_BYTES = 150_000
    const val MIN_STEP_MS = 50
    const val STYLES = 5
    const val BANDS = 8

    private fun build(f: ByteArrayOutputStream.() -> Unit) = ByteArrayOutputStream().apply(f).toByteArray()
    private fun ByteArrayOutputStream.b(vararg v: Int) { for (x in v) write(x and 0xFF) }
    private fun ByteArrayOutputStream.be(v: Int, n: Int) { for (i in n - 1 downTo 0) write(v ushr (8 * i) and 0xFF) }

    /** `01`, length (2) and payload with bytes 1–3 written as `02, b xor 4`, `03`. */
    fun frame(payload: ByteArray): ByteArray = build {
        b(1)
        for (x in build { be(payload.size, 2); write(payload) }) if (x in 1..3) b(2, x.toInt() xor 4) else b(x.toInt())
        b(3)
    }

    /** Joins notifications into frames and returns their payloads; damaged frames are dropped. */
    class Assembler {
        private var body = ByteArrayOutputStream()
        private var inside = false
        private var escaped = false

        fun feed(data: ByteArray): List<ByteArray> {
            val out = mutableListOf<ByteArray>()
            for (x in data) when {
                x.toInt() == 1 -> { body = ByteArrayOutputStream(); inside = true; escaped = false }
                !inside -> {}
                x.toInt() == 3 -> {
                    inside = false
                    val f = body.toByteArray()
                    if (f.size > 2 && u16(f, 0) == f.size - 2) out += f.copyOfRange(2, f.size)
                }
                escaped -> { body.write(x.toInt() xor 4); escaped = false }
                x.toInt() == 2 -> escaped = true
                else -> body.write(x.toInt())
            }
            return out
        }
    }

    fun u16(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF shl 8) or (b[i + 1].toInt() and 0xFF)

    // ---- commands (payloads) ----

    fun getInfo() = byteArrayOf(0x1F)
    fun power(on: Boolean) = byteArrayOf(5, if (on) 1 else 0)

    /** @param v 1–15 like on LOY strips; the strip itself takes 5–255. */
    fun light(v: Int) = byteArrayOf(4, (5 + (v.coerceIn(1, 15) - 1) * 250 / 14).toByte())

    /** The strip draws the levels itself in one of its [STYLES]; it does not answer. @param levels [BANDS] values, 0..height */
    fun music(style: Int, levels: IntArray) = build { b(1, style.coerceIn(1, STYLES)); levels.forEach { b(it) } }

    class Info(val power: Int, val light: Int)

    fun parseInfo(p: ByteArray): Info? = if (p.size < 3 || p[0].toInt() != 0x1F) null
        else Info(p[1].toInt(), (((p[2].toInt() and 0xFF) - 5).coerceAtLeast(0) * 14 + 125) / 250 + 1)

    // ---- programs ----

    /** One program ready to send: [start], then, if the strip wants them, the [parts] one by one. */
    class Upload(val start: ByteArray, val parts: List<ByteArray>) { val bytes = parts.sumOf { it.size } }

    /**
     * A picture (one frame) or an animation, [stepMs] per frame, as one or more programs that play one after another.
     * Frames are left out evenly, keeping the length, if there are too many of them or too much data.
     * @param frames 0xRRGGBB, row by row
     */
    fun show(frames: List<IntArray>, w: Int, h: Int, stepMs: Int, maxBytes: Int = MAX_BYTES): List<Upload> {
        require(frames.isNotEmpty() && frames.all { it.size == w * h }) { "frame size" }
        if (frames.all { it.contentEquals(frames[0]) }) return listOf(upload(program(frames.take(1), w, h, 1000), 0, 1))
        val length = frames.size.toLong() * stepMs
        var count = minOf(frames.size.toLong(), (MAX_FRAMES * MAX_PROGRAMS).toLong(), maxOf(2L, length / MIN_STEP_MS)).toInt()
        while (true) {
            val some = List(count) { frames[(it.toLong() * frames.size / count).toInt()] }
            val ms = (length / count).toInt().coerceIn(MIN_STEP_MS, 0xFFFF)
            val groups = some.chunked(MAX_FRAMES)
            val out = mutableListOf<Upload>()
            var bytes = 0
            for ((i, g) in groups.withIndex()) {
                out += upload(program(g, w, h, ms), i, groups.size)
                bytes += out.last().bytes
                if (bytes > maxBytes && count > 2) break
            }
            if (bytes <= maxBytes || count <= 2) return out
            // Aim a little below the limit, judging by the part already packed.
            val perFrame = bytes.toFloat() / minOf(count, out.size * MAX_FRAMES)
            count = (maxBytes * 0.95f / perFrame).toInt().coerceIn(2, count - 1)
        }
    }

    /** A program with one animation that fills the screen. */
    fun program(frames: List<IntArray>, w: Int, h: Int, stepMs: Int): ByteArray = build {
        val data = w * h * 2 * frames.size
        write(ByteArray(8)); b(1, 1)                                         // one content, played once per round
        be(4 + 24 + data, 4); b(3); write(ByteArray(7)); b(1)
        be(0, 2); be(0, 2); be(w, 2); be(h, 2); b(0); be(stepMs, 2); be(data, 4)
        for (f in frames) for (x in 0 until w) for (y in 0 until h) {
            val c = f[y * w + x]
            b(level(c shr 16 and 0xFF), level(c shr 8 and 0xFF) shl 4 or level(c and 0xFF))
        }
    }

    /** 8-bit colour channel to the strip's 16 levels, the vendor app's curve. */
    fun level(v: Int) = if (v >= 238) 15 else if (v <= 30) 0 else (v - 30) / 15 + 1

    fun upload(program: ByteArray, index: Int, count: Int): Upload {
        val z = compress(program)
        val parts = List((z.size + CHUNK - 1) / CHUNK) { i ->
            val part = z.copyOfRange(i * CHUNK, minOf(z.size, (i + 1) * CHUNK))
            val body = build { b(0); be(z.size, 4); be(i, 2); be(part.size, 2); write(part) }
            build { b(3); write(body); b(body.fold(0) { a, x -> a xor x.toInt() }) }
        }
        return Upload(build { b(2); be(crc(program), 4); be(program.size, 4); b(index, count) }, parts)
    }

    /** CRC-32 (polynomial 04C11DB7, not reflected); like the vendor app, every byte goes in as a 32-bit word. */
    fun crc(data: ByteArray): Int {
        var c = -1
        for (x in data) for (k in 31 downTo 0) {
            val top = c < 0
            c = c shl 1
            if (top) c = c xor POLY
            if ((x.toInt() and 0xFF) ushr k and 1 != 0) c = c xor POLY
        }
        return c
    }

    /** LZSS with a 512-byte ring that starts at 494; a flag byte (LSB first, 1 = plain byte) before every 8 items. */
    fun compress(d: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(); val body = ByteArrayOutputStream()
        var flags = 0; var bit = 0
        val head = IntArray(1 shl 14) { -1 }; val prev = IntArray(d.size)
        fun hash(i: Int) = ((d[i].toInt() and 0xFF) * 7919 xor (d[i + 1].toInt() and 0xFF) * 131 xor (d[i + 2].toInt() and 0xFF)) and 0x3FFF
        var i = 0
        while (i < d.size) {
            var best = 0; var at = 0
            if (i + 2 < d.size) {
                var p = head[hash(i)]; var tries = 64
                while (p >= 0 && p > i - START && tries > 0) {
                    var n = 0
                    while (n < LONGEST && i + n < d.size && d[p + n] == d[i + n]) n++
                    if (n >= 3) { tries--; if (n > best) { best = n; at = p; if (n == LONGEST) break } }
                    p = prev[p]
                }
            }
            val n = maxOf(1, best)
            if (n == 1) { flags = flags or (1 shl bit); body.b(d[i].toInt()) }
            else { val pos = (at + START) and (RING - 1); body.b(pos, (pos shr 4 and 0xF0) or (n - 3)) }
            for (k in i until minOf(i + n, d.size - 2)) { val x = hash(k); prev[k] = head[x]; head[x] = k }
            i += n
            if (++bit == 8) { out.write(flags); out.write(body.toByteArray()); body.reset(); flags = 0; bit = 0 }
        }
        if (bit > 0) { out.write(flags); out.write(body.toByteArray()) }
        return out.toByteArray()
    }

    private const val POLY = 0x04C11DB7
    private const val RING = 512
    private const val LONGEST = 18
    private const val START = RING - LONGEST
}
