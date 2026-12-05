package be.nostu.android.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode { SYSTEM, DARK, LIGHT }

private val NosTubeDarkColorScheme = darkColorScheme(
    primary = ProjectionVermilion,
    onPrimary = OnProjectionVermilion,
    primaryContainer = ProjectionVermilionContainer,
    onPrimaryContainer = ArchivalOffWhite,
    secondary = LightningGold,
    onSecondary = ObsidianGround,
    secondaryContainer = LightningGoldContainer,
    onSecondaryContainer = LightningGold,
    tertiary = RelayEmerald,
    onTertiary = ObsidianGround,
    background = ObsidianGround,
    onBackground = ArchivalOffWhite,
    surface = ObsidianGround,
    onSurface = ArchivalOffWhite,
    surfaceVariant = ObsidianSurfaceContainerHigh,
    onSurfaceVariant = WarmAsh,
    surfaceContainerLowest = ObsidianGround,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceContainer,
    surfaceContainerHigh = ObsidianSurfaceContainerHigh,
    surfaceContainerHighest = ObsidianSurfaceContainerHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant,
    error = LiveCrimson,
    onError = Color.White
)

private val NosTubeLightColorScheme = lightColorScheme(
    primary = ProjectionVermilionDark,
    onPrimary = OnProjectionVermilion,
    primaryContainer = PaperVermilionContainer,
    onPrimaryContainer = ProjectionVermilionDark,
    secondary = Color(0xFF2E2A3B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E4F0),
    onSecondaryContainer = Color(0xFF18171F),
    tertiary = Color(0xFF0E7A56),
    onTertiary = Color.White,
    background = PaperGround,
    onBackground = PaperInk,
    surface = PaperGround,
    onSurface = PaperInk,
    surfaceVariant = PaperSurfaceContainerHigh,
    onSurfaceVariant = PaperSecondaryInk,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = PaperSurface,
    surfaceContainer = PaperSurfaceContainer,
    surfaceContainerHigh = PaperSurfaceContainerHigh,
    surfaceContainerHighest = PaperSurfaceContainerHighest,
    outline = PaperOutline,
    outlineVariant = PaperOutlineVariant,
    error = Color(0xFFDC2626),
    onError = Color.White
)

@Composable
fun NosTubeTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    fontSizePreset: FontSizePreset = FontSizePreset.STANDARD,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (darkTheme) NosTubeDarkColorScheme else NosTubeLightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = createNosTubeTypography(fontSizePreset),
        content = content
    )
}
