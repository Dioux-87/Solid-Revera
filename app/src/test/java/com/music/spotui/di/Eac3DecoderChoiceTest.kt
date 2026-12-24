package com.music.spotui.di

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The E-AC-3/AC-3 software-only choice (see SoftwareEac3Selector): a handled mime keeps only
 * the software decoders, with the full list as the fallback when a device has none; every
 * other mime (FLAC above all) is left exactly as Media3 ordered it.
 */
class Eac3DecoderChoiceTest {
    private val decoders = listOf(
        "c2.vendor.eac3" to false,
        "c2.android.eac3" to true,
        "OMX.qcom.eac3" to false,
    )

    @Test fun onlyEac3AndAc3AreHandled() {
        assertTrue(Eac3DecoderChoice.handlesMime("audio/eac3"))
        assertTrue(Eac3DecoderChoice.handlesMime("audio/eac3-joc"))
        assertTrue(Eac3DecoderChoice.handlesMime("audio/ac3"))
        assertFalse(Eac3DecoderChoice.handlesMime("audio/flac"))
        assertFalse(Eac3DecoderChoice.handlesMime("audio/mp4"))
        assertFalse(Eac3DecoderChoice.handlesMime(null))
    }

    @Test fun aHandledMimeKeepsOnlyTheSoftwareDecoders() {
        assertEquals(
            listOf("c2.android.eac3" to true),
            Eac3DecoderChoice.select("audio/eac3", decoders) { it.second },
        )
        assertEquals(
            listOf("c2.android.eac3" to true),
            Eac3DecoderChoice.select("audio/ac3", decoders) { it.second },
        )
    }

    @Test fun withoutASoftwareDecoderTheFullListStands() {
        val hardwareOnly = decoders.filter { !it.second }
        assertEquals(hardwareOnly, Eac3DecoderChoice.select("audio/eac3", hardwareOnly) { it.second })
    }

    @Test fun otherMimesAreUntouched() {
        assertEquals(decoders, Eac3DecoderChoice.select("audio/flac", decoders) { it.second })
        assertEquals(decoders, Eac3DecoderChoice.select(null, decoders) { it.second })
    }
}
