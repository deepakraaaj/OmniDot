package com.omnidot.core

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.Size
import android.view.Display
import com.omnidot.data.OmniDotPreferences
import com.omnidot.goals.DayFill
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalDays
import com.omnidot.goals.GoalsMatrix
import com.omnidot.goals.VesselCopy
import com.omnidot.lockwords.DailyLine
import com.omnidot.lockwords.LineFit
import com.omnidot.lockwords.LineFont
import com.omnidot.lockwords.TextFit
import com.omnidot.lockwords.WatermarkColor
import com.omnidot.lockwords.WatermarkStyle
import com.omnidot.lockwords.WatermarkTypefaces
import com.omnidot.vessel.VesselFrame
import com.omnidot.vessel.VesselPainter
import com.omnidot.vessel.VesselShape
import com.omnidot.vessel.VesselStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class AdaptiveMatrixEngine {
    data class MatrixState(
        val total: Int,
        val completed: Int,
        val columns: Int,
        val rows: Int,
        val label: String,
        val currentIndex: Int?,
        /** Compact "80d left" style label shown below the dots. */
        val shortLabel: String = "",
        val percent: Int = 0,
    )

    fun stateFor(settings: OmniDotPreferences, today: LocalDate = LocalDate.now()): MatrixState {
        return when (settings.preset) {
            MatrixPreset.YEAR_PROGRESS -> {
                val total = today.lengthOfYear()
                val daysLeft = total - today.dayOfYear
                val columns = reflowColumns(settings.preset.columns, total, settings.heightStretch)
                MatrixState(
                    total,
                    today.dayOfYear,
                    columns,
                    ceil(total / columns.toFloat()).toInt(),
                    if (daysLeft == 1) "1 DAY LEFT" else "$daysLeft DAYS LEFT",
                    today.dayOfYear - 1,
                    "${daysLeft}d left",
                    today.dayOfYear * 100 / total,
                )
            }
            MatrixPreset.LIFE_IN_WEEKS -> {
                val elapsed = max(0, ChronoUnit.WEEKS.between(settings.birthDate, today).toInt())
                val columns = reflowColumns(settings.preset.columns, 4_160, settings.heightStretch)
                MatrixState(
                    4_160,
                    min(4_160, elapsed),
                    columns,
                    ceil(4_160 / columns.toFloat()).toInt(),
                    "${min(4_160, elapsed)} / 4160 WEEKS",
                    elapsed.takeIf { it in 0 until 4_160 && !today.isBefore(settings.birthDate) },
                    "${4_160 - min(4_160, elapsed)}w left",
                    min(4_160, elapsed) * 100 / 4_160,
                )
            }
            MatrixPreset.GOALS -> throw IllegalArgumentException("Goals use GoalsMatrix, not stateFor")
        }
    }

    /**
     * Height reflows the dots: a shorter grid fits more dots per row (fewer rows),
     * a taller one fewer dots per row (more rows). 1.0 keeps the preset's layout.
     */
    internal fun reflowColumns(baseColumns: Int, total: Int, heightStretch: Float): Int =
        Math.round(baseColumns / heightStretch).coerceIn(5, total)

    /** Adds columns until the grid is limited by the screen width, so a tall reflow still spans edge to edge. */
    internal fun fitToWidth(state: MatrixState, width: Int, height: Int, settings: OmniDotPreferences): MatrixState {
        var columns = state.columns
        while (columns < state.total) {
            val rows = ceil(state.total / columns.toFloat()).toInt()
            val g = gridGeometry(width, height, settings.copy(matrixScale = 1f), columns, rows)
            val fullWidth = width * (1f - 2 * .075f)
            if (columns * g.cell + (columns - 1) * g.gap >= fullWidth - 1f) break
            columns++
        }
        return state.copy(columns = columns, rows = ceil(state.total / columns.toFloat()).toInt())
    }

    data class GridGeometry(val left: Float, val top: Float, val cell: Float, val gap: Float, val adjustedTop: Float)

    fun render(
        size: Size,
        settings: OmniDotPreferences,
        goals: List<Goal> = emptyList(),
        today: LocalDate = LocalDate.now(),
        context: Context? = null,
    ): Bitmap {
        require(size.width > 0 && size.height > 0) { "Bitmap dimensions must be positive" }
        val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(BACKGROUND)
        // The view is drawn in a transparent layer so the watermark can go behind its dots (DST_OVER) once
        // the dot area is known.
        val watermarkOn = settings.watermarkEnabled && settings.watermarkText.isNotBlank()
        val layer = if (watermarkOn) canvas.saveLayer(null, null) else -1
        val contentBottom = drawContent(canvas, size, settings, goals, today)
        if (watermarkOn) {
            drawWatermark(canvas, size, settings, dotAreaTop(size, settings), contentBottom, context)
        }
        if (watermarkOn) canvas.restoreToCount(layer)
        if (settings.dailyLineEnabled) drawDailyLine(canvas, size, settings, contentBottom, today)
        return bitmap
    }

    private fun drawContent(canvas: Canvas, size: Size, settings: OmniDotPreferences, goals: List<Goal>, today: LocalDate): Float =
        if (settings.preset == MatrixPreset.GOALS) drawGoals(canvas, size, settings, goals, today)
        else drawTimeMatrix(canvas, size, settings, today)

    /**
     * Where the watermark sits when it is behind the dots, as a fraction of the height, so the position slider can
     * start there. Measured on a small bitmap with the same aspect ratio (the layout is proportional), so approximate.
     */
    fun watermarkAutoY(width: Int, height: Int, settings: OmniDotPreferences, goals: List<Goal>, today: LocalDate = LocalDate.now()): Float {
        val scale = 270f / width
        val size = Size(270, (height * scale).roundToInt().coerceAtLeast(1))
        val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val bottom = drawContent(Canvas(bitmap), size, settings, goals, today)
        bitmap.recycle()
        return ((dotAreaTop(size, settings) + bottom) / 2f / size.height).coerceIn(0f, 1f)
    }

    /** Where the dot area starts: the walk's first print, else the grid top. */
    private fun dotAreaTop(size: Size, settings: OmniDotPreferences): Float {
        if (settings.preset == MatrixPreset.GOALS && settings.vesselShape == VesselShape.FOOTSTEPS) {
            val prints = FootstepPath.layout(size.width, size.height, WALK_DAYS, settings.verticalOffset, settings.matrixScale, WordsBlock.fraction(settings))
            return prints.minOf { it.cy - it.reach }
        }
        return size.height * gridGeometry(size.width, size.height, settings, 1, 1, GAP_RATIO).adjustedTop
    }

    /** RGB from the chosen colour, alpha from the opacity (default white at 18% is 0x2EFFFFFF). */
    internal fun watermarkColor(settings: OmniDotPreferences): Int {
        val rgb = when (settings.watermarkColor) {
            WatermarkColor.WHITE -> 0xFFFFFF
            WatermarkColor.ACCENT -> settings.accentColor and 0xFFFFFF
            WatermarkColor.TODAY -> settings.todayColor and 0xFFFFFF
        }
        val alpha = (WatermarkStyle.clampOpacity(settings.watermarkOpacity) * 255f).roundToInt()
        return (alpha shl 24) or rgb
    }

    private fun drawWatermark(canvas: Canvas, size: Size, settings: OmniDotPreferences, dotTop: Float, contentBottom: Float, context: Context?) {
        val lines = TextFit.watermarkLines(settings.watermarkText)
        if (lines.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = watermarkColor(settings)
            typeface = WatermarkTypefaces.get(context, settings.watermarkFont)
            WatermarkTypefaces.variation(settings.watermarkFont)?.let { setFontVariationSettings(it) }
            textAlign = Paint.Align.CENTER
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER)
        }
        val tilt = settings.watermarkTilt
        // Rotated text is wider on screen by about 1/cos, so fit it a little narrower.
        val fitWidth = size.width * settings.watermarkSize.width * if (tilt) cos(Math.toRadians(WatermarkStyle.TILT_DEGREES.toDouble())).toFloat() else 1f
        paint.textSize = TextFit.watermarkSize(
            widthAt = { s -> paint.textSize = s; lines.maxOf { paint.measureText(it) } },
            targetWidth = fitWidth,
            maxSize = size.width * settings.watermarkSize.maxSize,
        )
        val cap = Rect().also { paint.getTextBounds("H", 0, 1, it) }.height().toFloat()
        val pitch = cap * 1.25f
        val block = (lines.size - 1) * pitch + cap
        val x = settings.watermarkX
        val y = settings.watermarkY
        val centerX: Float
        val centerY: Float
        if (x != null && y != null) {
            val blockW = lines.maxOf { paint.measureText(it) }
            val (boxW, boxH) = if (tilt) WatermarkStyle.tiltedBox(blockW, block) else blockW to block
            val centre = WatermarkStyle.placeCentre(x, y, boxW, boxH, size.width, size.height, size.width * .04f)
            centerX = centre.first
            centerY = centre.second
        } else {
            centerX = size.width / 2f
            centerY = WatermarkStyle.placeY(dotTop, contentBottom, .5f, block)
        }
        val first = centerY - (lines.size - 1) * pitch / 2f + cap / 2f
        val save = canvas.save()
        if (tilt) canvas.rotate(WatermarkStyle.TILT_DEGREES, centerX, centerY)
        lines.forEachIndexed { i, line -> canvas.drawText(line, centerX, first + i * pitch, paint) }
        canvas.restoreToCount(save)
    }

    /** Where the daily line starts, given the lowest y the view drew. */
    internal fun wordsTop(contentBottom: Float, height: Int): Float = contentBottom + height * .02f

    /** Fits the line into [room]: start 0.032w and minimum 0.026w, both multiplied by [scale]. */
    internal fun fitDailyLine(width: Int, scale: Float, room: Float, heightAt: (size: Float, maxLines: Int) -> Float): LineFit? =
        TextFit.dailyLine(heightAt, room, start = width * .032f * scale, min = width * .026f * scale)

    private fun lineTypeface(font: LineFont) = when (font) {
        LineFont.CLEAN -> android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        LineFont.CLASSIC -> android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.ITALIC)
        LineFont.MONO -> android.graphics.Typeface.MONOSPACE
    }

    private fun drawDailyLine(canvas: Canvas, size: Size, settings: OmniDotPreferences, contentBottom: Float, today: LocalDate) {
        val quote = DailyLine.pick(settings.lockLines, today) ?: return
        val top = wordsTop(contentBottom, size.height)
        val room = WordsBlock.SAFE_BOTTOM * size.height - top
        val textWidth = (size.width * (1f - 2 * .075f)).toInt()
        val face = lineTypeface(settings.lineFont)
        val by = quote.by?.let { "\u2014 $it" }

        fun layoutOf(text: String, paint: TextPaint, maxLines: Int, ellipsize: Boolean) =
            StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(maxLines)
                .apply { if (ellipsize) setEllipsize(TextUtils.TruncateAt.END) }
                .build()

        fun paintAt(textSize: Float, attribution: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (attribution) Color.argb((Color.alpha(MUTED_TEXT) * .7f).toInt(), Color.red(MUTED_TEXT), Color.green(MUTED_TEXT), Color.blue(MUTED_TEXT)) else MUTED_TEXT
            this.typeface = face
            this.textSize = if (attribution) textSize * .8f else textSize
        }

        fun layouts(textSize: Float, maxLines: Int): Pair<StaticLayout, StaticLayout?> {
            val ellipsize = maxLines < 3
            val body = layoutOf(quote.text, paintAt(textSize, false), if (ellipsize) maxLines else Int.MAX_VALUE, ellipsize)
            val attribution = by?.let { layoutOf(it, paintAt(textSize, true), 1, true) }
            return body to attribution
        }

        fun heightOf(textSize: Float, maxLines: Int): Float {
            val (body, attribution) = layouts(textSize, maxLines)
            if (maxLines >= 3 && body.lineCount > 3) return Float.MAX_VALUE
            return body.height + (attribution?.let { textSize * ATTRIBUTION_GAP + it.height } ?: 0f)
        }

        val fit = fitDailyLine(size.width, settings.lineSize.scale, room, ::heightOf) ?: return
        val (body, attribution) = layouts(fit.size, fit.maxLines)
        canvas.save()
        canvas.translate(size.width * .075f, top)
        body.draw(canvas)
        if (attribution != null) {
            canvas.translate(0f, body.height + fit.size * ATTRIBUTION_GAP)
            attribution.draw(canvas)
        }
        canvas.restore()
    }

    // Android does not expose OEM lockscreen overlay bounds. Use an aspect-ratio
    // responsive safe region: tall devices reserve more space for large clocks and
    // bottom shortcuts, while shorter devices reclaim enough room for the matrix.
    internal fun gridGeometry(
        width: Int,
        height: Int,
        settings: OmniDotPreferences,
        columns: Int,
        rows: Int,
        gapRatio: Float = settings.dotSpacing,
        // Time matrices fill the screen width and hang from the heading; extra rows from the
        // Height setting may run down to the screen bottom before the dots have to shrink.
        fillWidth: Boolean = settings.preset != MatrixPreset.GOALS,
    ): GridGeometry {
        val margin = width * 0.075f
        val aspectRatio = height.toFloat() / width
        val topFraction = when {
            aspectRatio >= 2.15f -> .42f
            aspectRatio >= 1.95f -> .40f
            else -> .38f
        }
        val bottomFraction = if (aspectRatio >= 2.15f) .18f else .16f
        val adjustedTop = (topFraction + settings.verticalOffset).coerceIn(.18f, .62f)
        val top = height * adjustedTop
        val block = WordsBlock.fraction(settings)
        val labelBelow = settings.labelPosition == LabelPosition.BELOW
        // With the daily line on, everything ends above its block; goals also keep the strip for today's vessel.
        val vesselStrip = if (settings.lockPeriod == LockPeriod.THIS_YEAR) 0f else FootstepPath.UNDER_GRID
        val bottom = height * (1f - bottomFraction + settings.verticalOffset).let {
            if (block > 0f) min(it, WordsBlock.SAFE_BOTTOM - block - vesselStrip) else it
        }
        val availableWidth = width - margin * 2
        // Leave room under the grid for the "80d left" label when it sits below.
        val screenBottom = height * (if (labelBelow) .92f else .97f).let {
            if (block > 0f) min(it, WordsBlock.SAFE_BOTTOM - block) else it
        }
        val availableHeight = (if (fillWidth) screenBottom else bottom) - top
        val rowsSpan = rows + (rows - 1) * gapRatio
        val heightFit = if (block > 0f && fillWidth && labelBelow) {
            // The label hangs under the grid by its real offset; its baseline and descent end above the words block too.
            val text = labelTextSize(width)
            min(
                (availableHeight - text * LABEL_DESCENT) / (rowsSpan + LABEL_GAP),
                (availableHeight - text * (LABEL_GAP + LABEL_DESCENT)) / rowsSpan,
            )
        } else {
            availableHeight / rowsSpan
        }
        val fitted = min(availableWidth / (columns + (columns - 1) * gapRatio), heightFit)
        // A larger scale may not push the grid (or its label) into the words block.
        val cell = (fitted * settings.matrixScale).let { if (block > 0f) min(it, heightFit) else it }
        val gap = cell * gapRatio
        val gridWidth = columns * cell + (columns - 1) * gap
        val gridHeight = rows * cell + (rows - 1) * gap
        val gridTop = if (fillWidth) top else top + (availableHeight - gridHeight) / 2f
        return GridGeometry((width - gridWidth) / 2f, gridTop, cell, gap, adjustedTop)
    }

    private fun titlePaint(size: Size) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        textSize = max(20f, size.width * 0.038f)
        letterSpacing = 0.08f
    }

    private fun detailPaint(size: Size) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MUTED_TEXT
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        textSize = max(14f, size.width * 0.026f)
        letterSpacing = 0.12f
    }

    /** Returns the lowest y drawn. */
    private fun drawTimeMatrix(canvas: Canvas, size: Size, settings: OmniDotPreferences, today: LocalDate): Float {
        val state = fitToWidth(stateFor(settings, today), size.width, size.height, settings)
        val labelBelow = settings.labelPosition == LabelPosition.BELOW
        val isLockscreenSafeYear = settings.preset == MatrixPreset.YEAR_PROGRESS
        val g = gridGeometry(size.width, size.height, settings, state.columns, state.rows)
        val titlePaint = titlePaint(size)
        val detailPaint = detailPaint(size)
        if (!labelBelow && !isLockscreenSafeYear) {
            canvas.drawText(settings.preset.title.uppercase(), g.left, max(titlePaint.textSize, g.top - size.height * .045f), titlePaint)
            drawNumberInTodayColor(canvas, state.label, g.left, max(titlePaint.textSize + detailPaint.textSize, g.top - size.height * .018f), detailPaint, settings)
        }

        val past = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = settings.accentColor }
        val current = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = settings.todayColor }
        val future = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = settings.futureColor }
        repeat(state.total) { index ->
            val x = g.left + (index % state.columns) * (g.cell + g.gap)
            val y = g.top + (index / state.columns) * (g.cell + g.gap)
            val paint = when {
                index == state.currentIndex -> current
                index < state.completed -> past
                else -> future
            }
            drawDot(canvas, RectF(x, y, x + g.cell, y + g.cell), settings.dotShape, paint)
        }
        val gridBottom = g.top + state.rows * g.cell + (state.rows - 1) * g.gap
        if (labelBelow) {
            return drawLabelBelow(canvas, size, g, state, settings)
        } else if (isLockscreenSafeYear) {
            val remainingPaint = Paint(titlePaint).apply {
                textSize = max(28f, size.width * .065f)
                letterSpacing = .04f
            }
            drawNumberInTodayColor(canvas, state.label, g.left, size.height * (g.adjustedTop - .055f), remainingPaint, settings)
            canvas.drawText("YEAR IN DOTS", g.left, size.height * (g.adjustedTop - .03f), detailPaint)
        }
        return gridBottom
    }

    private fun drawDot(canvas: Canvas, rect: RectF, shape: DotShape, paint: Paint) {
        when (shape) {
            DotShape.CIRCLE -> canvas.drawOval(rect, paint)
            DotShape.ROUNDED -> {
                val radius = max(1f, rect.width() * .24f)
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
            DotShape.SQUARE -> canvas.drawRect(rect, paint)
        }
    }

    /** "80d left · 78%" centred under the grid: the number in today's colour, the words white, the percent muted. */
    /** Returns the label's lowest y (its baseline plus descent). */
    private fun drawLabelBelow(canvas: Canvas, size: Size, g: GridGeometry, state: MatrixState, settings: OmniDotPreferences): Float {
        val textSize = labelTextSize(size.width)
        val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        }
        val rest = Paint(words).apply { color = MUTED_TEXT }
        val tail = " · ${state.percent}%"
        val width = words.measureText(state.shortLabel) + rest.measureText(tail)
        val x = (size.width - width) / 2f
        val gridBottom = g.top + state.rows * g.cell + (state.rows - 1) * g.gap
        val y = gridBottom + labelBaselineOffset(size.width, g.cell)
        val end = drawNumberInTodayColor(canvas, state.shortLabel, x, y, words, settings)
        canvas.drawText(tail, end, y, rest)
        return y + textSize * LABEL_DESCENT
    }

    internal fun labelTextSize(width: Int): Float = max(14f, width * .028f)

    /** How far below the grid's last row the label's baseline sits. */
    internal fun labelBaselineOffset(width: Int, cell: Float): Float = max(cell * LABEL_GAP, labelTextSize(width) * LABEL_GAP)

    /** Draws [text] with its leading number ("80" in "80 DAYS LEFT") in today's colour; returns the end x. */
    private fun drawNumberInTodayColor(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint, settings: OmniDotPreferences): Float {
        val number = text.takeWhile(Char::isDigit)
        val words = text.drop(number.length)
        val numberPaint = Paint(paint).apply { color = settings.todayColor }
        canvas.drawText(number, x, y, numberPaint)
        val wordsX = x + numberPaint.measureText(number)
        canvas.drawText(words, wordsX, y, paint)
        return wordsX + paint.measureText(words)
    }

    /** Returns the lowest y drawn. */
    private fun drawGoals(canvas: Canvas, size: Size, settings: OmniDotPreferences, goals: List<Goal>, today: LocalDate): Float {
        if (settings.vesselShape == VesselShape.FOOTSTEPS) return drawWalk(canvas, size, settings, goals, today)
        val matrix = GoalsMatrix.build(goals, settings.lockPeriod, today)
        val g = gridGeometry(size.width, size.height, settings, matrix.columns, matrix.rows, GAP_RATIO)
        val title = titlePaint(size).apply { textSize = max(28f, size.width * .06f); letterSpacing = .02f }
        val detail = detailPaint(size)
        canvas.drawText(matrix.title, g.left, size.height * (g.adjustedTop - .055f), title)
        val box = todayVesselBox(size.width, size.height, g, matrix.rows, settings.lockPeriod, WordsBlock.fraction(settings))
        val todayFill = GoalDays.dayFill(today, goals, today)
        // With no room for the today vessel, today's count joins the detail line instead.
        val detailText = if (box == null && todayFill != null) "${matrix.detail} · ${VesselCopy.count(todayFill)}" else matrix.detail
        drawFitted(canvas, detailText, g.left, size.height * (g.adjustedTop - .03f), size.width * .95f - g.left, detail)

        val painter = VesselPainter(settings.vesselShape, settings.profileVariant)
        val small = VesselStyle(detailed = false)
        val future = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INACTIVE }
        matrix.cells.forEachIndexed { index, date ->
            if (date == null) return@forEachIndexed
            val x = g.left + (index % matrix.columns) * (g.cell + g.gap)
            val y = g.top + (index / matrix.columns) * (g.cell + g.gap)
            val rect = RectF(x, y, x + g.cell, y + g.cell)
            if (date.isAfter(today)) {
                canvas.drawOval(rect.inset(g.cell * .18f), future)
            } else {
                drawDay(canvas, painter, rect, GoalDays.dayFill(date, goals, today), small, date == today)
            }
        }

        val gridBottom = g.top + matrix.rows * g.cell + (matrix.rows - 1) * g.gap
        if (box == null) return gridBottom
        val rect = RectF(box.left, box.top, box.right, box.bottom)
        val fill = todayFill
        drawDay(canvas, painter, rect, fill, VesselStyle(detailed = true), today = true)
        val textX = rect.right + size.width * .04f
        val maxWidth = size.width * .95f - textX
        val count = Paint(title).apply { textSize = max(20f, size.width * .045f) }
        if (fill == null) {
            drawFitted(canvas, VesselCopy.emptyState(goals.any { !it.archived }), textX, rect.centerY(), maxWidth, detail)
        } else {
            drawFitted(canvas, VesselCopy.count(fill), textX, rect.centerY() - detail.textSize * .4f, maxWidth, count)
            drawFitted(canvas, VesselCopy.line(fill), textX, rect.centerY() + detail.textSize * 1.4f, maxWidth, detail)
        }
        return max(gridBottom, box.bottom)
    }

    /**
     * Footsteps: the last [WALK_DAYS] days as one walk up the screen, whatever the lock period. Each day is a
     * print filling heel to toe; a day with nothing done is a faint empty print, so the walk is never broken.
     */
    private fun drawWalk(canvas: Canvas, size: Size, settings: OmniDotPreferences, goals: List<Goal>, today: LocalDate): Float {
        val prints = FootstepPath.layout(size.width, size.height, WALK_DAYS, settings.verticalOffset, settings.matrixScale, WordsBlock.fraction(settings))
        val margin = size.width * .075f
        val adjustedTop = gridGeometry(size.width, size.height, settings, 1, 1, GAP_RATIO).adjustedTop
        val title = titlePaint(size).apply { textSize = max(28f, size.width * .06f); letterSpacing = .02f }
        val detail = detailPaint(size)
        canvas.drawText("Your walk", margin, size.height * (adjustedTop - .055f), title)
        val (done, of) = GoalDays.showedUp(goals, today, WALK_DAYS)
        if (of > 0) drawFitted(canvas, VesselCopy.showedUp(done, of, WALK_DAYS), margin, size.height * (adjustedTop - .03f), size.width - margin * 2, detail)

        val painter = VesselPainter(settings.vesselShape, settings.profileVariant)
        val past = VesselStyle(detailed = false)
        val quiet = VesselStyle(outline = QUIET_OUTLINE, detailed = false)
        val missed = VesselStyle(outline = MISSED_OUTLINE, empty = MISSED_EMPTY, detailed = false)
        val burdened = VesselStyle(outline = BURDEN_OUTLINE, empty = BURDEN_EMPTY, detailed = false)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        prints.forEachIndexed { index, print ->
            val date = today.minusDays((prints.size - 1 - index).toLong())
            val fill = GoalDays.dayFill(date, goals, today)
            val previousDay = GoalDays.dayFill(date.minusDays(1), goals, today)
            val carriesBurden = index > 0 && previousDay != null && previousDay.done < previousDay.active
            if (print.isToday) {
                glow.shader = RadialGradient(
                    print.cx, print.cy, print.reach,
                    intArrayOf(TODAY_GLOW, TODAY_GLOW and 0x00FFFFFF), null, Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(print.cx, print.cy, print.reach, glow)
            }
            val style = when {
                print.isToday -> VesselStyle(detailed = true)
                fill == null -> quiet
                fill.done == 0 -> missed
                carriesBurden -> burdened
                else -> past
            }
            val halfW = print.size * print.boxAspect / 2f
            val halfH = print.size / 2f
            canvas.save()
            canvas.rotate(print.angleDeg, print.cx, print.cy)
            if (print.mirrored) canvas.scale(-1f, 1f, print.cx, print.cy)
            drawDay(canvas, painter, RectF(print.cx - halfW, print.cy - halfH, print.cx + halfW, print.cy + halfH), fill, style, today = false)
            canvas.restore()
            if (!print.isToday && fill != null && fill.done == 0) {
                drawMissedCrack(canvas, print)
            }
            if (carriesBurden && index > 0) {
                drawBurdenLink(canvas, prints[index - 1], print)
            }
        }

        val todayFill = GoalDays.dayFill(today, goals, today)
        val copyTop = prints.maxOf { it.cy + it.reach }
        val count = Paint(title).apply { textSize = max(20f, size.width * .045f) }
        val firstY = copyTop + size.height * .032f
        val secondY = copyTop + size.height * .058f
        if (todayFill == null) {
            drawCentered(canvas, VesselCopy.emptyState(goals.any { !it.archived }), firstY, margin, size, detail)
        } else {
            drawCentered(canvas, VesselCopy.count(todayFill), firstY, margin, size, count)
            drawCentered(canvas, VesselCopy.line(todayFill), secondY, margin, size, detail)
        }
        return secondY + detail.textSize * LABEL_DESCENT
    }

    private fun drawCentered(canvas: Canvas, text: String, y: Float, margin: Float, size: Size, paint: Paint) {
        val x = max(margin, (size.width - paint.measureText(text)) / 2f)
        drawFitted(canvas, text, x, y, size.width - margin * 2, paint)
    }

    private fun drawMissedCrack(canvas: Canvas, print: FootstepPath.Print) {
        val crack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MISSED_OUTLINE
            style = Paint.Style.STROKE
            strokeWidth = max(2f, print.size * .018f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = android.graphics.Path().apply {
            moveTo(print.cx - print.size * .10f, print.cy - print.size * .30f)
            lineTo(print.cx - print.size * .02f, print.cy - print.size * .12f)
            lineTo(print.cx - print.size * .09f, print.cy)
            lineTo(print.cx + print.size * .04f, print.cy + print.size * .14f)
            lineTo(print.cx + print.size * .01f, print.cy + print.size * .28f)
        }
        canvas.save()
        canvas.rotate(print.angleDeg, print.cx, print.cy)
        canvas.drawPath(path, crack)
        canvas.restore()
    }

    private fun drawBurdenLink(canvas: Canvas, missed: FootstepPath.Print, next: FootstepPath.Print) {
        val link = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BURDEN_LINK
            style = Paint.Style.STROKE
            strokeWidth = max(3f, missed.size * .045f)
            strokeCap = Paint.Cap.ROUND
        }
        val path = android.graphics.Path().apply {
            moveTo(missed.cx, missed.cy + missed.reach * .55f)
            quadTo(
                (missed.cx + next.cx) / 2f,
                (missed.cy + next.cy) / 2f,
                next.cx,
                next.cy - next.reach * .55f,
            )
        }
        canvas.drawPath(path, link)
    }

    /** A day as a vessel: filled with its goal colours, or an empty outline when it has no goal. */
    private fun drawDay(canvas: Canvas, painter: VesselPainter, rect: RectF, fill: DayFill?, style: VesselStyle, today: Boolean) {
        val frame = VesselFrame(level = fill?.fraction ?: 0f, glow = if (fill?.isFull == true) 1f else 0f)
        painter.draw(canvas, rect, fill?.colors.orEmpty(), fill?.active ?: 1, frame, style, today)
    }

    /** Draws [text] at [paint]'s size, shrunk just enough to fit in [maxWidth]. */
    private fun drawFitted(canvas: Canvas, text: String, x: Float, y: Float, maxWidth: Float, paint: Paint) {
        val room = maxWidth.coerceAtLeast(1f)
        val width = paint.measureText(text)
        val fitted = if (width <= room) paint else Paint(paint).apply { textSize = paint.textSize * room / width }
        canvas.drawText(text, x, y, fitted)
    }

    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /**
     * Where today's large vessel goes: under the grid, left-aligned with it (kept on screen),
     * 0.11 of the screen wide, shrunk when the room above the gesture area is short. Null when
     * there is no room for a readable vessel, and for the year grid, which fills the space.
     * A [wordsBlock] above 0 moves the floor up to end above it.
     */
    internal fun todayVesselBox(width: Int, height: Int, grid: GridGeometry, rows: Int, period: LockPeriod, wordsBlock: Float = 0f): Box? {
        if (period == LockPeriod.THIS_YEAR) return null
        val gridBottom = grid.top + rows * (grid.cell + grid.gap) - grid.gap
        val top = gridBottom + max(grid.gap, height * .02f)
        val floor = if (wordsBlock > 0f) WordsBlock.SAFE_BOTTOM - wordsBlock else TODAY_VESSEL_FLOOR
        val boxHeight = min(width * TODAY_VESSEL_WIDTH * TODAY_VESSEL_ASPECT, height * floor - top)
        val boxWidth = boxHeight / TODAY_VESSEL_ASPECT
        if (boxWidth < width * TODAY_VESSEL_MIN_WIDTH) return null
        val margin = width * .04f
        val left = grid.left.coerceIn(margin, width - boxWidth - margin)
        return Box(left, top, left + boxWidth, top + boxHeight)
    }

    private fun RectF.inset(by: Float) = RectF(left + by, top + by, right - by, bottom - by)

    /** [loadGoals] runs inside the write lock, so the last write always draws the latest goals. */
    suspend fun applyToLockscreen(context: Context, settings: OmniDotPreferences, loadGoals: suspend () -> List<Goal>) = writeLock.withLock {
        val goals = loadGoals()
        withContext(Dispatchers.IO) {
            val wallpaperManager = WallpaperManager.getInstance(context)
            check(wallpaperManager.isWallpaperSupported) { "Wallpapers are disabled on this device" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                check(wallpaperManager.isSetWallpaperAllowed) { "Wallpaper changes are blocked by device policy" }
            }
            // desiredMinimumWidth commonly describes a horizontally scrolling *home-screen*
            // wallpaper (often 2x the panel width). FLAG_LOCK needs the physical panel bounds;
            // using the former causes OEM lock screens to crop the matrix in half.
            val displaySize = physicalDisplaySize(context)
            // Encode fully before touching the system file. setBitmap streams PNG compression
            // straight into it, so an overlapping write or a process kill mid-encode leaves a
            // truncated PNG that the lock screen draws as the top rows over black.
            val png = render(displaySize, settings, goals, context = context).let { bitmap ->
                try {
                    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                } finally {
                    bitmap.recycle()
                }
            }
            val fullFrame = Rect(0, 0, displaySize.width, displaySize.height)
            val id = wallpaperManager.setStream(ByteArrayInputStream(png), fullFrame, true, WallpaperManager.FLAG_LOCK)
            check(id != 0) { "The lock screen rejected the wallpaper" }
        }
    }

    /** Lock screen wallpapers are portrait; normalise whatever orientation the display reports. */
    internal fun portraitSize(width: Int, height: Int): Pair<Int, Int> = minOf(width, height) to maxOf(width, height)

    // Read the panel from DisplayManager rather than WindowManager: it works from workers and
    // receivers (non-visual contexts), and is independent of split-screen or the current rotation.
    private fun physicalDisplaySize(context: Context): Size {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val mode = display.mode
        val (w, h) = portraitSize(mode.physicalWidth, mode.physicalHeight)
        return Size(w, h)
    }

    companion object {
        /** One wallpaper write at a time across the process: goal toggles, Apply, workers and receivers all set it. */
        private val writeLock = Mutex()
        private const val GAP_RATIO = .42f
        private const val LABEL_GAP = 2.2f // label baseline below the grid, in cells or label heights, whichever is larger

        /** Room kept under the label's baseline for its descenders, as a share of its text size. */
        internal const val LABEL_DESCENT = .3f
        private const val BACKGROUND = 0xFF121417.toInt()
            private const val ATTRIBUTION_GAP = .4f // space above the attribution, in text sizes
        private const val INACTIVE = -14_277_082 // #FF262626
        private const val MUTED_TEXT = -6_579_301 // #FF9B9B9B
        private const val TODAY_VESSEL_WIDTH = .11f
        private const val TODAY_VESSEL_ASPECT = 1.25f
        private const val TODAY_VESSEL_MIN_WIDTH = .05f
        private const val TODAY_VESSEL_FLOOR = .96f // keep clear of the gesture bar and lock shortcuts
        private const val WALK_DAYS = 28
        private const val QUIET_OUTLINE = 0x40F1ECE6 // a faint print for a day with nothing done
        private const val MISSED_OUTLINE = 0xA9FF6B5E.toInt() // red outline for a day with goals missed
        private const val MISSED_EMPTY = 0x22FF6B5E // dim red fill for the missed print
        private const val BURDEN_OUTLINE = 0xD9E47A6F.toInt() // heavier red rim carried into tomorrow
        private const val BURDEN_EMPTY = 0x28E47A6F // dim ember fill carried into tomorrow
        private const val BURDEN_LINK = 0x90E47A6F.toInt() // a visible consequence trail between footsteps
        private const val TODAY_GLOW = 0x29FFE2BE // soft warm light behind today's print
    }
}
