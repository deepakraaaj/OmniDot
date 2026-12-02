package com.omnidot.vessel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.omnidot.goals.DayFill
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/** Colours of the vessel chrome. [detailed] adds the surface line, detail strokes and highlights; use it above 48 dp wide. */
data class VesselStyle(
    val outline: Int = 0x73F1ECE6,
    val empty: Int = 0x14F1ECE6,
    val todayMarker: Int = 0xFFF1ECE6.toInt(),
    val detailed: Boolean,
)

/** Draws a day as a shape filling with coloured layers. Shared by the lock screen, widget and app. */
class VesselPainter(shape: VesselShape, variant: ProfileVariant) {
    private val isTarget = shape == VesselShape.TARGET
    private val outline = VesselOutlines.of(shape, variant)
    private val table = CachedAreaTable(AreaTable.of(outline))
    private val unitBody = outline.body.toPath()
    private val unitDetails = outline.details.map { it.toPath() }
    private val unitRays = outline.rays.map { it.toPath() }

    // The shape's extent inside the unit box (it is centred there).
    private val unitW = min(1f, outline.aspect)
    private val unitH = min(1f, 1f / outline.aspect)

    // Geometry for the last box drawn into.
    private val lastBox = RectF()
    private var lastToday = false
    private var lastDetailed = false
    private val area = RectF() // where the shape is fitted, inside the halo and dot margins
    private var dotR = 0f
    private val matrix = Matrix()
    private val body = Path()
    private val details = unitDetails.map { Path() }
    private val rays = unitRays.map { Path() }
    private var scale = 0f
    private var cx = 0f
    private var cy = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val band = Path()
    private val surface = Path()
    private var waveX = FloatArray(0)
    private var waveY = FloatArray(0)
    private var edgeY = FloatArray(0)
    // sin and cos of each sample's position along the two waves, so a frame only needs the
    // phase's sin and cos (angle addition) instead of two sin() calls per sample and edge.
    private var mainSin = FloatArray(0)
    private var mainCos = FloatArray(0)
    private var secondSin = FloatArray(0)
    private var secondCos = FloatArray(0)

    // Shaders are rebuilt only when what they depend on changes, not every frame.
    private val ring = Path()
    private val arrow = Path()
    private var rings: List<Pair<Float, Float>> = emptyList()
    private var ringsFor = -1
    private var bevel: Shader? = null
    private var highlight: Shader? = null
    private var bevelShown = -1
    private var bevelR = Float.NaN
    private var bevelN = -1
    private var shade: Shader? = null
    private var shadeTop = Float.NaN
    private var shadeBottom = Float.NaN
    private var shadeDetailed = false
    private var haloShader: Shader? = null
    private var haloKey = Float.NaN
    private var inner: Shader? = null
    private var innerKey = Float.NaN
    private var stream: Shader? = null
    private var streamTop = Float.NaN
    private var streamBottom = Float.NaN
    private var streamColor = 0

    fun draw(
        canvas: Canvas,
        box: RectF,
        colors: List<Int>,
        active: Int,
        frame: VesselFrame,
        style: VesselStyle,
        today: Boolean = false,
    ) {
        if (box.width() <= 0f || box.height() <= 0f) return
        fit(box, today, style.detailed)
        if (scale <= 0f) return
        val shapeH = unitH * scale
        val lineW = max(1f, shapeH * 0.007f)
        val glow = frame.glow.coerceIn(0f, 1f)

        if (style.detailed && glow > 0.01f) drawHalo(canvas, box, glow)

        if (isTarget) {
            drawTarget(canvas, box, colors, active, frame, style, lineW, glow)
            if (today) drawToday(canvas, style)
            return
        }

        canvas.save()
        canvas.clipPath(body)
        fill.shader = null
        fill.color = style.empty
        canvas.drawPaint(fill)
        val surfaceY = table.levelY(frame.level)
        // Until the pour lands, the new colour (last) is still falling and the old top keeps the wave.
        val layers = if (frame.pour?.landed == false) colors.dropLast(1) else colors
        if (active > 0 && layers.isNotEmpty() && frame.level > 0.003f) {
            drawLiquid(canvas, layers, active, frame, surfaceY, style.detailed, lineW)
        }
        if (glow > 0.01f) drawInnerLight(canvas, glow)
        if (style.detailed) {
            stroke.shader = null
            stroke.color = 0x38FFFFFF
            stroke.strokeWidth = lineW * 1.1f
            details.forEach { canvas.drawPath(it, stroke) }
        }
        canvas.restore()

        stroke.shader = null
        // Small vessels have no room for the halo: a warm outline marks a full day instead.
        stroke.color = if (!style.detailed && glow > 0.5f) FULL_OUTLINE else style.outline
        stroke.strokeWidth = lineW
        canvas.drawPath(body, stroke)

        // Rays reach into the halo margin, so only detailed vessels have room for them.
        if (style.detailed && glow > 0.01f && rays.isNotEmpty()) {
            stroke.color = FULL_OUTLINE and 0x00FFFFFF or ((0xE6 * glow).toInt() shl 24)
            stroke.strokeWidth = lineW * 2.5f
            rays.forEach { canvas.drawPath(it, stroke) }
        }

        frame.pour?.let { drawPour(canvas, box, it, surfaceY, shapeH) }

        if (today) drawToday(canvas, style)
    }

