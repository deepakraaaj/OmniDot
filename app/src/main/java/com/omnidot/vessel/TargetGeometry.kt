package com.omnidot.vessel

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Geometry of the [VesselShape.TARGET] day: one ring per active goal, equal widths, and an arrow stuck
 * in the ring of the latest goal done. Lengths are in target radii, the centre is (0, 0) and y points down.
 */
object TargetGeometry {
    /** Arrow shaft length, from the tip to the far end of the fletching. */
    const val SHAFT = 1.24f
    /** How far out along its own line an arrow starts its flight. */
    const val FLIGHT = 1.6f
    /** Largest swing of a quivering arrow about its tip. */
    const val WOBBLE_MAX = (6 * PI / 180).toFloat()
    const val WOBBLE_HZ = 7f
    const val WOBBLE_TAU = 0.15f // the landing thud dies away in about 0.5 s

    // VesselMotion's REST_AMP, SHAKE_AMP and WAVE_SPEED; TargetGeometryTest keeps them in step.
    internal const val REST_WAVE = 0.03f
    internal const val SHAKE_WAVE = 0.08f
    internal const val WAVE_SPEED = 1.2f

    /** (inner, outer) radius of each of [n] rings, outermost first; the last is the bullseye, (0, 1/n). */
    fun ringBounds(n: Int): List<Pair<Float, Float>> =
        List(n) { i -> (n - i - 1) / n.toFloat() to (n - i) / n.toFloat() }

    /** The ring the arrow is in with [done] goals done (each done goal fills the next ring in); -1 for none. */
    fun ringIndexForDone(done: Int): Int = if (done <= 0) -1 else done - 1

    /** A steady angle (radians, counter-clockwise from 3 o'clock) for the arrow in [ringIndex] of [n], up and to the right. */
    fun tipAngle(ringIndex: Int, n: Int): Float {
        val step = (ringIndex * 5 + n * 3).mod(7) - 3 // -3..3, fixed per ring and count
        return ((42f + step * 1.5f) * PI / 180).toFloat()
    }

    /** The arrow's tip: on the middle radius of [ringIndex] of [n], at [angleRad]. */
    fun arrowTip(ringIndex: Int, n: Int, angleRad: Float): Pair<Float, Float> {
        val r = (n - ringIndex - 0.5f) / n
        return r * cos(angleRad) to -r * sin(angleRad)
    }

    /**
     * Distance from ([x], [y]) along the arrow's outward line at [angleRad] to the edge of the box
     * [left]..[right] × [top]..[bottom], in the same units as the box.
     */
    fun reach(x: Float, y: Float, angleRad: Float, left: Float, top: Float, right: Float, bottom: Float): Float {
        val dx = cos(angleRad)
        val dy = -sin(angleRad)
        var t = Float.MAX_VALUE
        if (dx > 1e-6f) t = min(t, (right - x) / dx) else if (dx < -1e-6f) t = min(t, (left - x) / dx)
        if (dy > 1e-6f) t = min(t, (bottom - y) / dy) else if (dy < -1e-6f) t = min(t, (top - y) / dy)
        return t.coerceAtLeast(0f)
    }

    /** How far the arrow still is from its tip position [fall] (0..1) through the flight: fast at the end. */
    fun flightOffset(fall: Float): Float {
        val f = fall.coerceIn(0f, 1f)
        return FLIGHT * (1f - f * f)
    }

    /** How strongly the newly hit ring lights up, [sinceLanding] seconds after the hit (null: no hit). */
    fun thud(sinceLanding: Float?): Float = if (sinceLanding == null) 0f else exp(-sinceLanding / WOBBLE_TAU)

    /**
     * The arrow's swing about its tip in radians: a damped thud just after it lands, and a quiver while
     * the phone is shaken ([waveAmp] above the resting wave). [wavePhase] is the frame's wave phase.
     */
    fun wobble(sinceLanding: Float?, waveAmp: Float, wavePhase: Float): Float {
        val hit = thud(sinceLanding)
        val landing = if (sinceLanding == null) 0f else sin(2f * PI.toFloat() * WOBBLE_HZ * sinceLanding)
        val energy = ((waveAmp - REST_WAVE) / (SHAKE_WAVE - REST_WAVE)).coerceIn(0f, 1f)
        val quiver = sin(2f * PI.toFloat() * WOBBLE_HZ * wavePhase / WAVE_SPEED)
        return WOBBLE_MAX * (hit * landing + (1f - hit) * energy * energy * quiver)
    }
}
