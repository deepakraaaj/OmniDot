package com.omnidot.ui.goals

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.omnidot.ui.components.rememberReducedMotion
import com.omnidot.ui.theme.OmniDotTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private val Ink = Color(0xFF10151A)

/**
 * A 40dp tick circle inside a 48dp touch target. Ticking it pops 0.8 -> 1.15 -> 1 and draws the tick in;
 * unticking (or reduced motion) changes state at once.
 */
@Composable
fun CheckBubble(done: Boolean, color: Color, onClick: () -> Unit, contentDescription: String, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val scale = remember { Animatable(1f) }
    val tick = remember { Animatable(if (done) 1f else 0f) }
    // The value the effect last handled, so the first composition (and recycling in a list) doesn't animate.
    var handled by remember { mutableStateOf(done) }
    LaunchedEffect(done) {
        if (done == handled) return@LaunchedEffect
        handled = done
        if (!done || reduced) {
            scale.snapTo(1f)
            tick.snapTo(if (done) 1f else 0f)
            return@LaunchedEffect
        }
        coroutineScope {
            launch { tick.snapTo(0f); tick.animateTo(1f, tween(220)) }
            scale.snapTo(0.8f)
            scale.animateTo(1.15f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
            scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
        }
    }
    val tickColor = if (color.luminance() > 0.18f) Ink else Color.White
    Box(
        modifier
            .size(48.dp)
            .toggleable(
                value = done,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 24.dp),
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
                .drawWithCache {
                    val ring = 2.dp.toPx()
                    val ringStroke = Stroke(ring)
                    val tickStroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val full = Path().apply {
                        moveTo(size.width * 0.28f, size.height * 0.52f)
                        lineTo(size.width * 0.44f, size.height * 0.67f)
                        lineTo(size.width * 0.72f, size.height * 0.36f)
                    }
                    val measure = PathMeasure().apply { setPath(full, false) }
                    val length = measure.length
                    val partial = Path()
                    onDrawBehind {
                        if (!done) {
                            drawCircle(color, radius = (size.minDimension - ring) / 2f, style = ringStroke)
                            return@onDrawBehind
                        }
                        drawCircle(color)
                        partial.rewind()
                        measure.getSegment(0f, length * tick.value, partial, true)
                        drawPath(partial, tickColor, style = tickStroke)
                    }
                },
        )
    }
}

@Composable
private fun CheckBubblePreviewContent() {
    Row(Modifier.padding(16.dp)) {
        CheckBubble(done = false, color = Color(0xFF6ED48A), onClick = {}, contentDescription = "Read")
        CheckBubble(done = true, color = Color(0xFF5FA8F0), onClick = {}, contentDescription = "Walk")
    }
}

@Preview(name = "dark", backgroundColor = 0xFF10151A, showBackground = true)
@Composable
private fun CheckBubbleDarkPreview() = OmniDotTheme(darkTheme = true) { CheckBubblePreviewContent() }

@Preview(name = "light", showBackground = true)
@Composable
private fun CheckBubbleLightPreview() = OmniDotTheme(darkTheme = false) { CheckBubblePreviewContent() }
