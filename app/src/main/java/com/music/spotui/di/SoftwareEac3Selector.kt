package com.music.spotui.di

import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import app.myspoti.host.android.AppLog

/**
 * The decoder/software choice for Dolby streams, as a pure rule (see [SoftwareEac3Selector]).
 */
internal object Eac3DecoderChoice {
    fun handlesMime(mime: String?): Boolean =
        mime == MimeTypes.AUDIO_E_AC3 || mime == MimeTypes.AUDIO_AC3 || mime == MimeTypes.AUDIO_E_AC3_JOC

    /**
     * A handled mime gets only its software decoders (the [all] list unchanged when the device
     * has none, or the mime is not handled): FLAC and everything else keep Media3's own order.
     */
    fun <T> select(mime: String?, all: List<T>, isSoftware: (T) -> Boolean): List<T> =
        if (!handlesMime(mime)) all else all.filter(isSoftware).ifEmpty { all }
}

/**
 * E-AC-3 (Dolby Atmos) and AC-3 decode in software here: a cyan Atmos track killed the app with
 * a native SIGSEGV inside the platform decoder (the tombstone's frames were Codec2's; reported
 * on v14, playback worked and then the process died). A native decoder crash takes the whole
 * app with it, so for these mimes only software decoders are offered (c2.android.eac3 on devices
 * that ship it, where they exist); anything else keeps the default selector untouched.
 */
@OptIn(UnstableApi::class)
object SoftwareEac3Selector : MediaCodecSelector {
    @Volatile private var said = false

    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean,
    ): List<MediaCodecInfo> {
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        if (!Eac3DecoderChoice.handlesMime(mimeType)) return all
        val chosen = Eac3DecoderChoice.select(mimeType, all) { it.softwareOnly }
        if (!said) {
            said = true
            runCatching {
                AppLog.d("eac3 decoders: using ${chosen.map { it.name }} of ${all.map { it.name }}")
            }
        }
        return chosen
    }
}
