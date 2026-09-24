package app.taigaclient.android.ui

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

private val Teal = Color(0xFF008AA8)
private val Mint = Color(0xFF83EEDE)

private val Light = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFBDEFF7),
    onPrimaryContainer = Color(0xFF001F26),
    secondary = Color(0xFF4A6268),
    tertiary = Color(0xFF5A5C7E),
    background = Color(0xFFF8FAFA),
    surface = Color(0xFFF8FAFA),
)

private val Dark = darkColorScheme(
    primary = Mint,
    onPrimary = Color(0xFF00363D),
    primaryContainer = Color(0xFF004F58),
    onPrimaryContainer = Color(0xFFBDEFF7),
    secondary = Color(0xFFB1CBD1),
    tertiary = Color(0xFFC2C3EB),
)

/** Material You colours on Android 12+, Taiga's teal and mint elsewhere. */
@Composable
fun TaigaTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Parses Taiga's `#rgb` / `#rrggbb` colours; null for anything else. */
fun taigaColor(hex: String?): Color? {
    val h = hex?.trim()?.removePrefix("#") ?: return null
    val full = when (h.length) {
        3 -> h.map { "$it$it" }.joinToString("")
        6 -> h
        else -> return null
    }
    return full.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
}
