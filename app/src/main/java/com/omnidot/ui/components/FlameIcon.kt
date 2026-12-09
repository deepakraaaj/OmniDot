package com.omnidot.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.omnidot.ui.theme.Flame
import com.omnidot.ui.theme.OmniDotTheme

private var cachedFlame: ImageVector? = null

/** Hand-built 24x24 flame silhouette (outer flame with a small inner cut-out). */
val Icons.Rounded.Flame: ImageVector
    get() = cachedFlame ?: materialIcon(name = "Rounded.Flame") {
        materialPath(pathFillType = PathFillType.EvenOdd) {
            moveTo(12f, 2f)
            curveTo(12.6f, 5.2f, 15f, 6.8f, 16.6f, 9f)
            curveTo(17.9f, 10.8f, 18.5f, 12.6f, 18.5f, 14.4f)
            curveTo(18.5f, 18.2f, 15.6f, 21.5f, 12f, 21.5f)
            curveTo(8.4f, 21.5f, 5.5f, 18.4f, 5.5f, 14.8f)
            curveTo(5.5f, 12.6f, 6.4f, 10.9f, 7.6f, 9.6f)
            curveTo(7.9f, 11.2f, 8.6f, 12f, 9.4f, 12.4f)
            curveTo(9.2f, 8.6f, 10.2f, 4.6f, 12f, 2f)
            close()
            // inner cut-out (even-odd fill)
            moveTo(12f, 19.4f)
            curveTo(13.7f, 19.4f, 15f, 18f, 15f, 16.3f)
            curveTo(15f, 14.8f, 14.2f, 13.9f, 13.3f, 12.8f)
            curveTo(12.9f, 14f, 12.3f, 14.4f, 11.6f, 14.6f)
            curveTo(10.6f, 14.9f, 9f, 15.4f, 9f, 16.9f)
            curveTo(9f, 18.3f, 10.3f, 19.4f, 12f, 19.4f)
            close()
        }
    }.also { cachedFlame = it }

@Preview(name = "dark", backgroundColor = 0xFF10151A, showBackground = true)
@Composable
private fun FlameDarkPreview() = OmniDotTheme(darkTheme = true) {
    Image(Icons.Rounded.Flame, null, Modifier.size(48.dp), colorFilter = ColorFilter.tint(Flame))
}

@Preview(name = "light", showBackground = true)
@Composable
private fun FlameLightPreview() = OmniDotTheme(darkTheme = false) {
    Image(Icons.Rounded.Flame, null, Modifier.size(48.dp), colorFilter = ColorFilter.tint(Flame))
}
