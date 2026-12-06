package com.hub.display

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import java.util.Calendar

/**
 * Edge-to-Edge Calendar Divider:
 * - Extends continuously from top to bottom
 * - Box 0 (Top): Double-height date card with stacked Day / Month in large bold text
 * - Boxes 1..7: Days of week (MO..SU), highlighting today
 */
class CalendarBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val days = arrayOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
    private var currentDayIndex = 0
    private var monthStr = "11"
    private var dayStr = "21"
    private var isNightMode = false

    private val boxBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
    }

    private val dateBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val sepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    fun updateDate(cal: Calendar, night: Boolean) {
        isNightMode = night

        val month = cal.get(Calendar.MONTH) + 1
        monthStr = String.format("%02d", month)
        dayStr = String.format("%02d", cal.get(Calendar.DAY_OF_MONTH))

        val dow = cal.get(Calendar.DAY_OF_WEEK)
        currentDayIndex = when (dow) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        val sidePadding = 4f
        val boxW = w - (sidePadding * 2)
        val gap = 3f
        val totalGaps = 7 * gap
        val unitH = (h - totalGaps) / 9f
        val dateBoxH = unitH * 2f
        val dayBoxH = unitH
        val corner = 5f

        val activeColor = if (isNightMode) Color.parseColor("#E53935") else Color.WHITE
        val inactiveBorder = if (isNightMode) Color.parseColor("#2A0808") else Color.parseColor("#1C1C1C")
        val inactiveText = if (isNightMode) Color.parseColor("#661515") else Color.parseColor("#555555")

        val left = sidePadding
        val right = left + boxW

        // Box 0: Double-height Top Date Card (stacked Day / Month)
        val dateRect = RectF(left, 0f, right, dateBoxH)
        fillPaint.color = if (isNightMode) Color.parseColor("#380C0C") else Color.parseColor("#181818")
        canvas.drawRoundRect(dateRect, corner, corner, fillPaint)

        dateBorderPaint.color = activeColor
        canvas.drawRoundRect(dateRect, corner, corner, dateBorderPaint)

        val midY = dateBoxH / 2f
        sepPaint.color = activeColor
        sepPaint.alpha = 90
        canvas.drawLine(left + 6f, midY, right - 6f, midY, sepPaint)

        textPaint.color = activeColor
        textPaint.textSize = minOf(boxW * 0.62f, dateBoxH * 0.42f)
        val dateVOffset = -(textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(dayStr, dateRect.centerX(), (midY / 2f) + dateVOffset, textPaint)
        canvas.drawText(monthStr, dateRect.centerX(), ((midY + dateBoxH) / 2f) + dateVOffset, textPaint)

        // Boxes 1..7: Days of week
        for (dayIdx in 0 until 7) {
            val top = dateBoxH + gap + (dayIdx * (dayBoxH + gap))
            val bottom = top + dayBoxH
            val rect = RectF(left, top, right, bottom)
            val isToday = (dayIdx == currentDayIndex)

            if (isToday) {
                fillPaint.color = activeColor
                canvas.drawRoundRect(rect, corner, corner, fillPaint)

                textPaint.color = Color.BLACK
                textPaint.textSize = minOf(boxW * 0.42f, dayBoxH * 0.55f)
            } else {
                boxBorderPaint.color = inactiveBorder
                canvas.drawRoundRect(rect, corner, corner, boxBorderPaint)

                textPaint.color = inactiveText
                textPaint.textSize = minOf(boxW * 0.36f, dayBoxH * 0.48f)
            }

            val cy = (top + bottom) / 2f
            val vOffset = -(textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(days[dayIdx], rect.centerX(), cy + vOffset, textPaint)
        }
    }
}
