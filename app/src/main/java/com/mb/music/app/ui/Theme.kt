package com.mb.music.app.ui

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

fun isDarkTheme(mode: String, systemDark: Boolean): Boolean = when (mode) {
    "light" -> false
    "dark", "amoled" -> true
    else -> systemDark
}

private val DarkFallback = darkColorScheme(
    primary = Color(0xFF9FB6FF),
    onPrimary = Color(0xFF0B1F5C),
    primaryContainer = Color(0xFF263A7A),
    onPrimaryContainer = Color(0xFFDCE2FF)
)

private val LightFallback = lightColorScheme(
    primary = Color(0xFF3F5BD0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE2FF),
    onPrimaryContainer = Color(0xFF0B1F5C)
)

@Composable
fun MusicTheme(mode: String, content: @Composable () -> Unit) {
    val dark = isDarkTheme(mode, isSystemInDarkTheme())
    val ctx = LocalContext.current
    var scheme = when {
        Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkFallback
        else -> LightFallback
    }
    if (dark && mode == "amoled") {
        scheme = scheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color.Black,
            surfaceContainer = Color(0xFF0B0B0B),
            surfaceContainerHigh = Color(0xFF141414),
            surfaceContainerHighest = Color(0xFF1C1C1C)
        )
    }
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}
