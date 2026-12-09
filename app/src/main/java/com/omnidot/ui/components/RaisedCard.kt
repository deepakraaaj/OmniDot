package com.omnidot.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.omnidot.ui.theme.OmniDotTheme

private val CardShape = RoundedCornerShape(24.dp)

/** 2dp border, 3dp bottom edge; presses down only when clickable. */
@Composable
fun RaisedCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    role: Role? = null,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
    semantics: (SemanticsPropertyReceiver.() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val stroke = MaterialTheme.colorScheme.outline
    RaisedSurface(
        faceColor = MaterialTheme.colorScheme.surface,
        edgeColor = stroke,
        shape = CardShape,
        cornerRadius = 24.dp,
        edge = 3.dp,
        modifier = modifier,
        border = stroke,
        onClick = onClick,
        onLongClick = onLongClick,
        role = role,
        onClickLabel = onClickLabel,
        onLongClickLabel = onLongClickLabel,
        semantics = semantics,
    ) {
        Column(Modifier.fillMaxWidth().padding(contentPadding), content = content)
    }
}

@Composable
private fun CardPreviewContent() {
    Column(Modifier.padding(16.dp)) {
        RaisedCard { Text("Static card", color = MaterialTheme.colorScheme.onSurface) }
        RaisedCard(onClick = {}) { Text("Clickable card", color = MaterialTheme.colorScheme.onSurface) }
    }
}

@Preview(name = "dark", backgroundColor = 0xFF10151A, showBackground = true)
@Composable
private fun CardDarkPreview() = OmniDotTheme(darkTheme = true) { CardPreviewContent() }

@Preview(name = "light", showBackground = true)
@Composable
private fun CardLightPreview() = OmniDotTheme(darkTheme = false) { CardPreviewContent() }
