package io.github.edname.ledmatrix.anim

import java.io.ByteArrayOutputStream

/**
 * A minimal animated GIF writer: one global palette, no transparency. After the first
 * frame only the rectangle that changed is stored; the strip's own GIF decoder is known to handle that.
 */
object Gif {
    /**
     * @param palette 0xRRGGBB colours, at most 256
     * @param frames palette indexes, row by row, w*h per frame
     * @param delayCs frame duration in 1/100 s
     */
    fun encode(frames: List<ByteArray>, palette: IntArray, w: Int, h: Int, delayCs: Int): ByteArray =
        encode(frames, palette, w, h) { delayCs }

    /** The same with an own duration for each frame. */
    fun encode(frames: List<ByteArray>, palette: IntArray, w: Int, h: Int, delayCs: (Int) -> Int): ByteArray {
        require(frames.isNotEmpty() && palette.size <= 256) { "1+ frames and at most 256 colours" }
        var bits = MIN_BITS
        while (1 shl bits < palette.size) bits++
        val o = ByteArrayOutputStream()
        fun b(vararg v: Int) = v.forEach { o.write(it) }
        fun le(v: Int) = b(v and 0xFF, v shr 8 and 0xFF)
        o.write("GIF89a".toByteArray(Charsets.US_ASCII))
        le(w); le(h); b(0x80 or (bits - 1 shl 4) or (bits - 1), 0, 0)   // global table, 2^bits colours
        for (i in 0 until (1 shl bits)) palette.getOrElse(i) { 0 }.let { b(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) }
        b(0x21, 0xFF, 11); o.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII)); b(3, 1, 0, 0, 0)  // loop forever
        var prev: ByteArray? = null
        for ((n, f) in frames.withIndex()) {
            require(f.size == w * h) { "frame size" }
            b(0x21, 0xF9, 4, 0x04); le(delayCs(n)); b(0, 0)     // keep the frame, no transparency
            val r = changed(prev, f, w, h)
            prev = f
            b(0x2C); le(r.x); le(r.y); le(r.w); le(r.h); b(0)
            b(bits)
            val data = lzw(ByteArray(r.w * r.h) { f[(r.y + it / r.w) * w + r.x + it % r.w] }, bits)
            for (i in data.indices step 255) {
                val n = minOf(255, data.size - i)
                b(n); o.write(data, i, n)
            }
            b(0)
        }
        b(0x3B)
        return o.toByteArray()
    }

    private class Area(val x: Int, val y: Int, val w: Int, val h: Int)

    /** The smallest rectangle with every changed cell (one cell if nothing changed). */
    private fun changed(a: ByteArray?, b: ByteArray, w: Int, h: Int): Area {
        if (a == null) return Area(0, 0, w, h)
        val diff = b.indices.filter { a[it] != b[it] }
        if (diff.isEmpty()) return Area(0, 0, 1, 1)
        val x = diff.minOf { it % w }; val y = diff.first() / w
        return Area(x, y, diff.maxOf { it % w } - x + 1, diff.last() / w - y + 1)
    }

    private const val MIN_BITS = 4

    private fun lzw(px: ByteArray, min: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var acc = 0; var bits = 0
        val clear = 1 shl min; val end = clear + 1
        var size = min + 1
        fun put(code: Int) {
            acc = acc or (code shl bits); bits += size
            while (bits >= 8) { out.write(acc and 0xFF); acc = acc ushr 8; bits -= 8 }
        }
        val dict = HashMap<Int, Int>()
        var next = end + 1
        put(clear)
        var cur = px[0].toInt() and 0xFF
        for (i in 1 until px.size) {
            val c = px[i].toInt() and 0xFF
            val key = cur shl 8 or c
            val known = dict[key]
            if (known != null) { cur = known; continue }
            put(cur)
            if (next < 4096) {
                dict[key] = next
                if (next == 1 shl size) size++
                next++
            } else {
                put(clear); dict.clear(); next = end + 1; size = min + 1
            }
            cur = c
        }
        put(cur)
        if (next == 1 shl size && size < 12) size++          // the decoder widens its codes here too
        put(end)
        if (bits > 0) out.write(acc and 0xFF)
        return out.toByteArray()
    }
}
