package com.nacm.tehranmetro.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration

private val DarkColorScheme = darkColorScheme(
    primary = Teal80,
    secondary = Slate80,
    tertiary = Blue80,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFF164E44),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFFB5F0E1),
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFF344B45),
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFFCDE7DE)
)

private val LightColorScheme = lightColorScheme(
    primary = Teal40,
    secondary = Slate40,
    tertiary = Blue40,
    background = androidx.compose.ui.graphics.Color(0xFFF5F8F5),
    surface = androidx.compose.ui.graphics.Color(0xFFFCFEFC),
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFD6F2E9),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF00382F),
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFFE0EEE8),
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF243F38),
    outlineVariant = androidx.compose.ui.graphics.Color(0xFFC7D4CD)

)

@Composable
fun TehranMetroTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = false,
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
        typography = typographyForLanguage(LocalConfiguration.current.locales[0].language == "fa"),
        content = content
    )
}
