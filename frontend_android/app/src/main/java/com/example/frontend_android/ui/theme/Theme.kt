package com.example.frontend_android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFCAB9FF), onPrimary = Color(0xFF2F1C5E),
    primaryContainer = Color(0xFF3F2B72), onPrimaryContainer = Color(0xFFECE3FF),
    secondary = Color(0xFFCBC1E0), secondaryContainer = Color(0xFF3B334D), onSecondaryContainer = Color(0xFFE9E0F5),
    tertiary = Color(0xFF83D8BC), tertiaryContainer = Color(0xFF204D42), onTertiaryContainer = Color(0xFFBCF3DE),
    background = Color(0xFF15121D), onBackground = Color(0xFFF3EBF7),
    surface = Color(0xFF201B2A), onSurface = Color(0xFFF5EDF8),
    surfaceVariant = Color(0xFF353041), onSurfaceVariant = Color(0xFFCFC6DB),
    surfaceContainer = Color(0xFF292334), surfaceContainerLow = Color(0xFF241E2D),
    outline = Color(0xFF9F93AB), outlineVariant = Color(0xFF494055)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF5A3EB1), onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E0FF), onPrimaryContainer = Color(0xFF35226B),
    secondary = Color(0xFF625777), secondaryContainer = Color(0xFFF0E9F8), onSecondaryContainer = Color(0xFF3F3353),
    tertiary = Color(0xFF12654F), tertiaryContainer = Color(0xFFDDF5E9), onTertiaryContainer = Color(0xFF154D3C),
    background = Color(0xFFF7F5F0), onBackground = Color(0xFF241D32),
    surface = Color(0xFFFFFDFA), onSurface = Color(0xFF241D32),
    surfaceVariant = Color(0xFFF0EAF5), onSurfaceVariant = Color(0xFF5D536B),
    surfaceContainer = Color(0xFFF1EBF5), surfaceContainerLow = Color(0xFFF9F5FA),
    outline = Color(0xFF84778E), outlineVariant = Color(0xFFE2D9E6)
)

private val ConsoleShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun Frontend_androidTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = ConsoleShapes,
        content = content
    )
}
