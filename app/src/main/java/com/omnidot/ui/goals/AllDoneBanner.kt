package com.omnidot.ui.goals

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.omnidot.ui.components.Flame
import com.omnidot.ui.components.RaisedCard
import com.omnidot.ui.theme.OmniDotTheme
import com.omnidot.ui.theme.extras
import kotlinx.coroutines.delay

/** Slides in from the top when a day is finished; tap or wait 4s to dismiss. */
@Composable
fun AllDoneBanner(text: String, streak: Int, visible: Boolean, onDismiss: () -> Unit) {
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(visible, text) {
        if (visible) {
            delay(4_000)
            dismiss()
        }
    }
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
    ) {
        RaisedCard(
            Modifier.fillMaxWidth().padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            onClick = onDismiss,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Flame, contentDescription = null, tint = MaterialTheme.extras.flame, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    if (streak > 0) "$text · $streak-day streak" else text,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Preview(name = "dark", backgroundColor = 0xFF10151A, showBackground = true)
@Composable
private fun AllDoneBannerDarkPreview() = OmniDotTheme(darkTheme = true) {
    AllDoneBanner("All done today", streak = 12, visible = true, onDismiss = {})
}

@Preview(name = "light", showBackground = true)
@Composable
private fun AllDoneBannerLightPreview() = OmniDotTheme(darkTheme = false) {
    AllDoneBanner("Yesterday's all done", streak = 3, visible = true, onDismiss = {})
}