    private fun drawToday(canvas: Canvas, style: VesselStyle) {
        fill.shader = null
        fill.color = style.todayMarker
        canvas.drawCircle(area.centerX(), area.bottom + dotR * 1.5f, dotR, fill)
    }

    private fun px(ux: Float) = cx + (ux - 0.5f) * scale
    private fun py(uy: Float) = cy + (uy - 0.5f) * scale

    // A detailed shape always sits inside a margin wide enough for the full halo, glowing or not,
    // so it never changes size when the day fills. Small vessels draw no halo and use the whole
    // box. On today a strip below the shape is kept for the dot.
    private fun fit(box: RectF, today: Boolean, detailed: Boolean) {
        if (box == lastBox && today == lastToday && detailed == lastDetailed && scale > 0f) return
        lastBox.set(box)
        lastToday = today
        lastDetailed = detailed
        val halo = if (detailed) HALO_BLUR * box.height() else 0f
        dotR = (box.height() * 0.03f).coerceIn(1.5f, 6f)
        area.set(box.left + halo, box.top + halo, box.right - halo, box.bottom - halo - if (today) dotR * 3f else 0f)
        scale = max(0f, min(area.width() / unitW, area.height() / unitH))
        cx = area.centerX()
        cy = area.centerY()
        matrix.setScale(scale, scale)
        matrix.postTranslate(cx - 0.5f * scale, cy - 0.5f * scale)
        unitBody.transform(matrix, body)
        unitDetails.forEachIndexed { i, p -> p.transform(matrix, details[i]) }
        unitRays.forEachIndexed { i, p -> p.transform(matrix, rays[i]) }
        // One wave sample every ~5 px across the shape: the chord to the curve between samples
        // stays far below a pixel at these wavelengths.
        val left = px(0.5f - unitW / 2f)
        val right = px(0.5f + unitW / 2f)
        val n = max(8, ((right - left) / WAVE_STEP_PX).toInt()) + 1
        waveX = FloatArray(n) { left + (right - left) * it / (n - 1) }
        waveY = FloatArray(n)
        edgeY = FloatArray(n)
        val u = FloatArray(n) { (waveX[it] - cx) / (unitW * scale) } // across the shape, in shape widths
        mainSin = FloatArray(n) { sin(u[it] * MAIN_K) }
        mainCos = FloatArray(n) { cos(u[it] * MAIN_K) }
        secondSin = FloatArray(n) { sin(u[it] * SECOND_K) }
        secondCos = FloatArray(n) { cos(u[it] * SECOND_K) }
        shade = null
        bevel = null
        highlight = null
        haloShader = null
        inner = null
        stream = null
    }

