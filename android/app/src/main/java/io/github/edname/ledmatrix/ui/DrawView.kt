package io.github.edname.ledmatrix.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/** The strip as a canvas of W×H cells, painted with a finger; every newly set cell is reported through [onPixel]. */
class DrawView(ctx: Context) : View(ctx) {
    var cols = 96; private set
    var rows = 20; private set
    private var px = IntArray(cols * rows)
    var color = Color.RED
    var brush = 2
    var onPixel: ((x: Int, y: Int, color: Int) -> Unit)? = null
    var onStrokeStart: (() -> Unit)? = null
    /** Fill all the space given (non-square cells) instead of keeping the strip's aspect ratio. */
    var stretch = false
        set(v) { field = v; requestLayout() }

    private val paint = Paint()
    private val emptyCell = 0xFF1A1D33.toInt()

    fun setSize(w: Int, h: Int) {
        if (w == cols && h == rows) return
        cols = w; rows = h; px = IntArray(w * h); requestLayout(); invalidate()
    }

    fun clear() { px.fill(0); invalidate() }

    /** The picture as 0xRRGGBB per cell, row by row (0 = off). */
    fun snapshot(): IntArray = px.copyOf()

    /** Full width, keeping the strip's aspect ratio; shrinks to fit when the height is limited (landscape). */
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        if (stretch) return setMeasuredDimension(w, MeasureSpec.getSize(hSpec))
        val h = w * rows / cols
        val hMax = MeasureSpec.getSize(hSpec)
        if (MeasureSpec.getMode(hSpec) != MeasureSpec.UNSPECIFIED && h > hMax) setMeasuredDimension(hMax * cols / rows, hMax)
        else setMeasuredDimension(w, h)
    }

    override fun onDraw(c: Canvas) {
        val cw = width.toFloat() / cols; val ch = height.toFloat() / rows
        c.drawColor(Color.BLACK)
        for (y in 0 until rows) for (x in 0 until cols) {
            val v = px[y * cols + x]
            paint.color = if (v == 0) emptyCell else (0xFF000000.toInt() or v)
            val r = if (v == 0) 0.35f else 0.08f
            c.drawRect(x * cw + cw * r, y * ch + ch * r, (x + 1) * cw - cw * r, (y + 1) * ch - ch * r, paint)
        }
    }

    private var lastX = -1
    private var lastY = -1

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { lastX = -1; onStrokeStart?.invoke() }
        for (h in 0 until e.historySize) strokeTo(e.getHistoricalX(h), e.getHistoricalY(h))
        strokeTo(e.x, e.y)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) lastX = -1
        return true
    }

    /** Fills every cell between the previous and the current touch point, so fast strokes stay unbroken. */
    private fun strokeTo(fx: Float, fy: Float) {
        val cx = (fx / width * cols).toInt().coerceIn(-1, cols); val cy = (fy / height * rows).toInt().coerceIn(-1, rows)
        if (lastX < 0) { paintAt(cx, cy); lastX = cx; lastY = cy; return }
        val steps = maxOf(kotlin.math.abs(cx - lastX), kotlin.math.abs(cy - lastY))
        for (i in 1..steps) paintAt(lastX + (cx - lastX) * i / steps, lastY + (cy - lastY) * i / steps)
        lastX = cx; lastY = cy
    }

    private fun paintAt(cx: Int, cy: Int) {
        val rgb = color and 0xFFFFFF
        var changed = false
        for (dy in 0 until brush) for (dx in 0 until brush) {
            val x = cx + dx - brush / 2; val y = cy + dy - brush / 2
            if (x !in 0 until cols || y !in 0 until rows) continue
            if (px[y * cols + x] == rgb) continue
            px[y * cols + x] = rgb
            changed = true
            // Strip colour order: r + g<<8 + b<<16
            onPixel?.invoke(x, y, Color.red(rgb) + (Color.green(rgb) shl 8) + (Color.blue(rgb) shl 16))
        }
        if (changed) invalidate()
    }
}
