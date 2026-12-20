package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.domain.model.ThemePreference

private val WaveLightColorScheme = lightColorScheme(
    primary = WavePrimaryLight,
    onPrimary = WaveOnPrimaryLight,
    primaryContainer = WavePrimaryContainerLight,
    onPrimaryContainer = WaveOnPrimaryContainerLight,
    secondary = WaveSecondaryLight,
    onSecondary = WaveOnSecondaryLight,
    secondaryContainer = WaveSecondaryContainerLight,
    onSecondaryContainer = WaveOnSecondaryContainerLight,
    tertiary = WaveTertiaryLight,
    onTertiary = WaveOnTertiaryLight,
    tertiaryContainer = WaveTertiaryContainerLight,
    onTertiaryContainer = WaveOnTertiaryContainerLight,
    background = WaveBackgroundLight,
    onBackground = WaveOnBackgroundLight,
    surface = WaveSurfaceLight,
    onSurface = WaveOnSurfaceLight,
    surfaceVariant = WaveSurfaceVariantLight,
    onSurfaceVariant = WaveOnSurfaceVariantLight,
    surfaceContainerLowest = WaveSurfaceLight,
    surfaceContainerLow = WaveSurfaceContainerLowLight,
    surfaceContainer = WaveSurfaceContainerLight,
    surfaceContainerHigh = WaveSurfaceContainerHighLight,
    surfaceContainerHighest = WaveSurfaceContainerHighestLight,
    inverseSurface = WaveInverseSurfaceLight,
    inverseOnSurface = WaveInverseOnSurfaceLight,
    inversePrimary = WaveInversePrimaryLight,
    outline = WaveOutlineLight,
    outlineVariant = WaveOutlineVariantLight,
    error = WaveErrorLight,
    onError = WaveOnErrorLight,
    errorContainer = WaveErrorContainerLight,
    onErrorContainer = WaveOnErrorContainerLight
)

private val WaveDarkColorScheme = darkColorScheme(
    primary = WavePrimaryDark,
    onPrimary = WaveOnPrimaryDark,
    primaryContainer = WavePrimaryContainerDark,
    onPrimaryContainer = WaveOnPrimaryContainerDark,
    secondary = WaveSecondaryDark,
    onSecondary = WaveOnSecondaryDark,
    secondaryContainer = WaveSecondaryContainerDark,
    onSecondaryContainer = WaveOnSecondaryContainerDark,
    tertiary = WaveTertiaryDark,
    onTertiary = WaveOnTertiaryDark,
    tertiaryContainer = WaveTertiaryContainerDark,
    onTertiaryContainer = WaveOnTertiaryContainerDark,
    background = WaveBackgroundDark,
    onBackground = WaveOnBackgroundDark,
    surface = WaveSurfaceDark,
    onSurface = WaveOnSurfaceDark,
    surfaceVariant = WaveSurfaceVariantDark,
    onSurfaceVariant = WaveOnSurfaceVariantDark,
    surfaceContainerLowest = WaveBackgroundDark,
    surfaceContainerLow = WaveSurfaceContainerLowDark,
    surfaceContainer = WaveSurfaceContainerDark,
    surfaceContainerHigh = WaveSurfaceContainerHighDark,
    surfaceContainerHighest = WaveSurfaceContainerHighestDark,
    inverseSurface = WaveInverseSurfaceDark,
    inverseOnSurface = WaveInverseOnSurfaceDark,
    inversePrimary = WaveInversePrimaryDark,
    outline = WaveOutlineDark,
    outlineVariant = WaveOutlineVariantDark,
    error = WaveErrorDark,
    onError = WaveOnErrorDark,
    errorContainer = WaveErrorContainerDark,
    onErrorContainer = WaveOnErrorContainerDark
)

val WaveShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun WaveTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    val colorScheme = if (darkTheme) WaveDarkColorScheme else WaveLightColorScheme

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = WaveTypography,
            shapes = WaveShapes,
            content = content
        )
    }
}
