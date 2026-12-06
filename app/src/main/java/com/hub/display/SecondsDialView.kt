package com.hub.display

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 60 Bold Precision Segment Blocks encircling the ENTIRE landscape screen:
 * - Top: 20 blocks (starting at exact top-center, clockwise)
 * - Right: 10 blocks
 * - Bottom: 20 blocks
 * - Left: 10 blocks
 * Active: Solid filled. Inactive: Hollow outline.
 */
class SecondsDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var currentSecond: Int = 0
    private var activeColor: Int = Color.WHITE
    private var inactiveOutlineColor: Int = Color.parseColor("#444444")

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    init {
        isClickable = false
        isFocusable = false
    }

    fun setSecond(second: Int) {
        if (currentSecond != second) {
            currentSecond = second
            invalidate()
        }
    }

    fun setDialColors(active: Int, inactive: Int) {
        activeColor = active
        inactiveOutlineColor = inactive
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        val margin = 4f
        val left = margin
        val top = margin
        val right = w - margin
        val bottom = h - margin

        val usableW = right - left
        val usableH = bottom - top

        val numTop = 20
        val numRight = 10
        val numBottom = 20
        val numLeft = 10
        val halfTop = numTop / 2 // 10

        val segThick = (minOf(w, h) * 0.032f).coerceIn(14f, 28f)
        val segLengthH = (usableW / numTop) * 0.80f
        val segLengthV = (usableH / numRight) * 0.80f
        val corner = segThick * 0.22f

        fillPaint.color = activeColor
        strokePaint.color = inactiveOutlineColor
        strokePaint.strokeWidth = (segThick * 0.16f).coerceIn(2.8f, 4.5f)

        val centerX = (left + right) / 2f

        for (i in 0 until 60) {
            val rect: RectF

            when {
                // Top Right: indices 0..9 (from top-center to top-right)
                i < halfTop -> {
                    val step = (right - centerX) / halfTop
                    val cx = centerX + (i * step) + (step / 2f)
                    rect = RectF(cx - (segLengthH / 2f), top, cx + (segLengthH / 2f), top + segThick)
                }
                // Right Edge: indices 10..19 (top to bottom)
                i < halfTop + numRight -> {
                    val rIdx = i - halfTop
                    val step = usableH / numRight
                    val cy = top + (rIdx * step) + (step / 2f)
                    rect = RectF(right - segThick, cy - (segLengthV / 2f), right, cy + (segLengthV / 2f))
                }
                // Bottom Edge: indices 20..39 (right to left)
                i < halfTop + numRight + numBottom -> {
                    val bIdx = i - (halfTop + numRight)
                    val step = usableW / numBottom
                    val cx = right - (bIdx * step) - (step / 2f)
                    rect = RectF(cx - (segLengthH / 2f), bottom - segThick, cx + (segLengthH / 2f), bottom)
                }
                // Left Edge: indices 40..49 (bottom to top)
                i < halfTop + numRight + numBottom + numLeft -> {
                    val lIdx = i - (halfTop + numRight + numBottom)
                    val step = usableH / numLeft
                    val cy = bottom - (lIdx * step) - (step / 2f)
                    rect = RectF(left, cy - (segLengthV / 2f), left + segThick, cy + (segLengthV / 2f))
                }
                // Top Left: indices 50..59 (top-left to top-center)
                else -> {
                    val tlIdx = i - (halfTop + numRight + numBottom + numLeft)
                    val step = (centerX - left) / halfTop
                    val cx = left + (tlIdx * step) + (step / 2f)
                    rect = RectF(cx - (segLengthH / 2f), top, cx + (segLengthH / 2f), top + segThick)
                }
            }

            if (i <= currentSecond) {
                canvas.drawRoundRect(rect, corner, corner, fillPaint)
            } else {
                canvas.drawRoundRect(rect, corner, corner, strokePaint)
            }
        }
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean = false
}
