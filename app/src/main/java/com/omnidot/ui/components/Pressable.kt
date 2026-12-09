package com.omnidot.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Moves the face down by [edge] while pressed. The animated value is read only inside
 * the offset lambda, so a press never recomposes.
 */
fun Modifier.pressDown(interactionSource: MutableInteractionSource, edge: Dp = 4.dp): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val progress = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "pressDown",
    )
    offset { IntOffset(0, (progress.value * edge.roundToPx()).roundToInt()) }
}

/**
 * Shared raised surface: an edge drawn [edge] below the face, with the edge included in
 * the measured height so pressing never shifts neighbours. [cornerRadius] is given in dp
 * so the edge can be drawn without knowing the Shape's size.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RaisedSurface(
    faceColor: Color,
    edgeColor: Color,
    shape: Shape,
    cornerRadius: Dp,
    edge: Dp,
    modifier: Modifier = Modifier,
    border: Color? = null,
    enabled: Boolean = true,
    role: Role? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
    semantics: (SemanticsPropertyReceiver.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val clickable = onClick != null || onLongClick != null
    val edgePx = with(androidx.compose.ui.platform.LocalDensity.current) { edge.toPx() }
    val radiusPx = with(androidx.compose.ui.platform.LocalDensity.current) { cornerRadius.toPx() }
    Box(
        modifier
            .drawBehind {
                drawRoundRect(
                    color = edgeColor,
                    topLeft = Offset(0f, edgePx),
                    size = Size(size.width, size.height - edgePx),
                    cornerRadius = CornerRadius(radiusPx),
                )
            }
            .padding(bottom = edge),
        propagateMinConstraints = true,
    ) {
        var face = Modifier
            .let { if (clickable && enabled) it.pressDown(source, edge) else it }
            .clip(shape)
            .background(faceColor, shape)
        if (border != null) face = face.border(2.dp, border, shape)
        if (clickable) {
            face = face.combinedClickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = role,
                onClickLabel = onClickLabel,
                onLongClickLabel = onLongClickLabel,
                onClick = onClick ?: {},
                onLongClick = onLongClick,
            )
            if (semantics != null) face = face.semantics(properties = semantics)
        }
        Box(face, propagateMinConstraints = true) { content() }
    }
}
