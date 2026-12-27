package com.music.spotui.di

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.palette.graphics.Palette
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition

/**
 * Side of the cover decode for colours and the mesh gradient. Glide keys its decodes on the size,
 * so one size means the cover is decoded once for both.
 */
const val COVER_DECODE_PX = 128

class Palette {
    companion object {
        /** The tint when a cover gives none (none loaded). */
        val NEUTRAL = Color(0xFF2A2A2A)
        // Cover colours already computed (process-wide): a screen opening on a known
        // cover gets its colour in the first frame instead of popping in afterwards.
        private val colors = java.util.Collections.synchronizedMap(object : java.util.LinkedHashMap<String, Color>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?) = size > 200
        })
        fun cachedSecond(imageUrl: String): Color? = colors["2|$imageUrl"]
        fun cachedFirst(imageUrl: String): Color? = colors["1|$imageUrl"]

        /**
         * The current song's cover accent (the vivid swatch the Expressive player paints
         * with), published by whoever extracted it — the mini player or the player — so the
         * theme can carry the same colour to the selected bottom tab and the top pills.
         * Null when the track has no cover colour: the theme then keeps its dynamic scheme.
         */
        val coverAccentState = mutableStateOf<Color?>(null)

        fun publishCoverAccent(c: Color?) {
            // An accent that arrives transparent paints nothing (see vividAccent).
            coverAccentState.value = if (c != null && c.alpha > 0.9f) c else null
        }

        /**
         * The first colour carries white text and icons (the mini player, the player's gradient). A
         * cover with no dark swatch gave its dominant colour, a pale yellow or pink the white text
         * vanished on: darkened, same hue, until white reads on it.
         */
        internal fun readableUnderWhite(c: Color): Color {
            var out = c
            var t = 0f
            while (out.luminance() > MAX_TINT_LUMINANCE && t < 0.8f) {
                t += 0.05f
                out = androidx.compose.ui.graphics.lerp(c, Color.Black, t)
            }
            return out
        }

        /**
         * A cover colour made into an accent (the expressive player's vivid swatch): same hue,
         * saturation floored so muted covers still tint, brightness lifted to read on dark.
         * Built channel by channel with alpha 1: an accent that arrives transparent paints
         * nothing (reported: seek wave, badge and device glyph all vanished).
         */
        internal fun vividAccent(c: Color): Color {
            val hsv = FloatArray(3)
            android.graphics.Color.RGBToHSV((c.red * 255f).toInt(), (c.green * 255f).toInt(), (c.blue * 255f).toInt(), hsv)
            if (hsv[1] > 0.08f) hsv[1] = hsv[1].coerceAtLeast(0.5f)
            hsv[2] = hsv[2].coerceIn(0.58f, 0.88f)
            val argb = android.graphics.Color.HSVToColor(0xFF000000.toInt(), hsv)
            return Color(
                red = ((argb shr 16) and 0xFF) / 255f,
                green = ((argb shr 8) and 0xFF) / 255f,
                blue = (argb and 0xFF) / 255f,
                alpha = 1f,
            )
        }

        /** White on a colour of this luminance has a contrast ratio of about 5.5:1. */
        private const val MAX_TINT_LUMINANCE = 0.14f
    }

    fun extractFirstColorFromImageUrl(context: Context, imageUrl: String, onColorExtracted: (Color) -> Unit) {
        val key = "1|$imageUrl"
        colors[key]?.let { onColorExtracted(it); return }
        Glide.with(context)
            .asBitmap()
            .load(imageUrl)
            .override(COVER_DECODE_PX, COVER_DECODE_PX)
            .disallowHardwareConfig()
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    Palette.from(resource).generate { palette ->
                        // Not every cover has a dark vibrant swatch: without one the colour of the song
                        // before stayed (reported: the tint "doesn't change" between some songs).
                        val dominantColor = palette?.let { it.darkVibrantSwatch ?: it.darkMutedSwatch ?: it.dominantSwatch ?: it.vibrantSwatch }?.rgb
                        dominantColor?.let {
                            val argbColor = readableUnderWhite(Color(it or (0xFF shl 24)))
                            colors[key] = argbColor; onColorExtracted(argbColor)
                        }
                    }
                }

                override fun onLoadCleared(placeholder: Drawable?) {}

                // No cover (failed load): a neutral tint, never the song before's.
                override fun onLoadFailed(errorDrawable: Drawable?) { onColorExtracted(NEUTRAL) }
            })
    }
    fun extractSecondColorFromCoverUrl(context: Context, imageUrl: String, onColorExtracted: (Color) -> Unit) {
        val key = "2|$imageUrl"
        colors[key]?.let { onColorExtracted(it); return }
        Glide.with(context)
            .asBitmap()
            .load(imageUrl)
            .override(COVER_DECODE_PX, COVER_DECODE_PX)
            .disallowHardwareConfig()
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    // A palette needs no detail: 50 px keeps the scaling (and its allocation) small.
                    val scaledBitmap = Bitmap.createScaledBitmap(resource, 50, 50, true)

                    Palette
                        .from(scaledBitmap)
                        .generate { palette ->
                        val lightVibrantColor = palette?.let { it.mutedSwatch ?: it.darkMutedSwatch ?: it.dominantSwatch ?: it.vibrantSwatch }?.rgb
                        lightVibrantColor?.let {
                            val argbColor = Color(it or (0xFF shl 24))
                            colors[key] = argbColor; onColorExtracted(argbColor)
                        }
                    }
                }

                override fun onLoadCleared(placeholder: Drawable?) {}

                // No cover (failed load): a neutral tint, never the song before's.
                override fun onLoadFailed(errorDrawable: Drawable?) { onColorExtracted(NEUTRAL) }
            })
    }
}