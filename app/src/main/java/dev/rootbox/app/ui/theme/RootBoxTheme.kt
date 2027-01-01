package dev.rootbox.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColors = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF063732),
    primaryContainer = Color(0xFF0F4C46),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFF93C5FD),
    onSecondary = Color(0xFF0A2B52),
    secondaryContainer = Color(0xFF1B3A5E),
    onSecondaryContainer = Color(0xFFDBEAFE),
    tertiary = Color(0xFFFCD34D),
    onTertiary = Color(0xFF3E2800),
    background = Color(0xFF0E1013),
    onBackground = Color(0xFFE8ECEF),
    surface = Color(0xFF15181E),
    onSurface = Color(0xFFE8ECEF),
    surfaceVariant = Color(0xFF1F242C),
    onSurfaceVariant = Color(0xFFA2ABB8),
    error = Color(0xFFFF8989),
    onError = Color(0xFF56000A),
    errorContainer = Color(0xFF4D1B20),
    onErrorContainer = Color(0xFFFFDADA),
    outline = Color(0xFF333B46)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF083A36),
    secondary = Color(0xFF1D4ED8),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = Color(0xFF102B66),
    tertiary = Color(0xFFB45309),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF4F7F7),
    onBackground = Color(0xFF14181D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14181D),
    surfaceVariant = Color(0xFFE8EEF0),
    onSurfaceVariant = Color(0xFF505B66),
    error = Color(0xFFC62828),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE5E5),
    onErrorContainer = Color(0xFF5C0A0A),
    outline = Color(0xFFCFD8DC)
)

@Composable
fun RootBoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
