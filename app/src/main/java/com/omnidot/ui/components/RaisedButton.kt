package com.omnidot.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnidot.ui.theme.OmniDotTheme
import com.omnidot.ui.theme.Primary
import com.omnidot.ui.theme.PrimaryEdge
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add

private val ButtonShape = RoundedCornerShape(16.dp)
private val ButtonEdge = 4.dp
private val OnBrightFace = Color(0xFF05241F)

/** Dark text on the bright teal face holds contrast in both themes. */
@Composable
fun RaisedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Primary,
    edgeColor: Color = PrimaryEdge,
    content: @Composable RowScope.() -> Unit,
) {
    val alpha = if (enabled) 1f else 0.4f
    val bg = MaterialTheme.colorScheme.background
    // Opaque blend: a translucent face would let the edge show through.
    RaisedSurface(
        faceColor = if (enabled) color else lerp(color, bg, 0.6f),
        edgeColor = if (enabled) edgeColor else lerp(edgeColor, bg, 0.6f),
        shape = ButtonShape,
        cornerRadius = 16.dp,
        edge = ButtonEdge,
        modifier = modifier,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick,
    ) {
        CompositionLocalProvider(LocalContentColor provides OnBrightFace) {
            ButtonRow(content)
        }
    }
}

@Composable
fun RaisedOutlineButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val alpha = if (enabled) 1f else 0.4f
    val outline = MaterialTheme.colorScheme.outline
    val stroke = if (enabled) outline else lerp(outline, MaterialTheme.colorScheme.background, 0.6f)
    RaisedSurface(
        faceColor = MaterialTheme.colorScheme.surface,
        edgeColor = stroke,
        shape = ButtonShape,
        cornerRadius = 16.dp,
        edge = ButtonEdge,
        modifier = modifier,
        border = stroke,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick,
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary.copy(alpha = alpha)) {
            ButtonRow(content)
        }
    }
}

@Composable
private fun ButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.defaultMinSize(minHeight = 48.dp).padding(PaddingValues(horizontal = 20.dp, vertical = 8.dp)),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Round raised button; replaces the FAB. */
@Composable
fun RaisedIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
) {
    RaisedSurface(
        faceColor = Primary,
        edgeColor = PrimaryEdge,
        shape = CircleShape,
        cornerRadius = size / 2,
        edge = ButtonEdge,
        modifier = modifier,
        role = Role.Button,
        onClick = onClick,
    ) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, tint = OnBrightFace)
        }
    }
}

@Composable
private fun ButtonPreviewContent() {
    androidx.compose.foundation.layout.Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RaisedButton(onClick = {}) { Text("Check in") }
        RaisedButton(onClick = {}, enabled = false) { Text("Disabled") }
        RaisedOutlineButton(onClick = {}) { Text("Cancel") }
        RaisedIconButton(onClick = {}, icon = Icons.Rounded.Add, contentDescription = "Add")
    }
}

@Preview(name = "dark", backgroundColor = 0xFF10151A, showBackground = true)
@Composable
private fun ButtonDarkPreview() = OmniDotTheme(darkTheme = true) { ButtonPreviewContent() }

@Preview(name = "light", showBackground = true)
@Composable
private fun ButtonLightPreview() = OmniDotTheme(darkTheme = false) { ButtonPreviewContent() }
