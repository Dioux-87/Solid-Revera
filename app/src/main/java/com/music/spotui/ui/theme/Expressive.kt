package com.music.spotui.ui.theme

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The Expressive look (Settings > Display): the Classic screens in a Material 3 Expressive /
 * Material You theme — the wallpaper's own colours (Android 12+ dynamic colour, a baseline
 * scheme before that), much rounder shapes and the system font on the expressive type scale.
 * Light or dark following the system theme: the wallpaper supplies the hue and the scheme
 * supplies the matching light or dark tones.
 *
 * The colour getters in Color.kt read [ExpressiveScheme.current] outside composition, so the
 * scheme lives here as state: SpotuiTheme recomputes it per configuration (a new wallpaper
 * recreates the activity) and publishes it; before the first publication a lazily built one
 * from the application context stands in.
 */

/** Whether the system theme is dark, from the configuration (the fallback before composition). */
fun systemDarkTheme(context: Context): Boolean =
    context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES

/**
 * The dynamic scheme from the wallpaper (Android 12+), else the M3 baseline scheme:
 * light or dark following the system theme ([dark] defaults to the configuration's,
 * with the AMOLED pure-black page forcing dark — see SpotuiTheme).
 */
@OptIn(ExperimentalMaterial3Api::class)
fun buildExpressiveScheme(
    context: Context,
    dark: Boolean = systemDarkTheme(context) || app.myspoti.power.EnergySettings.oledBlack,
): ColorScheme =
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) darkColorScheme() else lightColorScheme()

/** The scheme the Expressive look is drawn with right now; see the file note. */
object ExpressiveScheme {
    var scheme by mutableStateOf<ColorScheme?>(null)
        private set

    @Volatile private var fallback: ColorScheme? = null

    val current: ColorScheme
        get() = scheme ?: fallback ?: synchronized(this) {
            fallback ?: buildExpressiveScheme(com.music.spotui.di.Graph.app).also { fallback = it }
        }

    /** Publishes the scheme SpotuiTheme built for this configuration. */
    fun publish(value: ColorScheme) {
        scheme = value
    }
}

/** Expressive corner scale: every step rounder than the standard M3 one (buttons are pills already). */
val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/**
 * The expressive type scale in the system font (Roboto, Roboto Flex on recent phones): the M3
 * sizes with bolder, tighter display and headline cuts, as the Expressive spec sets them.
 */
val ExpressiveTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 57.sp, lineHeight = 64.sp, letterSpacing = (-0.25).sp),
    displayMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 45.sp, lineHeight = 52.sp, letterSpacing = 0.sp),
    displaySmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 44.sp, letterSpacing = 0.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = 0.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 36.sp, letterSpacing = 0.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = 0.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = 0.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.25.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
)

/**
 * The Expressive look's springs (Settings > Display): fast and fully damped — things arrive
 * quickly and settle without overshoot, the Material 3 Expressive motion character (the
 * "fluid physics", but disciplined). Reduced motion snaps instead, as everywhere in the app.
 */
object ExpressiveMotion {
    /** Page slides in the nav host (push and pop). */
    fun pageSlide(): androidx.compose.animation.core.FiniteAnimationSpec<androidx.compose.ui.unit.IntOffset> =
        androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
            visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1),
        )

    /** The player sheet opening (and springing back after a cancelled back gesture). */
    fun sheetOpen(): androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = 240f,
        )

    /** The player sheet closing. */
    fun sheetClose(): androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = 320f,
        )

    /** The bottom bar's pill travelling between tabs. */
    fun pill(): androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = 380f,
        )
}
