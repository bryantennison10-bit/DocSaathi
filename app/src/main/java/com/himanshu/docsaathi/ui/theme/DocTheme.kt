package com.himanshu.docsaathi.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Palette: Indigo + teal (design concept ke hisaab se)
private val DocLight = lightColorScheme(
    primary = Color(0xFF4958D6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFECEEFF),
    onPrimaryContainer = Color(0xFF20243A),
    secondary = Color(0xFF38A999),
    onSecondary = Color.White,
    tertiary = Color(0xFF3442B4),
    onTertiary = Color.White,
    background = Color(0xFFF8F9FD),
    onBackground = Color(0xFF20243A),
    surface = Color.White,
    onSurface = Color(0xFF20243A),
    surfaceVariant = Color(0xFFE9EBF1),
    onSurfaceVariant = Color(0xFF737A91),
    outline = Color(0xFFECEEF5),
    inverseSurface = Color(0xFF252A3B),
    inverseOnSurface = Color.White
)

private val DocDark = darkColorScheme(
    primary = Color(0xFFA5ADFF),
    onPrimary = Color(0xFF1B1F5C),
    primaryContainer = Color(0xFF2E3680),
    onPrimaryContainer = Color(0xFFE0E3FF),
    secondary = Color(0xFF5FCDBB),
    onSecondary = Color(0xFF00382F),
    tertiary = Color(0xFFB4BCFF),
    onTertiary = Color(0xFF1B1F5C),
    background = Color(0xFF12131C),
    onBackground = Color(0xFFE6E7F0),
    surface = Color(0xFF1B1D2A),
    onSurface = Color(0xFFE6E7F0),
    surfaceVariant = Color(0xFF232636),
    onSurfaceVariant = Color(0xFFA3A8BD),
    outline = Color(0xFF30344A),
    inverseSurface = Color(0xFF2E3350),
    inverseOnSurface = Color.White
)

@Composable
fun DocTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DocDark else DocLight, content = content)
}
