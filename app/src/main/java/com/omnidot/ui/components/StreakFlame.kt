package com.omnidot.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnidot.ui.theme.OmniDotTheme
import com.omnidot.ui.theme.extras

/**
 * Flame plus streak count. Grey at 0. The number rolls up on change; the flame bounces
 * 1 -> 1.25 -> 1 when [bounceKey] changes (skipped under reduced motion).
 */
@Composable
fun StreakFlame(count: Int, modifier: Modifier = Modifier, size: Dp = 40.dp, bounceKey: Any? = null) {
    val reduced = rememberReducedMotion()
    val scale = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(bounceKey) {
        if (first) { first = false; return@LaunchedEffect }
        if (reduced) return@LaunchedEffect
        scale.animateTo(1.25f)
        scale.animateTo(1f)
    }
    val tint = if (count == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.extras.flame
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = "Streak: $count" },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.Flame, null,
            modifier = Modifier.size(size).graphicsLayer { scaleX = scale.value; scaleY = scale.value },
            tint = tint,
        )
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                if (targetState > initialState) {
                    slideInVertically { it } togetherWith slideOutVertically { -it }
                } else {
                    slideInVertically { -it } togetherWith slideOutVertically { it }
                }.using(SizeTransform(clip = false))
            },
            label = "streakCount",
        ) { n ->
            Text(
                "$n",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = if (count == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun StreakPreviewContent() {
    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        StreakFlame(count = 0)
        StreakFlame(count = 12)
    }
}

@Preview(name = "dark", backgroundColor = 0xFF10151A, showBackground = true)
@Composable
private fun StreakDarkPreview() = OmniDotTheme(darkTheme = true) { StreakPreviewContent() }

@Preview(name = "light", showBackground = true)
@Composable
private fun StreakLightPreview() = OmniDotTheme(darkTheme = false) { StreakPreviewContent() }
