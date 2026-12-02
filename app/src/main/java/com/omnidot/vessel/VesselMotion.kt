package com.omnidot.vessel

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private const val POUR_SECONDS = 0.8f
private const val RISE_DELAY = 0.25f

/** A colour stream falling into the vessel; [progress] runs 0..1 over the pour. */
data class Pour(val color: Int, val progress: Float) {
    /** True once the stream has reached the surface and the level has started to rise. */
    val landed: Boolean get() = progress >= RISE_DELAY / POUR_SECONDS

    /** 0..1 through the fall, reaching 1 as it lands. */
    val fall: Float get() = (progress * POUR_SECONDS / RISE_DELAY).coerceIn(0f, 1f)

    /** Seconds since the pour landed; 0 before. */
    val sinceLanding: Float get() = (progress * POUR_SECONDS - RISE_DELAY).coerceAtLeast(0f)
}

/** A rising bubble, in unit-box coordinates. */
data class Bubble(val x: Float, val y: Float, val r: Float)

/** One frame of the vessel: [level] is the fill fraction by area, [waveAmp] a fraction of the box height, [tilt] the surface angle (see [Slosh]). */
data class VesselFrame(
    val level: Float,
    val wavePhase: Float = 0f,
    val waveAmp: Float = 0f,
    val glow: Float = 0f,
    val pour: Pour? = null,
    val bubbles: List<Bubble> = emptyList(),
    val tilt: Float = 0f,
)

/** Animation state for one vessel. Pure Kotlin so it can be unit-tested. */
class VesselMotion(var level: Float, private val random: Random = Random.Default) {
    private var target = level
    private var phase = 0f
    private var splash = 0f // wave amplitude above rest
    private var glow = 0f
    private var pourColor: Int? = null
    private var pourTime = 0f
    private var bubbleCredit = 0f
    private val bubbles = ArrayList<MovingBubble>()

    private class MovingBubble(var x: Float, var y: Float, val r: Float, val speed: Float)

    /** Moves toward [fraction]; a non-null [pouring] colour pours in first and the level rises after it lands. */
    fun target(fraction: Float, pouring: Int?) {
        target = fraction.coerceIn(0f, 1f)
        pourColor = pouring
        pourTime = 0f
    }

    /** [slosh], when given, tilts the surface and its energy adds waves and bubbles. */
    fun step(dtSeconds: Float, reducedMotion: Boolean, slosh: Slosh? = null): VesselFrame {
        if (reducedMotion) {
            level = target
            pourColor = null
            splash = 0f
            glow = if (isFull()) 1f else 0f
            bubbles.clear()
            return VesselFrame(level, phase, 0f, glow)
        }
        val dt = dtSeconds.coerceAtLeast(0f)
        phase += dt * WAVE_SPEED
        splash *= 0.5f.pow(dt / WAVE_HALF_LIFE)

        var pour: Pour? = null
        pourColor?.let { color ->
            val before = pourTime
            pourTime += dt
            if (before < RISE_DELAY && pourTime >= RISE_DELAY) splash = SPLASH_AMP - REST_AMP
            if (pourTime >= POUR_SECONDS) pourColor = null else pour = Pour(color, pourTime / POUR_SECONDS)
        }
        val shake = (slosh?.energy ?: 0f) * (SHAKE_AMP - REST_AMP)
        val rising = pourColor == null || pourTime >= RISE_DELAY
        if (rising) level += (target - level) * (1f - exp(-dt / LEVEL_TAU))

        val wantGlow = if (isFull()) 1f else 0f
        glow += (wantGlow - glow) * (1f - exp(-dt / GLOW_TAU))

        moveBubbles(dt, splash + shake)
        return VesselFrame(
            level = level,
            wavePhase = phase,
            waveAmp = REST_AMP + splash + shake,
            glow = glow,
            pour = pour,
            bubbles = bubbles.map { Bubble(it.x, it.y, it.r) },
            tilt = slosh?.tilt ?: 0f,
        )
    }

    private fun isFull() = target >= 1f && level > FULL_LEVEL

    /**
     * True when only the resting wave and the slow bubbles are moving: no pour, no splash left, the
     * level and glow settled. The view can then draw at a lower frame rate without anything looking different.
     */
    val isCalm: Boolean
        get() = pourColor == null && splash < CALM_SPLASH && abs(target - level) < CALM_LEVEL &&
            abs((if (isFull()) 1f else 0f) - glow) < CALM_GLOW

    // A few bubbles drift up through the liquid, more just after a splash. The painter hides
    // any above the surface, so they only need to leave once they pass the top of the box.
    private fun moveBubbles(dt: Float, excitement: Float) {
        for (b in bubbles) {
            b.y -= b.speed * dt
            b.x += sin(b.y * 19f) * 0.08f * dt
        }
        bubbles.removeAll { it.y < 0f }
        if (level <= 0.05f) return
        bubbleCredit += (3f + 30f * excitement / (SPLASH_AMP - REST_AMP)) * dt
        while (bubbleCredit >= 1f) {
            bubbleCredit -= 1f
            if (bubbles.size < MAX_BUBBLES) bubbles += MovingBubble(
                x = 0.25f + random.nextFloat() * 0.45f,
                y = 0.97f,
                r = 0.005f + random.nextFloat() * 0.012f,
                speed = 0.11f + random.nextFloat() * 0.28f,
            )
        }
    }

    private companion object {
        const val LEVEL_TAU = 0.35f
        const val GLOW_TAU = 0.4f
        // Wave heights as a fraction of the shape's height: always gently moving, taller after a
        // pour, tallest at a full shake. Splashes halve every 0.6 s, back to rest in about 2 s.
        const val REST_AMP = 0.03f
        const val SPLASH_AMP = 0.06f
        const val SHAKE_AMP = 0.08f
        const val WAVE_HALF_LIFE = 0.6f
        const val WAVE_SPEED = 1.2f // rad/s of the main wave
        const val FULL_LEVEL = 0.98f
        const val MAX_BUBBLES = 40
        const val CALM_SPLASH = 0.0005f
        const val CALM_LEVEL = 0.0005f
        const val CALM_GLOW = 0.002f
    }
}