    private fun drawLiquid(
        canvas: Canvas,
        colors: List<Int>,
        active: Int,
        frame: VesselFrame,
        surfaceY: Float,
        detailed: Boolean,
        lineW: Float,
    ) {
        val surf = py(surfaceY)
        val amp = frame.waveAmp * unitH * scale
        // Only the top surface calms near the brim, so a full vessel still looks full; the layer
        // edges inside keep their waves.
        val topAmp = amp * ((1f - frame.level) / BRIM_CALM).coerceIn(0f, 1f)
        val slope = tan(frame.tilt)
        val phase = frame.wavePhase
        setPhase(phase)
        for (i in waveX.indices) waveY[i] = tiltedEdge(surf, waveX[i], cx, slope) + wave(i) * topAmp
        val bottom = py(0.5f + unitH / 2f) + 1f
        val bounds = table.boundaries(colors.size, active)

        // Each band is painted from the bottom up to its top edge, topmost first, so the next one
        // down covers it below its own top: no seams between bands. The top band's edge is the wave;
        // each edge below is tilted with the surface and carries a weaker, slightly shifted copy of
        // the wave, kept at or below the edge above it so the layers stay in order.
        fill.shader = null
        waveY.copyInto(edgeY)
        for (i in colors.indices.reversed()) {
            if (i < colors.lastIndex) {
                val depth = colors.lastIndex - i
                val layerAmp = amp * LAYER_WAVE * LAYER_FADE.pow(depth - 1)
                val edge = py(bounds[i + 1])
                setPhase(phase - LAYER_SHIFT * depth)
                for (j in waveX.indices) {
                    val y = tiltedEdge(edge, waveX[j], cx, slope) + wave(j) * layerAmp
                    edgeY[j] = max(y, edgeY[j])
                }
            }
            bandPath(bottom, edgeY)
            fill.color = colors[i]
            canvas.drawPath(band, fill)
        }

        // Soft vertical shading over the whole liquid: a highlight under the surface, darker below.
        bandPath(bottom, waveY)
        val top = surf - topAmp
        if (shade == null || top != shadeTop || bottom != shadeBottom || detailed != shadeDetailed) {
            shade = LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(if (detailed) 0x29FFFFFF else 0x00FFFFFF, 0x00FFFFFF, 0x59140020),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            shadeTop = top
            shadeBottom = bottom
            shadeDetailed = detailed
        }
        fill.shader = shade
        canvas.drawPath(band, fill)
        fill.shader = null

        if (!detailed) return
        surface.rewind()
        for (i in waveX.indices) {
            if (i == 0) surface.moveTo(waveX[i], waveY[i]) else surface.lineTo(waveX[i], waveY[i])
        }
        stroke.color = 0x80FFFFFF.toInt()
        stroke.strokeWidth = lineW * 0.9f
        canvas.drawPath(surface, stroke)

        stroke.strokeWidth = max(1f, lineW * 0.6f)
        for (b in frame.bubbles) {
            if (b.y > tiltedEdge(surfaceY, b.x, 0.5f, slope) + 1.4f * frame.waveAmp * unitH + 0.02f) canvas.drawCircle(px(b.x), py(b.y), b.r * scale, stroke)
        }
    }

    private var phaseSin = 0f
    private var phaseCos = 1f
    private var secondPhaseSin = 0f
    private var secondPhaseCos = 1f

    /** Sets the phase that [wave] uses. */
    private fun setPhase(phase: Float) {
        phaseSin = sin(phase)
        phaseCos = cos(phase)
        secondPhaseSin = sin(SECOND_SPEED * phase)
        secondPhaseCos = cos(SECOND_SPEED * phase)
    }

    /**
     * Two travelling waves at sample [i], in units of the main wave's amplitude:
     * sin(u·MAIN_K + phase) + SECOND_AMP·sin(u·SECOND_K − SECOND_SPEED·phase), by angle addition.
     */
    private fun wave(i: Int): Float =
        mainSin[i] * phaseCos + mainCos[i] * phaseSin +
            SECOND_AMP * (secondSin[i] * secondPhaseCos - secondCos[i] * secondPhaseSin)

    /** The liquid between [bottom] and the edge [top] (one y per wave sample). */
    private fun bandPath(bottom: Float, top: FloatArray) {
        band.rewind()
        band.moveTo(waveX.first(), bottom)
        for (i in waveX.indices) band.lineTo(waveX[i], min(bottom, top[i]))
        band.lineTo(waveX.last(), bottom)
        band.close()
    }

