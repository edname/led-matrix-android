package io.github.edname.ledmatrix.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View

/** Plays palette-index frames as LED-like cells: the preview of what the strip will show. */
class FramesView(context: Context) : View(context) {
    private var frames: List<ByteArray> = emptyList()
    private var palette = IntArray(0)
    private var cols = 96
    private var rows = 20
    private var delayMs = 80L
    private var start = 0L
    private val paint = Paint()

    fun play(frames: List<ByteArray>, palette: IntArray, cols: Int, rows: Int, delayMs: Long) {
        this.frames = frames; this.palette = palette; this.cols = cols; this.rows = rows; this.delayMs = delayMs
        start = SystemClock.uptimeMillis()
        requestLayout(); invalidate()
    }

    /** Shows one live frame. */
    fun show(frame: ByteArray, palette: IntArray, cols: Int, rows: Int) {
        val resized = cols != this.cols || rows != this.rows
        frames = listOf(frame); this.palette = palette; this.cols = cols; this.rows = rows
        if (resized) requestLayout()
        invalidate()
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        setMeasuredDimension(w, w * rows / cols)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        if (frames.isEmpty()) return
        val f = frames[((SystemClock.uptimeMillis() - start) / delayMs % frames.size).toInt()]
        val cw = width / cols.toFloat(); val ch = height / rows.toFloat()
        for (y in 0 until rows) for (x in 0 until cols) {
            val v = palette[f[y * cols + x].toInt() and 0xFF]
            if (v == 0) continue
            paint.color = 0xFF000000.toInt() or v
            c.drawRect(x * cw + 0.5f, y * ch + 0.5f, (x + 1) * cw - 0.5f, (y + 1) * ch - 0.5f, paint)
        }
        if (frames.size > 1) postInvalidateDelayed(delayMs)        // stops by itself while the tab is hidden
    }
}
