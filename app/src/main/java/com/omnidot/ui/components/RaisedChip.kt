package com.omnidot.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.omnidot.ui.theme.OmniDotTheme

/** Fully round choice chip; replaces segmented buttons. */
@Composable
fun RaisedChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier, fontFamily: FontFamily? = null, leading: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val stroke = if (selected) colors.primary else colors.outline
    RaisedSurface(
        faceColor = if (selected) colors.secondaryContainer else colors.surface,
        edgeColor = stroke,
        shape = CircleShape,
        cornerRadius = 24.dp,
        edge = 2.dp,
        modifier = modifier,
        semantics = { this.selected = selected },
        border = stroke,
        role = Role.RadioButton,
        onClick = onClick,
    ) {
        Row(
            Modifier.defaultMinSize(minHeight = 48.dp).padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                fontFamily = fontFamily,
                color = if (selected) colors.onSecondaryContainer else colors.onSurface,
            )
        }
    }
}

@Composable
private fun ChipPreviewContent() {
    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        RaisedChip(selected = true, onClick = {}, label = "Small")
        RaisedChip(selected = false, onClick = {}, label = "Medium")
    }
}

@Preview(name = "dark", backgroundColor = 0xFF10151A, showBackground = true)
@Composable
private fun ChipDarkPreview() = OmniDotTheme(darkTheme = true) { ChipPreviewContent() }

@Preview(name = "light", showBackground = true)
@Composable
private fun ChipLightPreview() = OmniDotTheme(darkTheme = false) { ChipPreviewContent() }
