package io.github.edname.ledmatrix.anim

/** Turns a GIF into full frames, for strips that cannot decode GIFs themselves. Interlaced files are not supported. */
class GifReader(private val d: ByteArray) {
    var width = 0; private set
    var height = 0; private set
    /** 0xRRGGBB, row by row. */
    val frames = mutableListOf<IntArray>()
    /** Duration of each frame in ms. */
    val delays = mutableListOf<Int>()
    private var i = 0

    init { read() }

    private fun u8() = d[i++].toInt() and 0xFF
    private fun u16() = u8() or (u8() shl 8)
    private fun table(flags: Int) = IntArray(2 shl (flags and 7)) { (u8() shl 16) or (u8() shl 8) or u8() }
    private fun skipBlocks() { while (true) { val n = u8(); if (n == 0) return; i += n } }

    private fun read() {
        require(d.size > 13 && String(d, 0, 3, Charsets.US_ASCII) == "GIF") { "not a GIF" }
        i = 6; width = u16(); height = u16()
        val flags = u8(); i += 2
        val global = if (flags and 0x80 != 0) table(flags) else IntArray(0)
        var screen = IntArray(width * height)
        var delay = 100; var clear = -1; var dispose = 0
        while (i < d.size) when (u8()) {
            0x21 -> {
                if (u8() == 0xF9) {
                    i++
                    val f = u8()
                    delay = maxOf(1, u16()) * 10
                    clear = u8().let { if (f and 1 != 0) it else -1 }
                    dispose = f shr 2 and 7
                }
                skipBlocks()
            }
            0x2C -> {
                val x0 = u16(); val y0 = u16(); val w = u16(); val h = u16()
                val f = u8()
                require(f and 0x40 == 0) { "interlaced GIF" }
                val colors = if (f and 0x80 != 0) table(f) else global
                val before = screen
                screen = screen.copyOf()
                val px = unpack(w * h)
                for (k in px.indices) {
                    val c = px[k].toInt() and 0xFF
                    val x = x0 + k % w; val y = y0 + k / w
                    if (c != clear && x < width && y < height) screen[y * width + x] = colors.getOrElse(c) { 0 }
                }
                frames += screen; delays += delay
                if (dispose == 2) screen = screen.copyOf().also { s ->
                    for (y in y0 until minOf(y0 + h, height)) for (x in x0 until minOf(x0 + w, width)) s[y * width + x] = 0
                } else if (dispose == 3) screen = before
                delay = 100; clear = -1; dispose = 0
            }
            else -> break
        }
        require(frames.isNotEmpty()) { "no pictures in the GIF" }
    }

    /** The LZW data of one picture. */
    private fun unpack(size: Int): ByteArray {
        val min = u8()
        val clear = 1 shl min
        val out = ByteArray(size); var n = 0
        val before = IntArray(4096); val last = ByteArray(4096); val length = IntArray(4096)
        for (c in 0 until clear) { last[c] = c.toByte(); length[c] = 1 }
        var next = clear + 2; var bits = min + 1; var old = -1
        var acc = 0; var have = 0; var left = 0
        while (true) {
            while (have < bits) {
                if (left == 0) { left = u8(); if (left == 0) return out }
                acc = acc or (u8() shl have); have += 8; left--
            }
            val code = acc and (1 shl bits) - 1
            acc = acc ushr bits; have -= bits
            if (code == clear) { next = clear + 2; bits = min + 1; old = -1; continue }
            if (code == clear + 1) break
            require(code < next || code == next && old >= 0) { "damaged GIF" }
            if (old >= 0 && next < 4096) {
                before[next] = old; length[next] = length[old] + 1
                var c = if (code == next) old else code
                while (length[c] > 1) c = before[c]
                last[next] = last[c]
                next++
                if (next == 1 shl bits && bits < 12) bits++
            }
            var c = code; var k = n + length[code]; n = k
            while (true) { k--; if (k < size) out[k] = last[c]; if (length[c] == 1) break; c = before[c] }
            old = code
        }
        i += left
        skipBlocks()
        return out
    }

    companion object {
        /** Puts a picture in the middle of a [w]×[h] screen; what does not fit is cut off. */
        fun center(px: IntArray, pw: Int, ph: Int, w: Int, h: Int): IntArray {
            if (pw == w && ph == h) return px
            val dx = (w - pw) / 2; val dy = (h - ph) / 2
            return IntArray(w * h) { k ->
                val x = k % w - dx; val y = k / w - dy
                if (x in 0 until pw && y in 0 until ph) px[y * pw + x] else 0
            }
        }
    }
}
