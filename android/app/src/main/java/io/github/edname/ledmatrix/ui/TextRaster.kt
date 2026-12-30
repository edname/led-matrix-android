package io.github.edname.ledmatrix.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import io.github.edname.ledmatrix.anim.Glyph
import java.text.BreakIterator

/** Renders text with the phone's bold font into letters for the strip, as large as fits. */
object TextRaster {
    private const val MAX_SIZE = 40
    /** Below this size letters are hard to read: the text is split into several pages instead. */
    private const val MIN_SIZE = 14

    /** A word that is too wide is made this much narrower at most, so that it can still use the whole height. */
    private val WIDTHS = listOf(1f, 0.95f, 0.9f, 0.85f, 0.8f, 0.75f)

    private fun paint(size: Int, width: Float = 1f) = Paint().apply {
        textScaleX = width
        typeface = Typeface.DEFAULT_BOLD; textSize = size.toFloat(); isAntiAlias = false; color = Color.WHITE
    }

    private fun letters(s: String): List<String> {
        val it = BreakIterator.getCharacterInstance().apply { setText(s) }
        val out = mutableListOf<String>()
        var a = it.first(); var b = it.next()
        while (b != BreakIterator.DONE) { out += s.substring(a, b); a = b; b = it.next() }
        return out
    }

    private fun fits(s: String, size: Int, w: Int, h: Int, width: Float = 1f): Boolean {
        val r = Rect(); paint(size, width).getTextBounds(s, 0, s.length, r)
        return r.height() <= h && lineWidth(s, size, width) <= w
    }

    private fun lineWidth(s: String, size: Int, width: Float): Int {
        val g = line(s, size, null, width)
        return if (g.isEmpty()) 0 else g.maxOf { it.x + it.w } - g.minOf { it.x }
    }

    /** One line, any width, as high as the strip allows. */
    fun line(s: String, h: Int): List<Glyph> {
        val size = (MAX_SIZE downTo 6).first { it == 6 || fits(s, it, Int.MAX_VALUE, h) }
        return line(s, size, h)
    }

    /** Pages that fit [w]×[h], split between words (or inside a word that is too long), all in the same size. */
    fun pages(s: String, w: Int, h: Int): List<List<Glyph>> {
        val texts = mutableListOf<String>()
        var cur = ""
        for (word in s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            val joined = if (cur.isEmpty()) word else "$cur $word"
            if (fits(joined, MIN_SIZE, w, h)) { cur = joined; continue }
            if (cur.isNotEmpty()) texts += cur
            cur = ""
            for (l in letters(word)) {
                if (cur.isNotEmpty() && !fits(cur + l, MIN_SIZE, w, h)) { texts += cur; cur = "" }
                cur += l
            }
        }
        if (cur.isNotEmpty()) texts += cur
        if (texts.isEmpty()) return emptyList()
        val (size, width) = (MAX_SIZE downTo 6).firstNotNullOfOrNull { sz ->
            WIDTHS.firstOrNull { k -> texts.all { fits(it, sz, w, h, k) } }?.let { sz to it }
        } ?: (6 to 1f)
        return texts.map { t ->
            val g = line(t, size, h, width)
            val left = g.minOfOrNull { it.x } ?: 0
            val shift = (w - ((g.maxOfOrNull { it.x + it.w } ?: 0) - left)) / 2 - left
            g.map { Glyph(it.x + shift, it.y, it.w, it.h, it.bits) }
        }
    }

    /** Letters of one line starting at x = 0; with [h] the line is centred vertically and the bitmaps are drawn. */
    private fun line(s: String, size: Int, h: Int?, width: Float = 1f): List<Glyph> {
        val p = paint(size, width)
        val all = Rect(); p.getTextBounds(s, 0, s.length, all)
        val baseline = if (h == null) 0 else (h - all.height()) / 2 - all.top
        val out = mutableListOf<Glyph>()
        var x = 0
        for (l in letters(s)) {
            val r = Rect(); p.getTextBounds(l, 0, l.length, r)
            if (r.isEmpty) { x += Math.round(p.measureText(l)); continue }
            val bits = if (h == null) BooleanArray(0) else {
                val bmp = Bitmap.createBitmap(r.width(), r.height(), Bitmap.Config.ARGB_8888)
                Canvas(bmp).drawText(l, -r.left.toFloat(), -r.top.toFloat(), p)
                val px = IntArray(r.width() * r.height())
                bmp.getPixels(px, 0, r.width(), 0, 0, r.width(), r.height()); bmp.recycle()
                BooleanArray(px.size) { Color.alpha(px[it]) > 127 }
            }
            out += Glyph(x, baseline + r.top, r.width(), r.height(), bits)
            x += r.width() + if (size >= 20) 2 else 1      // even gaps read better than font metrics on big pixels
        }
        return out
    }
}
