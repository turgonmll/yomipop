package japreader.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList

/**
 * Flat and quiet (see README, Design): plain white pages,
 * black text and icons, hairline dividers, and one accent: red for readings 【よみ】.
 * [tertiary] is the soft yellow that marks the word being looked up.
 */
/**
 * Dark: Kata's dark look (the standard Material dark colours, read from its screens):
 * charcoal page #1C1B1F rather than black, lighter rounded cards #49454F, soft white
 * text, lavender accents. Readings stay reddish (a soft rose) to match the light theme.
 */
private val Dark = darkColorScheme(
    primary = Color(0xFFD0BCFF),
    onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B),
    onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFF2A7A0),
    onSecondary = Color(0xFF5C1714),
    secondaryContainer = Color(0xFF49454F),
    onSecondaryContainer = Color(0xFFE6E1E5),
    tertiary = Color(0xFFE8C26A),
    background = Color(0xFF1C1B1F),
    onBackground = Color(0xFFE6E1E5),
    surface = Color(0xFF1C1B1F),
    onSurface = Color(0xFFE6E1E5),
    surfaceVariant = Color(0xFF49454F),
    onSurfaceVariant = Color(0xFFCAC4D0),
    surfaceTint = Color(0xFF1C1B1F),
    surfaceContainerLowest = Color(0xFF141317),
    surfaceContainerLow = Color(0xFF1C1B1F),
    surfaceContainer = Color(0xFF211F26),
    surfaceContainerHigh = Color(0xFF2B2930),
    surfaceContainerHighest = Color(0xFF36343B),
    outline = Color(0xFF938F99),
    outlineVariant = Color(0xFF49454F),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1A1A1A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF0F0F0),
    onPrimaryContainer = Color(0xFF1A1A1A),
    secondary = Color(0xFFB0201A),
    secondaryContainer = Color(0xFFF4F4F4),
    onSecondaryContainer = Color(0xFF1A1A1A),
    tertiary = Color(0xFFF2B600),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF111111),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFECEFF1),
    onSurfaceVariant = Color(0xFF757575),
    surfaceTint = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFAFAFA),
    surfaceContainerHighest = Color(0xFFF3F3F3),
    outline = Color(0xFFBDBDBD),
    outlineVariant = Color(0xFFE6E6E6),
)

/**
 * All text is marked Japanese, so kanji use Japanese glyph shapes even when the
 * phone's language is English or Chinese (otherwise e.g. 直 or 骨 can show in
 * their Chinese forms).
 */
private fun TextStyle.ja() = copy(localeList = LocaleList("ja-JP"))

private val JaTypography = Typography().run {
    Typography(
        displayLarge = displayLarge.ja(), displayMedium = displayMedium.ja(), displaySmall = displaySmall.ja(),
        headlineLarge = headlineLarge.ja(), headlineMedium = headlineMedium.ja(), headlineSmall = headlineSmall.ja(),
        titleLarge = titleLarge.ja(), titleMedium = titleMedium.ja(), titleSmall = titleSmall.ja(),
        bodyLarge = bodyLarge.ja(), bodyMedium = bodyMedium.ja(), bodySmall = bodySmall.ja(),
        labelLarge = labelLarge.ja(), labelMedium = labelMedium.ja(), labelSmall = labelSmall.ja(),
    )
}

/** Light, dark, or the phone's setting; chosen in Settings, kept between sessions. */
object ThemeChoice {
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2
    private var loaded = false
    val mode = androidx.compose.runtime.mutableIntStateOf(SYSTEM)

    fun load(context: android.content.Context) {
        if (loaded) return
        loaded = true
        mode.intValue = context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).getInt("theme", SYSTEM)
    }

    fun set(context: android.content.Context, value: Int) {
        mode.intValue = value
        context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).edit().putInt("theme", value).apply()
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    ThemeChoice.load(androidx.compose.ui.platform.LocalContext.current)
    val dark = when (ThemeChoice.mode.intValue) {
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
        else -> isSystemInDarkTheme()
    }
    // Status and navigation bar icons: dark on the light theme, light on the dark one.
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = JaTypography,
        content = content,
    )
}
