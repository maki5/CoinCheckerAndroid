package com.coinchecker.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = GoldDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDF9B),
    onPrimaryContainer = Color(0xFF2B1A00),
    secondary = Color(0xFF6B5D3C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8DDC2),
    onSecondaryContainer = Color(0xFF1F1A10),
    tertiary = Color(0xFF4A6B3C),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCDE8C0),
    onTertiaryContainer = Color(0xFF0F2000),
    background = Color(0xFFFFFBF4),
    onBackground = Color(0xFF1C1B16),
    surface = Color(0xFFFFFBF4),
    onSurface = Color(0xFF1C1B16),
    surfaceVariant = Color(0xFFE7E0D1),
    onSurfaceVariant = Color(0xFF49453A),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = GoldLight,
    onPrimary = Color(0xFF3D2E00),
    primaryContainer = Color(0xFF5C4500),
    onPrimaryContainer = Color(0xFFFFDF9B),
    secondary = Color(0xFFCDBB94),
    onSecondary = Color(0xFF332E1F),
    secondaryContainer = Color(0xFF4F4630),
    onSecondaryContainer = Color(0xFFE8DDC2),
    tertiary = Color(0xFFB0CC9F),
    onTertiary = Color(0xFF1F3514),
    tertiaryContainer = Color(0xFF334D28),
    onTertiaryContainer = Color(0xFFCDE8C0),
    background = Color(0xFF1C1B16),
    onBackground = Color(0xFFE6E1D8),
    surface = Color(0xFF1C1B16),
    onSurface = Color(0xFFE6E1D8),
    surfaceVariant = Color(0xFF49453A),
    onSurfaceVariant = Color(0xFFCAC4B5),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

@Composable
fun CoinCheckerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
