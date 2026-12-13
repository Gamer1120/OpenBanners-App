package org.openbanners.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import org.openbanners.app.data.ThemeMode

// Fallback palette (no dynamic colour): warm amber accent on a cool dark surface, like openbanners.org.
private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB960), onPrimary = Color(0xFF472A00), primaryContainer = Color(0xFF653E00), onPrimaryContainer = Color(0xFFFFDDB8),
    secondary = Color(0xFF7DD3E8), onSecondary = Color(0xFF00363F), secondaryContainer = Color(0xFF004E5B), onSecondaryContainer = Color(0xFFA8EDFF),
    tertiary = Color(0xFFF7B4D2), onTertiary = Color(0xFF511D39),
    background = Color(0xFF16161C), onBackground = Color(0xFFE6E1E9), surface = Color(0xFF16161C), onSurface = Color(0xFFE6E1E9),
    surfaceVariant = Color(0xFF46464F), onSurfaceVariant = Color(0xFFC7C5D0),
    surfaceContainerLowest = Color(0xFF101015), surfaceContainerLow = Color(0xFF1C1C23), surfaceContainer = Color(0xFF212128),
    surfaceContainerHigh = Color(0xFF2B2B33), surfaceContainerHighest = Color(0xFF36363E), outline = Color(0xFF90909A),
)
private val LightColors = lightColorScheme(
    primary = Color(0xFF845400), onPrimary = Color.White, primaryContainer = Color(0xFFFFDDB8), onPrimaryContainer = Color(0xFF2A1700),
    secondary = Color(0xFF00677A), onSecondary = Color.White, secondaryContainer = Color(0xFFA8EDFF), onSecondaryContainer = Color(0xFF001F26),
    tertiary = Color(0xFF8E4A6B),
    background = Color(0xFFFCF8FF), surface = Color(0xFFFCF8FF),
)

@Composable
fun OpenBannersTheme(mode: ThemeMode, dynamicColor: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    // Status and navigation bar icons follow the app's theme, not the system's: enableEdgeToEdge only picks them
    // once, so they stayed dark on a dark app (system switched while open, or "Dark" chosen in Settings).
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = colors, typography = Typography(), content = content)
}

/** Whether the current theme is dark (for map tiles). */
@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}