    /**
     * The target: one ring per active goal, filled from the outside in with the goals done, and an
     * arrow in the latest one. While a pour falls the new ring stays empty and a new arrow flies in;
     * the old arrow stays put until it lands, then the new one quivers. Tilt and waves do not apply.
     */
    private fun drawTarget(
        canvas: Canvas,
        box: RectF,
        colors: List<Int>,
        active: Int,
        frame: VesselFrame,
        style: VesselStyle,
        lineW: Float,
        glow: Float,
    ) {
        val n = max(1, active)
        val r = unitW * scale / 2f
        if (n != ringsFor) {
            rings = TargetGeometry.ringBounds(n)
            ringsFor = n
        }
        val pour = frame.pour
        val falling = pour?.landed == false
        val shown = (if (falling) colors.size - 1 else colors.size).coerceIn(0, n)
        val sinceLanding = pour?.takeIf { it.landed }?.sinceLanding
        val ringW = r / n

        canvas.save()
        canvas.clipPath(body)
        fill.shader = null
        fill.color = style.empty
        canvas.drawPaint(fill)
        // Each coloured ring reaches a pixel under the next one in, so no background shows at the seams.
        for (i in 0 until shown) {
            val (inner, outer) = rings[i]
            ringPath(outer * r, if (i < shown - 1) max(0f, inner * r - 1f) else inner * r)
            fill.color = colors[i]
            canvas.drawPath(ring, fill)
        }
        if (shown > 0) {
            val innerEdge = rings[shown - 1].first
            ringPath(r, innerEdge * r)
            if (style.detailed) drawRingShading(canvas, shown, r, innerEdge)
            val flash = TargetGeometry.thud(sinceLanding)
            if (flash > 0.01f) {
                val (inner, outer) = rings[shown - 1]
                ringPath(outer * r, inner * r)
                fill.color = 0x00FFFFFF or ((0x5C * flash).toInt() shl 24)
                canvas.drawPath(ring, fill)
            }
        }
        stroke.shader = null
        // Coloured rings are told apart by a faint dark line, empty ones by a dim outline, where they are wide enough.
        if (style.detailed || ringW >= lineW * 3f) {
            stroke.strokeWidth = lineW * 0.8f
            for (i in 1 until n) {
                val coloured = i < shown
                if (coloured && !style.detailed) continue
                stroke.color = if (coloured) 0x40000000 else style.outline and 0x00FFFFFF or ((style.outline ushr 25) shl 24)
                canvas.drawCircle(cx, cy, rings[i].second * r, stroke)
            }
        }
        if (glow > 0.01f) drawInnerLight(canvas, glow)
        canvas.restore()

        stroke.color = if (!style.detailed && glow > 0.5f) FULL_OUTLINE else style.outline
        stroke.strokeWidth = lineW
        canvas.drawCircle(cx, cy, r, stroke)

        // One arrow at a time: the old one stays in its ring while the new one is in the air.
        canvas.save()
        canvas.clipRect(box)
        if (falling) {
            if (shown > 0) drawArrow(canvas, box, shown - 1, n, r, 0f, 0f, style.detailed)
            val next = min(colors.size, n) - 1
            if (next >= 0) drawArrow(canvas, box, next, n, r, TargetGeometry.flightOffset(pour!!.fall), 0f, style.detailed)
        } else if (shown > 0) {
            val swing = TargetGeometry.wobble(sinceLanding, frame.waveAmp, frame.wavePhase)
            drawArrow(canvas, box, TargetGeometry.ringIndexForDone(shown), n, r, 0f, swing, style.detailed)
        }
        canvas.restore()
    }

    /** [ring] as the ring between [outerPx] and [innerPx] about the centre (a disc when [innerPx] is 0). */
    private fun ringPath(outerPx: Float, innerPx: Float) {
        ring.rewind()
        ring.fillType = Path.FillType.EVEN_ODD // rewind() resets it
        ring.addCircle(cx, cy, outerPx, Path.Direction.CW)
        if (innerPx > 0f) ring.addCircle(cx, cy, innerPx, Path.Direction.CW)
    }

