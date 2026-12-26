package com.music.spotui.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * The Expressive look is on (Settings > Display): then the palette below reads the wallpaper's
 * dynamic scheme (see Expressive.kt) instead of the Spotify greys, so every Classic screen —
 * and the Material components — turn tonal at once. An extension's own look still wins first,
 * and the AMOLED setting still blacks the page.
 */
private val expressiveLook: Boolean get() =
    com.music.spotui.data.preferences.LookPref.look == com.music.spotui.data.preferences.Look.EXPRESSIVE

private val expressiveScheme: androidx.compose.material3.ColorScheme get() = ExpressiveScheme.current

/** The page: black with the AMOLED setting (an extension's look never undoes it), else a look's background or #121212. */
val AppBackground: Color get() =
    if (app.myspoti.power.EnergySettings.oledBlack) Color.Black
    else com.music.spotui.extensions.ExtensionLook.color(app.myspoti.extensions.UiStyle.BACKGROUND)
        ?: if (expressiveLook) expressiveScheme.background else Color(0xFF121212)
/**
 * What a page paints behind itself: [AppBackground], or nothing while the wallpaper shows
 * (Settings > Display > Wallpaper) so it comes through. Only for the background of a whole page:
 * bars, sticky headers, fades and text colours keep [AppBackground], which stays solid.
 */
val PageFill: Color get() =
    if (com.music.spotui.data.preferences.WallpaperPref.active) Color.Transparent else AppBackground
/** The far end of a header's fade into the page: [AppBackground], or see-through (same colour, no alpha) while the wallpaper shows. */
val PageFade: Color get() =
    if (com.music.spotui.data.preferences.WallpaperPref.active) AppBackground.copy(alpha = 0f) else AppBackground
val GridBackground: Color get() = com.music.spotui.extensions.ExtensionLook.color(app.myspoti.extensions.UiStyle.SURFACE) ?: tone(0xFF2A2A2A)
/** The accent (Spotify green, the colour chosen in the settings, the wallpaper's: see DynamicColorPref, or an extension's look). */
val AppPalette: Color get() = AppAccent
val AppAccent: Color get() =
    com.music.spotui.extensions.ExtensionLook.color(app.myspoti.extensions.UiStyle.ACCENT)
        ?: if (expressiveLook) expressiveScheme.primary
        else com.music.spotui.data.preferences.DynamicColorPref.accent() ?: com.music.spotui.data.api.SupportReminder.accentColor

/** Primary text and icons. */
val AppText: Color get() = com.music.spotui.extensions.ExtensionLook.themeColor("text")
    ?: if (expressiveLook) expressiveScheme.onBackground else Color.White
/** Secondary text and icons. */
val AppMuted: Color get() = com.music.spotui.extensions.ExtensionLook.themeColor("muted")
    ?: if (expressiveLook) expressiveScheme.onSurfaceVariant else Color(0xFFB3B3B3)
/** Destructive actions (delete, leave, block) and failures shown as text. */
val AppDestructive: Color get() = if (expressiveLook) expressiveScheme.error else Color(0xFFF15E6C)
/** What a tint is mixed with to make a header. */
val AppShade: Color = Color.Black

/** One of the palette's raised greys (#181818 ... #3E3E3E): "a bit raised from the page". */
fun tone(argb: Long): Color {
    if (expressiveLook) expressiveTone(argb)?.let { return it }
    return Color(argb)
}

/** The palette's grey steps as the dynamic scheme's tonal surfaces; anything unlisted stays as passed. */
private fun expressiveTone(argb: Long): Color? {
    val s = expressiveScheme
    return when (argb) {
        0xFF121212 -> s.surfaceContainerLowest
        0xFF181818, 0xFF1A1A1A -> s.surfaceContainerLow
        0xFF1E1E1E, 0xFF1F1F1F, 0xFF242424, 0xFF252525, 0xFF292929 -> s.surfaceContainer
        0xFF282828, 0xFF2A2A2A, 0xFF333333 -> s.surfaceContainerHigh
        0xFF3A3A3A, 0xFF3E3E3E -> s.surfaceContainerHighest
        0xFF535353 -> s.onSurfaceVariant
        else -> null
    }
}

/**
 * The big round play button's fill: white as the official player draws it, the scheme's primary
 * in the Expressive look. Paired text and glyphs use [playerPlayTint].
 */
@Composable
fun playerPlayFill(): Color =
    if (expressiveLook) androidx.compose.material3.MaterialTheme.colorScheme.primary else Color.White

/** The glyph on [playerPlayFill]. */
@Composable
fun playerPlayTint(): Color =
    if (expressiveLook) androidx.compose.material3.MaterialTheme.colorScheme.onPrimary else Color.Black

/** The cover's colour as a page header: darkened toward black, so the title stays readable. */
fun headerTint(tint: Color, amount: Float): Color = lerp(tint, Color.Black, amount)
