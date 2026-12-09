package com.omnidot.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class OmniExtras(val edge: Color, val flame: Color, val gold: Color, val coral: Color)

val LocalOmniExtras: ProvidableCompositionLocal<OmniExtras> = staticCompositionLocalOf {
    OmniExtras(DarkEdge, Flame, Gold, Coral)
}

val MaterialTheme.extras: OmniExtras
    @Composable get() = LocalOmniExtras.current

private val DarkColors = darkColorScheme(
    primary = Primary, onPrimary = Color(0xFF05241F),
    primaryContainer = Color(0xFF14423B), onPrimaryContainer = Color(0xFFCFF5EF),
    secondaryContainer = Color(0xFF14423B), onSecondaryContainer = Color(0xFFCFF5EF),
    background = DarkBackground, onBackground = Color(0xFFE9EEF1),
    surface = DarkSurface, onSurface = Color(0xFFE9EEF1),
    surfaceVariant = DarkSurface, onSurfaceVariant = DarkMuted,
    surfaceContainer = DarkSurface, surfaceContainerHigh = DarkSurface,
    outline = DarkEdge, outlineVariant = DarkEdge,
    error = Coral, onError = Color(0xFF2B0805),
)

// Light: `primary` (text, icons, links) is the deeper teal for contrast on white;
// the bright Primary face colour lives in primaryContainer and the Primary val.
private val LightColors = lightColorScheme(
    primary = PrimaryOnLight, onPrimary = Color.White,
    primaryContainer = Primary, onPrimaryContainer = Color(0xFF05241F),
    secondaryContainer = Color(0xFFD3F4EF), onSecondaryContainer = Color(0xFF0B4A41),
    background = LightBackground, onBackground = Color(0xFF1B2328),
    surface = LightSurface, onSurface = Color(0xFF1B2328),
    surfaceVariant = LightSurface, onSurfaceVariant = LightMuted,
    surfaceContainer = LightSurface, surfaceContainerHigh = LightSurface,
    outline = LightEdge, outlineVariant = LightEdge,
    error = Color(0xFFC4352A), onError = Color.White,
)

@Composable
fun OmniDotTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val extras = OmniExtras(
        edge = if (darkTheme) DarkEdge else LightEdge,
        flame = Flame, gold = Gold, coral = Coral,
    )
    CompositionLocalProvider(LocalOmniExtras provides extras) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = OmniTypography,
            shapes = OmniShapes,
            content = content,
        )
    }
}
