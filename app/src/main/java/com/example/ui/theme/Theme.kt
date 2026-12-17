package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JarvisDarkColorScheme = darkColorScheme(
    primary = ArcCyan,
    onPrimary = HudVoid,
    primaryContainer = ArcCyanDim,
    onPrimaryContainer = ArcCyanBright,
    secondary = ArcElectricBlue,
    onSecondary = HudVoid,
    secondaryContainer = HudPanelElevated,
    onSecondaryContainer = HudTextPrimary,
    tertiary = HudAmber,
    onTertiary = HudVoid,
    background = HudVoid,
    onBackground = HudTextPrimary,
    surface = HudDeepSpace,
    onSurface = HudTextPrimary,
    surfaceVariant = HudPanel,
    onSurfaceVariant = HudTextSecondary,
    outline = HudBorder,
    outlineVariant = ArcCyanDim,
    error = HudAlertRed,
    onError = HudVoid,
)

private val JarvisShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun JarvisTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = JarvisDarkColorScheme,
        typography = JarvisTypography,
        shapes = JarvisShapes,
        content = content,
    )
}