    // Each coloured ring lighter at its inner edge and darker at its outer one, under a soft light
    // from the upper left. Drawn into [ring], the coloured part of the target.
    private fun drawRingShading(canvas: Canvas, shown: Int, r: Float, innerEdge: Float) {
        if (bevel == null || shown != bevelShown || r != bevelR || rings.size != bevelN) {
            val stops = ArrayList<Float>()
            val tints = ArrayList<Int>()
            stops += 0f; tints += 0
            stops += innerEdge; tints += 0
            for (i in shown - 1 downTo 0) {
                stops += rings[i].first; tints += 0x1FFFFFFF
                stops += rings[i].second; tints += 0x38140020
            }
            bevel = RadialGradient(cx, cy, r, tints.toIntArray(), stops.toFloatArray(), Shader.TileMode.CLAMP)
            highlight = RadialGradient(
                cx - 0.35f * r, cy - 0.4f * r, 1.1f * r,
                intArrayOf(0x2EFFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP,
            )
            bevelShown = shown
            bevelR = r
            bevelN = rings.size
        }
        fill.shader = bevel
        canvas.drawPath(ring, fill)
        fill.shader = highlight
        canvas.drawPath(ring, fill)
        fill.shader = null
    }

    /**
     * An arrow with its tip in ring [index] of [n], coming in from the upper right; [offset] (in radii) moves it
     * back out along its own line and [swing] turns it about its tip. The shaft is shortened to stay in [box].
     */
    private fun drawArrow(canvas: Canvas, box: RectF, index: Int, n: Int, r: Float, offset: Float, swing: Float, detailed: Boolean) {
        val angle = TargetGeometry.tipAngle(index, n)
        val (ux, uy) = TargetGeometry.arrowTip(index, n, angle)
        val tipX = cx + ux * r
        val tipY = cy + uy * r
        val shaftW = if (detailed) max(2f, r * 0.03f) else max(1f, r * 0.055f)
        val wing = shaftW * if (detailed) 2.6f else 2.4f
        val room = TargetGeometry.reach(tipX, tipY, angle, box.left, box.top, box.right, box.bottom) - wing - 1f
        val len = min(TargetGeometry.SHAFT * r, room).coerceAtLeast(shaftW * 6f)
        val head = shaftW * 3f
        val feather = len * if (detailed) 0.24f else 0.3f
        val edge = max(0.75f, shaftW * 0.3f)

        canvas.save()
        canvas.translate(tipX, tipY)
        canvas.rotate(-Math.toDegrees((angle + swing).toDouble()).toFloat())
        canvas.translate(offset * r, 0f)
        fill.shader = null
        stroke.shader = null
        if (offset == 0f) {
            fill.color = 0x66000000 // where it went in
            canvas.drawCircle(0f, 0f, shaftW * 1.3f, fill)
        }
        // A dark edge keeps the light shaft visible on a light ring.
        stroke.color = 0x73000000
        stroke.strokeWidth = shaftW + edge * 2f
        canvas.drawLine(head * 0.7f, 0f, len, 0f, stroke)
        stroke.color = SHAFT
        stroke.strokeWidth = shaftW
        canvas.drawLine(head * 0.7f, 0f, len, 0f, stroke)

        arrow.rewind()
        arrow.moveTo(0f, 0f)
        arrow.lineTo(head, -shaftW * 1.25f)
        arrow.lineTo(head, shaftW * 1.25f)
        arrow.close()
        fill.color = HEAD
        canvas.drawPath(arrow, fill)

        if (detailed) {
            fill.color = FLETCH
            for (side in intArrayOf(-1, 1)) {
                arrow.rewind()
                arrow.moveTo(len - feather, 0f)
                arrow.lineTo(len - feather * 0.4f, side * wing)
                arrow.lineTo(len + feather * 0.04f, side * wing)
                arrow.lineTo(len - feather * 0.06f, 0f)
                arrow.close()
                canvas.drawPath(arrow, fill)
            }
            stroke.color = FLETCH_DARK
            stroke.strokeWidth = shaftW * 1.2f
            canvas.drawLine(len - feather * 0.9f, 0f, len, 0f, stroke)
        } else {
            stroke.color = FLETCH
            stroke.strokeWidth = max(1f, shaftW * 0.9f)
            canvas.drawLine(len - feather, 0f, len, -wing, stroke)
            canvas.drawLine(len - feather, 0f, len, wing, stroke)
        }
        canvas.restore()
    }

    // Warm light behind the shape: an elliptical radial gradient fitted to the shape's bounds.
    private fun drawHalo(canvas: Canvas, box: RectF, glow: Float) {
        val blur = HALO_BLUR * box.height() * glow
        val rx = unitW * scale / 2f + blur
        val ry = unitH * scale / 2f + blur
        val edge = (unitH * scale / 2f) / ry
        val a = (0.55f * glow * 255).toInt()
        // The shader depends only on the alpha and the edge stop, both functions of glow for this box.
        if (haloShader == null || glow != haloKey) {
            haloShader = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(HALO or (a shl 24), HALO or ((a * 0.6f).toInt() shl 24), HALO),
                floatArrayOf(0f, edge, 1f),
                Shader.TileMode.CLAMP,
            )
            haloKey = glow
        }
        fill.shader = haloShader
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(rx, ry)
        canvas.drawCircle(0f, 0f, 1f, fill)
        canvas.restore()
        fill.shader = null
    }

