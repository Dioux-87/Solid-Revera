package com.music.spotui.ui.theme

import android.app.Activity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.music.spotui.di.Palette
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * Spotify's dark palette, so the Material components that read the scheme (switches,
 * sliders, dialogs, spinners, text fields, menus) look like the official app: accent
 * green on black, #121212 background, #1F1F1F/#282828 raised surfaces, #B3B3B3
 * secondary text, and no tonal tint on elevated surfaces.
 */
private fun spotifyColorScheme(accent: Color) = darkColorScheme(
    primary = accent,
    onPrimary = Color.Black,
    primaryContainer = accent,
    onPrimaryContainer = Color.Black,
    secondary = Color.White,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2A2A2A),
    onSecondaryContainer = Color.White,
    tertiary = accent,
    onTertiary = Color.Black,
    background = AppBackground,
    onBackground = Color.White,
    surface = AppBackground,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF2A2A2A),
    onSurfaceVariant = Color(0xFFB3B3B3),
    surfaceTint = Color.Transparent,
    surfaceDim = AppBackground,
    surfaceBright = Color(0xFF2A2A2A),
    surfaceContainerLowest = AppBackground,
    surfaceContainerLow = Color(0xFF181818),
    surfaceContainer = Color(0xFF1F1F1F),
    surfaceContainerHigh = Color(0xFF282828),
    surfaceContainerHighest = Color(0xFF3E3E3E),
    inverseSurface = Color.White,
    inverseOnSurface = Color.Black,
    inversePrimary = accent,
    outline = Color(0xFF727272),
    outlineVariant = Color(0xFF3E3E3E),
    error = Color(0xFFF3727F),
    onError = Color.Black,
    scrim = Color.Black,
)

/** The text/glyph colour on a cover accent: the same luminance split the player uses. */
private fun onCoverAccent(c: Color): Color = if (c.luminance() > 0.45f) Color.Black else Color.White

