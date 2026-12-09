package com.omnidot.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val MaxParticles = 60

/** Fixed per-particle jitter, speed and size, so a burst allocates nothing per frame and looks the same each time. */
private object ParticleTable {
    val jitter = FloatArray(MaxParticles)
    val speed = FloatArray(MaxParticles)
    val size = FloatArray(MaxParticles)

    init {
        val random = Random(20261209)
        for (i in 0 until MaxParticles) {
            jitter[i] = random.nextFloat() * 0.6f - 0.3f
            speed[i] = 0.55f + random.nextFloat() * 0.45f
            size[i] = 0.6f + random.nextFloat() * 0.4f
        }
    }
}

/** Drives one [ParticleBurstLayer]. A new [fire] while a burst runs restarts it from the new origin. */
@Stable
class BurstState internal constructor(private val scope: CoroutineScope) {
    internal val progress = Animatable(0f)
    internal var running by mutableStateOf(false)
        private set
    internal var origin = Offset.Zero
        private set
    internal var colors: List<Color> = emptyList()
        private set
    internal var count = 0
        private set
    private var generation = 0

    /** [origin] is in the layer's own coordinates; [count] is capped at 60. */
    fun fire(origin: Offset, colors: List<Color>, count: Int) {
        if (colors.isEmpty() || count <= 0) return
        this.origin = origin
        this.colors = colors
        this.count = count.coerceAtMost(MaxParticles)
        val run = ++generation
        running = true
        scope.launch {
            try {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(if (count > 16) 900 else 650, easing = LinearEasing))
            } finally {
                // A restarted burst cancels this one; only the latest run may take the layer down.
                if (run == generation) running = false
            }
        }
    }
}

@Composable
fun rememberBurstState(): BurstState {
    val scope = rememberCoroutineScope()
    return remember(scope) { BurstState(scope) }
}

/** Draws [state]'s burst. In the tree only while a burst runs; progress is read in the draw phase only. */
@Composable
fun ParticleBurstLayer(state: BurstState, modifier: Modifier) {
    if (!state.running) return
    Canvas(modifier) {
        val t = state.progress.value
        val big = state.count > 16
        val reach = (if (big) 320f else 64f) * density
        val gravity = (if (big) 360f else 40f) * density
        val baseRadius = (if (big) 5f else 4f) * density
        val alpha = if (t < 0.7f) 1f else (1f - t) / 0.3f
        val travel = 1f - (1f - t) * (1f - t) // ease-out
        val colors = state.colors
        val n = state.count
        for (i in 0 until n) {
            // Big bursts start at the top edge, so they fan across the downward half-plane only.
            val sweep = if (big) PI.toFloat() else 2f * PI.toFloat()
            val angle = ((i + ParticleTable.jitter[i]) / n) * sweep
            val distance = reach * ParticleTable.speed[i] * travel
            val x = state.origin.x + cos(angle) * distance
            val y = state.origin.y + sin(angle) * distance + gravity * t * t
            val r = baseRadius * ParticleTable.size[i] * (1f - 0.4f * t)
            val color = colors[i % colors.size]
            if (i / 2 % 2 == 0) {
                drawCircle(color, radius = r, center = Offset(x, y), alpha = alpha)
            } else {
                drawRect(color, topLeft = Offset(x - r, y - r), size = Size(2 * r, 2 * r), alpha = alpha)
            }
        }
    }
}
