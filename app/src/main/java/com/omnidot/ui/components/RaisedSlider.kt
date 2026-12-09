package com.omnidot.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omnidot.ui.theme.PrimaryEdge

/** Chunky slider: label and value above a 12dp rounded track with a raised thumb. Standard M3 Slider underneath. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RaisedSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: (Float) -> String,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(valueText(value), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = colors.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            onValueChangeFinished = onValueChangeFinished,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label; stateDescription = valueText(value) },
            thumb = {
                Box(
                    Modifier.size(28.dp).drawBehind {
                        val r = size.minDimension / 2f
                        drawCircle(PrimaryEdge, radius = r)
                        drawCircle(colors.primary, radius = r - 1.5.dp.toPx(), center = center.copy(y = center.y - 1.5.dp.toPx()))
                    },
                )
            },
            track = { state ->
                val span = state.valueRange.endInclusive - state.valueRange.start
                Box(
                    Modifier.fillMaxWidth().height(12.dp).background(colors.outline, CircleShape).drawBehind {
                        val fraction = ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f)
                        drawRoundRect(colors.primary, size = Size(size.width * fraction, size.height), cornerRadius = CornerRadius(size.height / 2f))
                    },
                )
            },
        )
    }
}