@Composable
fun SpotuiTheme(
    content: @Composable () -> Unit
) {
    val energy by app.myspoti.power.EnergySettings.state.collectAsStateWithLifecycle()
    val policy = energy.policy
    androidx.compose.runtime.LaunchedEffect(policy.videoMaxHeight, policy.allowBackgroundLookups) {
        com.music.spotui.video.MusicVideoController.onEnergyPolicyChanged()
    }
    // A new wallpaper recreates the activity: its accent is read again (Material You, see DynamicColorPref).
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    androidx.compose.runtime.remember(configuration) { com.music.spotui.data.preferences.DynamicColorPref.refresh() }
    // The Expressive look (Settings > Display): the wallpaper's dynamic dark scheme (see
    // Expressive.kt), rebuilt when the configuration changes and published for Color.kt's
    // getters, which the Classic screens read instead of the scheme.
    val expressive = com.music.spotui.data.preferences.LookPref.look == com.music.spotui.data.preferences.Look.EXPRESSIVE
    val context = androidx.compose.ui.platform.LocalContext.current
    // The Expressive look follows the system theme: light scheme by day, dark scheme by night
    // (the Classic and Immersive looks keep their always-dark palettes). The AMOLED pure-black
    // page overrides the system: its dark text on black would vanish, so AMOLED forces dark.
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme() ||
        app.myspoti.power.EnergySettings.oledBlack
    val expressiveScheme = androidx.compose.runtime.remember(configuration, expressive, systemDark) {
        if (expressive) buildExpressiveScheme(context, systemDark) else null
    }
    // Expressive: the accents follow the playing cover — the same vivid colour the player
    // paints with (Palette.coverAccentState, published by the mini player and the player),
    // so the mini player, the selected bottom tab and the top pills change colour with the
    // song exactly as the player's transport does. Without a cover colour the wallpaper
    // scheme stands.
    val coverAccent = Palette.coverAccentState.value
    // Dark only, like Spotify: a saved choice from the withdrawn light palette is ignored.
    val visualScheme: ColorScheme = when {
        expressiveScheme != null && coverAccent != null && coverAccent.alpha > 0.9f -> expressiveScheme.copy(
            primary = coverAccent,
            onPrimary = onCoverAccent(coverAccent),
            primaryContainer = coverAccent,
            onPrimaryContainer = onCoverAccent(coverAccent),
            secondaryContainer = coverAccent,
            onSecondaryContainer = onCoverAccent(coverAccent),
            tertiary = coverAccent,
            onTertiary = onCoverAccent(coverAccent),
            inversePrimary = coverAccent,
        )
        expressiveScheme != null -> expressiveScheme
        else -> spotifyColorScheme(AppAccent)
    }
    androidx.compose.runtime.SideEffect { expressiveScheme?.let { ExpressiveScheme.publish(visualScheme) } }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            // The screen mode: 120 Hz when asked for (and the phone is not hot), 60 with the saver or the heat.
            // Set only when it changes: each change lays the window out again.
            val display = view.display
            val modeId = if (display == null) 0 else {
                val m = display.mode
                app.myspoti.power.DisplayModes.pick(
                    display.supportedModes.map { app.myspoti.power.DisplayModeInfo(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) },
                    app.myspoti.power.DisplayModeInfo(m.modeId, m.physicalWidth, m.physicalHeight, m.refreshRate),
                    policy.displayRefreshCap, policy.preferHighRefresh,
                )
            }
            val attrs = window.attributes
            if (attrs.preferredRefreshRate != policy.displayRefreshCap || attrs.preferredDisplayModeId != modeId) {
                window.attributes = attrs.apply { preferredRefreshRate = policy.displayRefreshCap; preferredDisplayModeId = modeId }
            }
            window.statusBarColor = Color.Transparent.toArgb()
            // Icon tint follows the page: white icons on dark, dark icons on the Expressive light scheme.
            val lightBars = expressive && !systemDark
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = lightBars
            // B19: the navigation bar was left to the system — a white band under the always-dark
            // UI (reported in the modal sheets, where the bar was opaque) with dark icons on it.
            window.navigationBarColor = Color.Transparent.toArgb()
            // Without this Android lays its own translucent scrim on a transparent bar (API 29+),
            // which showed as a differently coloured strip under the full-screen Canvas.
            if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = lightBars
            // Behind the first frame and under overscroll: the palette's page colour.
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(AppBackground.toArgb()))
        }
    }

    MaterialTheme(
        colorScheme = visualScheme,
        typography = if (expressive) ExpressiveTypography else Typography,
        shapes = if (expressive) ExpressiveShapes else androidx.compose.material3.Shapes(),
        // The Expressive motion scheme: Material components (dialogs, sheets, menus) on springs.
        motionScheme = if (expressive) androidx.compose.material3.MotionScheme.expressive()
            else androidx.compose.material3.MotionScheme.standard(),
    ) {
        // Bare Text() uses LocalTextStyle, which MaterialTheme does NOT derive
        // from the typography — so provide Montserrat as the global default so
        // every screen picks it up without touching each Text call.
        // An extension's look may make the text a little smaller or larger (ui.styles.text.scale).
        val density = androidx.compose.ui.platform.LocalDensity.current
        val scale = com.music.spotui.extensions.ExtensionLook.textScale
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides
                if (scale == 1f) density else androidx.compose.ui.unit.Density(density.density, density.fontScale * scale),
        ) {
            androidx.compose.material3.ProvideTextStyle(
                // The Expressive look takes the system font at every size; the others keep the app's.
                value = if (expressive) androidx.compose.ui.text.TextStyle(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Default,
                    letterSpacing = 0.2.sp,
                ) else androidx.compose.material3.LocalTextStyle.current.copy(
                    fontFamily = Montserrat,
                    letterSpacing = (-0.2).sp,
                ),
                content = content,
            )
        }
    }
}
