package dev.lif.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** Colours that carry meaning in lists and have no Material equivalent. */
@Immutable
data class ListColors(
    val title: Color,
    val visited: Color,
    val pinned: Color,
    val nsfw: Color,
    val author: Color,
    val moderator: Color,
    val admin: Color,
    val guide: Color,
    val selected: Color,
    /** Behind thumbnails, post text and code. Stays visible when everything else is black. */
    val panel: Color,
    val upvoted: Color,
    val downvoted: Color,
    val unread: Color,
)

private val lightList = ListColors(
    title = Color(0xFF17405C), visited = Color(0xFF7A5C86), pinned = Color(0xFF2E7336), nsfw = Color(0xFFB3261E),
    author = Color(0xFF1D5F8A), moderator = Color(0xFF2E7336), admin = Color(0xFFB3261E),
    guide = Color(0xFFCBD3D8), selected = Color(0xFFE3EDF2), panel = Color(0xFFE9EFF2),
    upvoted = Color(0xFFC2500A), downvoted = Color(0xFF4A55C8), unread = Color(0xFFB3261E),
)

private val darkList = ListColors(
    title = Color(0xFFDDE6EB), visited = Color(0xFF948A9C), pinned = Color(0xFF86C98D), nsfw = Color(0xFFF08A80),
    author = Color(0xFF85BDE0), moderator = Color(0xFF86C98D), admin = Color(0xFFF08A80),
    guide = Color(0xFF3B454B), selected = Color(0xFF223038), panel = Color(0xFF1E262A),
    upvoted = Color(0xFFFF9457), downvoted = Color(0xFF9AA3FF), unread = Color(0xFFFF8A80),
)

private val lightScheme = lightColorScheme(
    primary = Color(0xFF1F5E75), onPrimary = Color.White, secondary = Color(0xFF476370),
    background = Color(0xFFFBFCFD), surface = Color(0xFFFBFCFD), surfaceContainer = Color(0xFFE9EFF2),
    surfaceContainerLow = Color(0xFFF2F6F8), surfaceContainerHigh = Color(0xFFE2E9EC), surfaceContainerHighest = Color(0xFFDBE3E7),
    onSurface = Color(0xFF1A1E20), onSurfaceVariant = Color(0xFF5A666C), outlineVariant = Color(0xFFD9E0E3),
)

private val darkScheme = darkColorScheme(
    primary = Color(0xFF8CC8DD), onPrimary = Color(0xFF06303D), secondary = Color(0xFFAFC7D2),
    background = Color(0xFF14191C), surface = Color(0xFF14191C), surfaceContainer = Color(0xFF1E262A),
    surfaceContainerLow = Color(0xFF192024), surfaceContainerHigh = Color(0xFF263035), surfaceContainerHighest = Color(0xFF2F3A40),
    onSurface = Color(0xFFDFE4E6), onSurfaceVariant = Color(0xFF9BA7AD), outlineVariant = Color(0xFF2C363B),
)

/** Black everywhere, bars, drawer, sheets and menus included. Only small controls keep a grey. */
private val blackScheme = darkScheme.copy(
    background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black, surfaceContainerLow = Color.Black,
    surfaceContainer = Color.Black, surfaceContainerHigh = Color.Black,
)
private val blackList = darkList.copy(panel = Color(0xFF14191C), selected = Color(0xFF1A262D))

val LocalSettings = compositionLocalOf { Settings() }
val LocalListColors = staticCompositionLocalOf { lightList }

@Composable
fun isDark(mode: ThemeMode) = when (mode) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

@Composable
fun LifTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = isDark(settings.theme)
    val scheme = when {
        !dark -> lightScheme
        settings.blackBackground -> blackScheme
        else -> darkScheme
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalSettings provides settings,
        LocalListColors provides when { !dark -> lightList; settings.blackBackground -> blackList; else -> darkList },
        LocalDensity provides Density(density.density, density.fontScale * settings.textSize.scale),
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
