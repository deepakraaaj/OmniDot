package com.omnidot.vessel

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min

/** Liquid surface motion: [tilt] in radians, positive when the surface rises toward the right of the screen; [energy] 0..1 extra waves and bubbles. */
data class Slosh(val tilt: Float, val energy: Float)

/**
 * The liquid surface as a damped spring driven by the accelerometer. Pure Kotlin so it can be unit-tested.
 *
 * Sign: accelerometer axes are x right, y up the screen, and an upright phone reads +g on y. Rolled
 * clockwise by θ (right edge down) the reading is (−g·sinθ, g·cosθ), so θ = atan2(−ax, ay). Water stays
 * level in the world, which on the rolled screen is a line rising toward the right by θ: the surface
 * turns against the phone. So the resting tilt is atan2(−gx, gy).
 *
 * A shove to the right reads +x linear acceleration; the liquid lags and piles up on the left, so the
 * shake force on the spring is −x (negative tilt). At small angles a gain of 1 would make the gravity and
 * shake terms add up to −ω²·ax/g, the real surface's equilibrium; [SHAKE_GAIN] of 2 deliberately
 * exaggerates shakes past that so they read clearly on screen.
 */
class SloshModel {
    private var gx = 0f
    private var gy = 0f
    private var started = false
    private var tilt = 0f
    private var speed = 0f
    private var energy = 0f

    fun step(dt: Float, accelX: Float, accelY: Float, reducedMotion: Boolean): Slosh {
        if (reducedMotion) {
            tilt = 0f; speed = 0f; energy = 0f
            return Slosh(0f, 0f)
        }
        val t = dt.coerceAtLeast(0f)
        if (!started) {
            gx = accelX; gy = accelY; started = true
        }
        // Low-pass for gravity: alpha ≈ 0.1 per frame at 60 fps, independent of frame rate.
        val alpha = 1f - exp(-t / GRAVITY_TAU)
        gx += (accelX - gx) * alpha
        gy += (accelY - gy) * alpha
        val hx = accelX - gx
        val hy = accelY - gy

        // Mirror an upside-down phone to upright (continuous at gy = 0) and fade out when the phone
        // lies flat, where the in-plane gravity is too small to give a stable angle. Using |gy| is
        // deliberately not physical upside down (real water would fall to the top of the screen):
        // it keeps the surface tilting gently instead of flipping between ±25°.
        val planar = hypot(gx, gy)
        val weight = ((planar - FLAT_BELOW) / FLAT_FADE).coerceIn(0f, 1f)
        val rest = atan2(-gx, abs(gy)).coerceIn(-MAX_REST, MAX_REST) * weight
        val shove = -SHAKE_GAIN * hx / G

        // Semi-implicit Euler in sub-steps so a long frame stays stable.
        var left = t
        while (left > 0f) {
            val h = min(left, MAX_SUB_STEP)
            left -= h
            speed += (OMEGA * OMEGA * (rest + shove - tilt) - 2f * ZETA * OMEGA * speed) * h
            tilt += speed * h
            if (abs(tilt) > MAX_TILT) {
                tilt = tilt.coerceIn(-MAX_TILT, MAX_TILT)
                if (tilt * speed > 0f) speed = 0f
            }
        }

        val raw = (hypot(hx, hy) / ENERGY_FULL).coerceIn(0f, 1f)
        val tau = if (raw > energy) ENERGY_RISE else ENERGY_FALL
        energy += (raw - energy) * (1f - exp(-t / tau))
        return Slosh(tilt, energy)
    }

    /** True when the surface is not swinging and no shake is fading out: tilt alone needs no high frame rate. */
    val isCalm: Boolean get() = energy < CALM_ENERGY && abs(speed) < CALM_SPEED

    private companion object {
        const val G = 9.81f
        const val DEG = (Math.PI / 180).toFloat()
        const val GRAVITY_TAU = 0.15f
        const val FLAT_BELOW = 2f // m/s² of in-plane gravity below which the surface rests level
        const val FLAT_FADE = 2f
        const val MAX_REST = 25 * DEG
        const val MAX_TILT = 28 * DEG
        const val OMEGA = 6f
        // 0.15 rather than 0.12: at 0.12 the swing takes ~4.4 s to fall to 5%; 0.15 settles in ~3.5 s
        // and still swings back and forth three or four times.
        const val ZETA = 0.15f
        const val SHAKE_GAIN = 2f
        const val MAX_SUB_STEP = 1f / 120f
        const val ENERGY_FULL = 12f
        const val ENERGY_RISE = 0.05f
        const val ENERGY_FALL = 0.6f
        // Loose enough that a phone held in a hand (small tremor) still counts as calm.
        const val CALM_ENERGY = 0.05f
        const val CALM_SPEED = 0.15f // rad/s, about 9 degrees a second
    }
}

/**
 * The y of a liquid edge at [x] when the edge sits at [boundaryY] under [cx] and slopes by [slope]
 * (tan of the tilt, so callers work it out once per frame). Screen coordinates, y down.
 */
fun tiltedEdge(boundaryY: Float, x: Float, cx: Float, slope: Float): Float = boundaryY - slope * (x - cx)

/**
 * Accelerometer x/y in device axes turned into the screen's axes, for a display rotated by
 * [rotation] quarter turns (the values of android.view.Surface.ROTATION_0..270).
 */
fun remapAccel(rotation: Int, ax: Float, ay: Float): Pair<Float, Float> = when (rotation) {
    1 -> Pair(-ay, ax)
    2 -> Pair(-ax, -ay)
    3 -> Pair(ay, -ax)
    else -> Pair(ax, ay)
}