    // When full, light rises through the shape from the face.
    private fun drawInnerLight(canvas: Canvas, glow: Float) {
        val a = (0.55f * glow * 255).toInt()
        if (inner == null || glow != innerKey) {
            inner = RadialGradient(
                px(0.6f), py(0.4f), 0.56f * unitH * scale,
                intArrayOf(INNER_LIGHT or (a shl 24), INNER_LIGHT),
                null,
                Shader.TileMode.CLAMP,
            )
            innerKey = glow
        }
        fill.shader = inner
        canvas.drawPaint(fill)
        fill.shader = null
    }

    // A stream of the new colour falling from the top of the box to the surface.
    private fun drawPour(canvas: Canvas, box: RectF, pour: Pour, surfaceY: Float, shapeH: Float) {
        val p = pour.progress.coerceIn(0f, 1f)
        val surf = py(surfaceY)
        val span = surf - box.top
        if (span <= 0f) return
        val head = min(1f, p / 0.3f)
        val tail = max(0f, (p - 0.6f) / 0.4f)
        val c = pour.color and 0x00FFFFFF
        if (stream == null || box.top != streamTop || surf != streamBottom || pour.color != streamColor) {
            stream = LinearGradient(
                0f, box.top, 0f, surf,
                intArrayOf(c, pour.color, pour.color),
                floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP,
            )
            streamTop = box.top
            streamBottom = surf
            streamColor = pour.color
        }
        stroke.shader = stream
        stroke.alpha = 230
        stroke.strokeWidth = max(1.5f, shapeH * 0.0125f) * (1f - tail * 0.6f)
        val x = px(0.5f)
        canvas.drawLine(x, box.top + tail * span, x, box.top + head * span, stroke)
        stroke.shader = null
    }

    private companion object {
        const val HALO = 0xFFD9A8 // colour only; alpha added per draw
        const val INNER_LIGHT = 0xFFECC8
        const val FULL_OUTLINE = 0xE6FFD9A8.toInt() // #FFD9A8 at 0.9 alpha
        const val SHAFT = 0xFFE9E2D6.toInt()
        const val HEAD = 0xFFA39B90.toInt()
        const val FLETCH = 0xFFC9BCA6.toInt()
        const val FLETCH_DARK = 0xFFA8997F.toInt()
        const val HALO_BLUR = 0.12f // halo reach as a fraction of the box height
        // Main wave: one wavelength every 0.75 shape widths. The second is 0.4 as tall, shorter, and
        // runs the other way 1.9 times as fast, so the surface never looks like a single sine.
        const val MAIN_K = (2 * Math.PI / 0.75).toFloat()
        const val SECOND_K = (2 * Math.PI / 0.43).toFloat()
        const val SECOND_AMP = 0.4f
        const val SECOND_SPEED = 1.9f
        // Layer edges below the surface: 0.6, 0.35, 0.2, ... of the surface wave, each a little behind.
        const val LAYER_WAVE = 0.6f
        const val LAYER_FADE = 0.58f
        const val LAYER_SHIFT = 0.7f
        const val WAVE_STEP_PX = 5f
        const val BRIM_CALM = 0.08f // fill fraction below the brim where the wave starts to calm
    }
}

/** A still image of [fill] (empty when null), lit when the day is full. */
fun VesselPainter.bitmap(widthPx: Int, heightPx: Int, fill: DayFill?, style: VesselStyle): Bitmap {
    val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val frame = VesselFrame(level = fill?.fraction ?: 0f, glow = if (fill?.isFull == true) 1f else 0f)
    draw(
        Canvas(bmp),
        RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat()),
        fill?.colors.orEmpty(),
        fill?.active ?: 0,
        frame,
        style,
    )
    return bmp
}

private fun List<PathCmd>.toPath(): Path = Path().also { p ->
    for (c in this) when (c) {
        is PathCmd.Move -> p.moveTo(c.x, c.y)
        is PathCmd.Line -> p.lineTo(c.x, c.y)
        is PathCmd.Cubic -> p.cubicTo(c.x1, c.y1, c.x2, c.y2, c.x, c.y)
        PathCmd.Close -> p.close()
    }
}
