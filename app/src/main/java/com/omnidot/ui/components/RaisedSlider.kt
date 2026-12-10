package com.omnidot.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omnidot.ui.theme.PrimaryEdge

/**
 * Chunky slider: label and value above a 12dp rounded track with a raised thumb. Drawn by hand rather than with the M3
 * Slider, which sets its value on press and so jumps when a vertical scroll swipe starts on it. Here a drag only
 * claims the gesture after horizontal touch slop, so vertical swipes scroll the parent and leave the value alone.
 */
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
    val span = valueRange.endInclusive - valueRange.start
    val fraction = if (span <= 0f) 0f else ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val latestValue by rememberUpdatedState(value)
    val latestChange by rememberUpdatedState(onValueChange)
    val latestFinished by rememberUpdatedState(onValueChangeFinished)
    var widthPx by remember { mutableIntStateOf(0) }
    val thumbPx = with(LocalDensity.current) { 28.dp.toPx() }
    val travel = (widthPx - thumbPx).coerceAtLeast(1f)

    fun set(v: Float) = latestChange(v.coerceIn(valueRange.start, valueRange.endInclusive))

    val dragState = rememberDraggableState { delta -> set(latestValue + delta / travel * span) }

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(valueText(value), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = colors.primary)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { widthPx = it.width }
                .semantics {
                    contentDescription = label
                    stateDescription = valueText(value)
                    progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(valueRange.start, valueRange.endInclusive), valueRange)
                    setProgress { target ->
                        set(target)
                        latestFinished?.invoke()
                        true
                    }
                }
                .pointerInput(valueRange, travel) {
                    detectTapGestures { offset ->
                        set(valueRange.start + ((offset.x - thumbPx / 2f) / travel).coerceIn(0f, 1f) * span)
                        latestFinished?.invoke()
                    }
                }
                .draggable(
                    state = dragState,
                    orientation = Orientation.Horizontal,
                    onDragStopped = { latestFinished?.invoke() },
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier.fillMaxWidth().height(12.dp).background(colors.outline, CircleShape).drawBehind {
                    val fill = thumbPx / 2f + travel * fraction
                    drawRoundRect(colors.primary, size = Size(fill, size.height), cornerRadius = CornerRadius(size.height / 2f))
                },
            )
            Box(
                Modifier.offset { IntOffset((travel * fraction).toInt(), 0) }.size(28.dp).drawBehind {
                    val r = size.minDimension / 2f
                    drawCircle(PrimaryEdge, radius = r)
                    drawCircle(colors.primary, radius = r - 1.5.dp.toPx(), center = center.copy(y = center.y - 1.5.dp.toPx()))
                },
            )
        }
    }
}
