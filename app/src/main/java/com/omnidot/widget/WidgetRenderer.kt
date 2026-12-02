package com.omnidot.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.omnidot.vessel.VesselFrame
import com.omnidot.vessel.VesselPainter
import com.omnidot.vessel.VesselStyle
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.min

/** Draws the widgets' still pictures. Each calendar is one bitmap so the widget stays light. */
object WidgetRenderer {
    private const val FUTURE_DOT = 0x4DF1ECE6
    private const val LETTER = 0xB3F1ECE6.toInt()
    private const val TODAY_RING = 0xCCF1ECE6.toInt()

    private val small = VesselStyle(detailed = false)

    /**
     * Days as a 7-column grid (Monday first): each day's vessel, a faint dot for the future, nothing for a day
     * with no goal or a padding cell. Today is ringed. Weekday letters sit above the grid when [lettersOnTop],
     * below it otherwise. [scale] is pixels per dp.
     */
    fun calendar(
        painter: VesselPainter,
        cells: List<PeriodDay?>,
        today: LocalDate,
        widthPx: Int,
        heightPx: Int,
        scale: Float,
        lettersOnTop: Boolean,
        locale: Locale = Locale.getDefault(),
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rows = ceil(cells.size / 7f).toInt().coerceAtLeast(1)
        val letterH = 16f * scale
        val colW = widthPx / 7f
        val gridTop = if (lettersOnTop) letterH else 0f
        val rowH = (heightPx - letterH) / rows
        val side = min(colW, rowH) - 2f * scale
        if (side <= 0f) return bmp

        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = LETTER
            textSize = 11f * scale
            textAlign = Paint.Align.CENTER
        }
        val letterY = (if (lettersOnTop) 0f else heightPx - letterH) + letterH / 2f - (text.descent() + text.ascent()) / 2f
        DayOfWeek.values().forEachIndexed { i, day ->
            canvas.drawText(day.getDisplayName(TextStyle.NARROW, locale), colW * (i + 0.5f), letterY, text)
        }

        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FUTURE_DOT }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * scale
            color = TODAY_RING
        }
        val cell = RectF()
        val vessel = RectF()
        cells.forEachIndexed { i, day ->
            if (day == null) return@forEachIndexed
            val cx = colW * (i % 7 + 0.5f)
            val cy = gridTop + rowH * (i / 7 + 0.5f)
            cell.set(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
            if (day.date == today) canvas.drawRoundRect(cell, side / 3f, side / 3f, ring)
            val fill = day.fill
            when {
                day.date.isAfter(today) -> canvas.drawCircle(cx, cy, 2.5f * scale, dot)
                fill != null -> {
                    val inset = side * 0.14f
                    vessel.set(cell.left + inset, cell.top + inset, cell.right - inset, cell.bottom - inset)
                    val frame = VesselFrame(level = fill.fraction, glow = if (fill.isFull) 1f else 0f)
                    painter.draw(canvas, vessel, fill.colors, fill.active, frame, small)
                }
            }
        }
        return bmp
    }
}
