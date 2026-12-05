package com.truckcontroller.pro.hider

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/** 3x3 pattern pad. Dots are numbered 0..8 row by row; [onPattern] gets the dots in the order they were drawn. */
class PatternView(context: Context) : View(context) {

    var accent = Color.parseColor("#A78BFA")
    var onPattern: (List<Int>) -> Unit = {}

    private val path = ArrayList<Int>()
    private var fingerX = 0f
    private var fingerY = 0f
    private var drawing = false
    private var error = false

    private val density = resources.displayMetrics.density
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 5 * density
        strokeCap = Paint.Cap.ROUND
    }

    private fun cellSize() = min(width, height) / 3f
    private fun dotX(i: Int) = (width - cellSize() * 3) / 2 + cellSize() * (i % 3 + 0.5f)
    private fun dotY(i: Int) = (height - cellSize() * 3) / 2 + cellSize() * (i / 3 + 0.5f)

    /** Flashes the drawn pattern red for a moment, then clears it. */
    fun showError() {
        error = true
        invalidate()
        postDelayed({ reset() }, 700)
    }

    fun reset() {
        path.clear()
        drawing = false
        error = false
        invalidate()
    }

    private fun dotAt(x: Float, y: Float): Int? {
        for (i in 0..8) if (hypot(x - dotX(i), y - dotY(i)) < cellSize() * 0.34f) return i
        return null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (error) return false
                path.clear()
                drawing = true
                parent?.requestDisallowInterceptTouchEvent(true)
                touch(event)
            }
            MotionEvent.ACTION_MOVE -> if (drawing) touch(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drawing) {
                drawing = false
                invalidate()
                if (path.isNotEmpty()) {
                    performClick()
                    onPattern(path.toList())
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun touch(event: MotionEvent) {
        fingerX = event.x
        fingerY = event.y
        dotAt(fingerX, fingerY)?.let { if (it !in path) { path += it; performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) } }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val color = if (error) Color.parseColor("#F87171") else accent
        linePaint.color = color
        for (i in 1 until path.size) canvas.drawLine(dotX(path[i - 1]), dotY(path[i - 1]), dotX(path[i]), dotY(path[i]), linePaint)
        if (drawing && path.isNotEmpty()) canvas.drawLine(dotX(path.last()), dotY(path.last()), fingerX, fingerY, linePaint)
        for (i in 0..8) {
            val on = i in path
            dotPaint.color = if (on) color else Color.parseColor("#475569")
            canvas.drawCircle(dotX(i), dotY(i), (if (on) 11 else 7) * density, dotPaint)
            if (on) {
                dotPaint.color = (color and 0x00FFFFFF) or 0x33000000
                canvas.drawCircle(dotX(i), dotY(i), 22 * density, dotPaint)
            }
        }
    }
}
