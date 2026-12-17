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
    /** Colouring-book outline cells: painting, erasing and filling never change them (only Clear does). */
    private var locked = BooleanArray(cols * rows)
    /** Fill mode: a tap colours the whole connected area of the same colour (bucket tool). */
    var fillMode = false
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
        cols = w; rows = h; px = IntArray(w * h); locked = BooleanArray(w * h); requestLayout(); invalidate()
    }

    fun clear() { px.fill(0); locked.fill(false); invalidate() }

    /** Replaces the picture with an outline (0xRRGGBB [color]) whose cells are locked. */
    fun loadOutline(cells: Collection<Pair<Int, Int>>, color: Int = 0xFFFFFF) {
        clear()
        for ((x, y) in cells) if (x in 0 until cols && y in 0 until rows) { px[y * cols + x] = color; locked[y * cols + x] = true }
        invalidate()
    }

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
        if (fillMode) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) fillAt((e.x / width * cols).toInt(), (e.y / height * rows).toInt())
            return true
        }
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

    /** Bucket fill: the 4-connected area of the tapped cell's colour (outline cells are walls). */
    private fun fillAt(x: Int, y: Int) {
        if (x !in 0 until cols || y !in 0 until rows) return
        val start = y * cols + x
        val target = px[start]; val rgb = color and 0xFFFFFF
        if (locked[start] || target == rgb) return
        val queue = ArrayDeque<Int>().apply { add(start) }
        px[start] = rgb
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val cx = i % cols; val cy = i / cols
            onPixel?.invoke(cx, cy, stripColor(rgb))
            for ((nx, ny) in arrayOf(cx + 1 to cy, cx - 1 to cy, cx to cy + 1, cx to cy - 1)) {
                if (nx !in 0 until cols || ny !in 0 until rows) continue
                val n = ny * cols + nx
                if (locked[n] || px[n] != target) continue
                px[n] = rgb; queue.add(n)
            }
        }
        invalidate()
    }

    private fun stripColor(rgb: Int) = Color.red(rgb) + (Color.green(rgb) shl 8) + (Color.blue(rgb) shl 16)

    private fun paintAt(cx: Int, cy: Int) {
        val rgb = color and 0xFFFFFF
        var changed = false
        for (dy in 0 until brush) for (dx in 0 until brush) {
            val x = cx + dx - brush / 2; val y = cy + dy - brush / 2
            if (x !in 0 until cols || y !in 0 until rows) continue
            if (locked[y * cols + x] || px[y * cols + x] == rgb) continue
            px[y * cols + x] = rgb
            changed = true
            // Strip colour order: r + g<<8 + b<<16
            onPixel?.invoke(x, y, stripColor(rgb))
        }
        if (changed) invalidate()
    }
}
