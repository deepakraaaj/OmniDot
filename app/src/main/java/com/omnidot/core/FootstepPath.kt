package com.omnidot.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * The lock screen walk for the Footsteps shape: one print per day along a gentle S-curve, oldest at the
 * top, today at the bottom. Prints are spaced evenly along the curve, alternate left and right of it,
 * and point the way the curve goes. Pure geometry, so it can be tested on the JVM.
 */
object FootstepPath {
    /**
     * One print. The box it is drawn in is [size] tall and [size] × [boxAspect] wide, centred on ([cx], [cy]),
     * rotated by [angleDeg] (clockwise, 0 = toes up) and flipped horizontally when [mirrored] (a left foot).
     */
    data class Print(
        val cx: Float,
        val cy: Float,
        val angleDeg: Float,
        val mirrored: Boolean,
        val size: Float,
        val isToday: Boolean,
    ) {
        /** Width / height of the box: narrow for past prints, square for today so the halo has room. */
        val boxAspect: Float get() = if (isToday) 1f else PAST_ASPECT

        /** Radius around the centre that holds everything drawn for the print, at any rotation (today draws nothing in its box corners). */
        val reach: Float get() = size * hypot(0.5f, boxAspect / 2f).coerceAtMost(0.55f)
    }

    /** Share of the screen height kept free under the walk for today's two lines of copy. */
    const val COPY_ROOM = 0.075f

    /** The strip under the goals grid where today's vessel goes, as a share of the screen height. */
    const val UNDER_GRID = 0.08f
    private const val PAST_ASPECT = 0.4f // the footprint is about 0.35 as wide as it is tall
    private const val TODAY_SCALE = 1.9f // today is detailed: its halo margin leaves the foot ~1.45x a past one
    private const val TODAY_STEP = 1.35f // the stride into today is a little longer, for its larger print
    private const val STRIDE = 1.5f // print size over the distance between prints along the curve
    private const val SIDE = 0.24f // sideways offset from the curve, as a share of the print size
    private const val MAX_SIZE = 0.11f // largest past print, as a share of the screen width
    private const val CYCLES = 0.8f
    private const val PHASE = 0.4f
    private const val MAX_TURN_DEG = 50f // steepest the walk leans from straight up
    private const val SAMPLES = 600

    /** Index 0 is the oldest day (top); the last is today (bottom). */
    fun layout(width: Int, height: Int, count: Int, verticalOffset: Float, matrixScale: Float, wordsBlock: Float = 0f): List<Print> {
        if (count <= 0) return emptyList()
        val w = width.toFloat()
        val h = height.toFloat()
        val (bandTop, bandBottom) = band(width, height, verticalOffset, matrixScale, wordsBlock)
        val margin = w * 0.075f
        val maxSize = w * MAX_SIZE * matrixScale.coerceAtMost(1f)

        // Print size depends on the curve's length, which depends on the room the prints leave: settle it.
        var size = maxSize
        var curve = Curve(0f, 0f, 0f, 0f, 0f)
        repeat(6) {
            val today = size * TODAY_SCALE
            val y0 = bandBottom - today * 0.55f - today * SIDE
            val y1 = bandTop + today * 0.55f + today * SIDE
            val span = max(1f, y0 - y1)
            val maxAmp = w / 2f - margin - today * 0.55f - today * SIDE
            val amp = minOf(w * 0.26f, maxAmp, span * tan(Math.toRadians(MAX_TURN_DEG.toDouble())).toFloat() / (2f * PI.toFloat() * CYCLES))
            curve = Curve(w / 2f, max(0f, amp), y0, y1, span)
            size = if (count == 1) maxSize else min(maxSize, STRIDE * curve.length / (count - 2 + TODAY_STEP))
        }

        val step = if (count == 1) 0f else curve.length / (count - 2 + TODAY_STEP)
        return List(count) { i ->
            val isToday = i == count - 1
            val t = curve.tAt(if (isToday) 0f else curve.length - i * step)
            val theta = curve.angle(t)
            val mirrored = (count - 1 - i) % 2 == 1
            val printSize = if (isToday) size * TODAY_SCALE else size
            val side = printSize * SIDE * if (mirrored) -1f else 1f
            Print(
                cx = curve.x(t) + side * cos(theta),
                cy = curve.y(t) + side * sin(theta),
                angleDeg = Math.toDegrees(theta.toDouble()).toFloat(),
                mirrored = mirrored,
                size = printSize,
                isToday = isToday,
            )
        }
    }

    /**
     * The vertical band the walk may use, with the room for copy below it already taken off. It starts where
     * the goals grid does (clear of the lock screen clock) and also takes the strip under the grid that the
     * grid gives to today's vessel; the copy below it stays centred, between the lock shortcuts. The scale grows or shrinks the walk about the band's middle; growing may run down to the
     * gesture area floor, never up into the clock. A [wordsBlock] above 0 raises that floor to end above it.
     */
    fun band(width: Int, height: Int, verticalOffset: Float, matrixScale: Float, wordsBlock: Float = 0f): Pair<Float, Float> {
        val h = height.toFloat()
        // Same safe region as AdaptiveMatrixEngine.gridGeometry, plus the strip under the grid.
        val aspectRatio = h / width
        val topFraction = when {
            aspectRatio >= 2.15f -> .42f
            aspectRatio >= 1.95f -> .40f
            else -> .38f
        }
        val bottomFraction = if (aspectRatio >= 2.15f) .18f else .16f
        val floor = h * ((if (wordsBlock > 0f) WordsBlock.SAFE_BOTTOM - wordsBlock else .96f) - COPY_ROOM)
        val top = h * (topFraction + verticalOffset).coerceIn(.18f, .62f)
        val bottom = min(h * (1f - bottomFraction + UNDER_GRID + verticalOffset) - h * COPY_ROOM, floor)
        val mid = (top + bottom) / 2f
        val half = (bottom - top) / 2f * matrixScale
        return max(top, mid - half) to min(floor, mid + half)
    }

    /** x = [cx] + [amp]·sin(2π·CYCLES·t + PHASE), y from [y0] (t = 0, bottom) to [y1] (t = 1, top). */
    private class Curve(val cx: Float, val amp: Float, val y0: Float, val y1: Float, val span: Float) {
        private val arc = FloatArray(SAMPLES + 1)

        init {
            for (i in 1..SAMPLES) {
                val a = (i - 1) / SAMPLES.toFloat()
                val b = i / SAMPLES.toFloat()
                arc[i] = arc[i - 1] + hypot(x(b) - x(a), y(b) - y(a))
            }
        }

        val length: Float get() = arc[SAMPLES]

        fun x(t: Float) = cx + amp * sin(2f * PI.toFloat() * CYCLES * t + PHASE)
        fun y(t: Float) = y0 + (y1 - y0) * t

        /** Lean from straight up, in radians, clockwise positive (to the right as the walk climbs). */
        fun angle(t: Float): Float {
            val dx = amp * 2f * PI.toFloat() * CYCLES * cos(2f * PI.toFloat() * CYCLES * t + PHASE)
            return atan2(dx, span)
        }

        /** The curve parameter at arc length [d] from the bottom. */
        fun tAt(d: Float): Float {
            if (d <= 0f) return 0f
            if (d >= length) return 1f
            var lo = 0
            var hi = SAMPLES
            while (hi - lo > 1) {
                val mid = (lo + hi) / 2
                if (arc[mid] < d) lo = mid else hi = mid
            }
            val f = (d - arc[lo]) / (arc[hi] - arc[lo])
            return (lo + f) / SAMPLES
        }
    }
}
