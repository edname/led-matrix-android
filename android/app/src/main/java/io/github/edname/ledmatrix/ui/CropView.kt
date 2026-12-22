package io.github.edname.ledmatrix.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import io.github.edname.ledmatrix.anim.Picture
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Shows the picked picture with a strip-shaped frame: drag to move it, pinch (or [zoom]) to resize it. */
class CropView(context: Context) : View(context) {
    private var bitmap: Bitmap? = null
    private var imgW = 1
    private var imgH = 1
    private var cols = 96
    private var rows = 20
    private var cx = 0.5f
    private var cy = 0.5f
    /** 0 = the whole picture fits into the frame, 1 = a small detail. */
    var zoom = 0f
        set(v) { field = v.coerceIn(0f, 1f); moved() }
    /** Called after every change of the frame; [CropView.onZoom] only when pinching changed [zoom]. */
    var onChange: () -> Unit = {}
    var onZoom: (Float) -> Unit = {}

    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint().apply { color = 0xA0000000.toInt() }
    private val edge = Paint().apply { color = 0xFFFFD800.toInt(); style = Paint.Style.STROKE; strokeWidth = 3 * resources.displayMetrics.density }
    private var lastX = 0f
    private var lastY = 0f
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoom += kotlin.math.ln(d.scaleFactor) / kotlin.math.ln(widest() / narrowest())
            onZoom(zoom)
            return true
        }
    })

    fun setPicture(p: Picture, cols: Int, rows: Int) {
        bitmap = Bitmap.createBitmap(IntArray(p.px.size) { p.px[it] or 0xFF000000.toInt() }, p.w, p.h, Bitmap.Config.ARGB_8888)
        imgW = p.w; imgH = p.h; this.cols = cols; this.rows = rows
        cx = 0.5f; cy = 0.5f
        // Start with the widest frame that has no black bars.
        zoom = zoomFor(min(imgW.toFloat(), imgH * cols / rows.toFloat()))
    }

    fun setStrip(cols: Int, rows: Int) { this.cols = cols; this.rows = rows; moved() }

    private fun widest() = max(imgW.toFloat(), imgH * cols / rows.toFloat())
    private fun narrowest() = min(imgW.toFloat(), imgH * cols / rows.toFloat()) / 6
    private fun zoomFor(width: Float) = kotlin.math.ln(widest() / width) / kotlin.math.ln(widest() / narrowest())

    /** The frame in picture pixels. */
    fun frame(): RectF {
        val w = widest() * (narrowest() / widest()).pow(zoom); val h = w * rows / cols
        val x = cx * imgW; val y = cy * imgH
        return RectF(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
    }

    /** Keeps the frame inside the picture, or centred where it is bigger than the picture. */
    private fun moved() {
        val f = frame()
        cx = if (f.width() >= imgW) 0.5f else cx.coerceIn(f.width() / 2 / imgW, 1 - f.width() / 2 / imgW)
        cy = if (f.height() >= imgH) 0.5f else cy.coerceIn(f.height() / 2 / imgH, 1 - f.height() / 2 / imgH)
        invalidate(); onChange()
    }

    /** Screen pixels per picture pixel: the picture and the frame both have to fit. */
    private fun scale(): Float {
        val f = frame()
        return min((width - 2 * edge.strokeWidth) / max(imgW.toFloat(), f.width()), (height - 2 * edge.strokeWidth) / max(imgH.toFloat(), f.height()))
    }

    override fun onDraw(c: Canvas) {
        val b = bitmap ?: return
        c.drawColor(Color.BLACK)
        val s = scale()
        val left = width / 2f - imgW * s / 2; val top = height / 2f - imgH * s / 2
        c.drawBitmap(b, null, RectF(left, top, left + imgW * s, top + imgH * s), picture)
        val f = frame().let { RectF(left + it.left * s, top + it.top * s, left + it.right * s, top + it.bottom * s) }
        val w = width.toFloat(); val h = height.toFloat()
        c.drawRect(0f, 0f, w, f.top, shade); c.drawRect(0f, f.bottom, w, h, shade)
        c.drawRect(0f, f.top, f.left, f.bottom, shade); c.drawRect(f.right, f.top, w, f.bottom, shade)
        c.drawRect(f, edge)
    }

    @SuppressLint("ClickableViewAccessibility") // dragging has no click equivalent; the zoom bar works with accessibility tools
    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true)
        pinch.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_MOVE && e.pointerCount == 1 && !pinch.isInProgress) {
            val s = scale()
            cx += (e.x - lastX) / s / imgW; cy += (e.y - lastY) / s / imgH
            moved()
        }
        // After one of two fingers is lifted the drag continues from the finger that stays.
        val i = if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && e.actionIndex == 0) 1 else 0
        lastX = e.getX(i); lastY = e.getY(i)
        return true
    }
}
