package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.example.data.model.ThemeMode

private val ScanVaultDarkColorScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldOnContainer,
    secondary = CyanSecondary,
    onSecondary = CyanOnSecondary,
    secondaryContainer = CyanContainer,
    onSecondaryContainer = CyanOnContainer,
    tertiary = AmberTertiary,
    onTertiary = AmberOnTertiary,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    error = RoseError,
    onError = RoseOnError,
    errorContainer = RoseContainer,
    onErrorContainer = RoseOnContainer,
    background = ObsidianBackground,
    onBackground = InkTextPrimary,
    surface = ObsidianSurface,
    onSurface = InkTextPrimary,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = InkTextSecondary,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    outline = ObsidianOutline
)

private val ScanVaultLightColorScheme = lightColorScheme(
    primary = DeepEmeraldPrimary,
    onPrimary = DeepEmeraldOnPrimary,
    primaryContainer = DeepEmeraldContainer,
    onPrimaryContainer = DeepEmeraldOnContainer,
    secondary = DeepCyanSecondary,
    onSecondary = DeepCyanOnSecondary,
    secondaryContainer = DeepCyanContainer,
    onSecondaryContainer = DeepCyanOnContainer,
    tertiary = DeepAmberTertiary,
    onTertiary = DeepAmberOnTertiary,
    tertiaryContainer = DeepAmberContainer,
    onTertiaryContainer = DeepAmberOnContainer,
    background = PaperBackground,
    onBackground = LightTextPrimary,
    surface = PaperSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    outline = PaperOutline
)

val ScanVaultShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ScanVaultTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) ScanVaultDarkColorScheme else ScanVaultLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = ScanVaultShapes,
        content = content
    )
}
