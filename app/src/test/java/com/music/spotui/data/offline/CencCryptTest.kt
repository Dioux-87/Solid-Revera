package com.music.spotui.data.offline

import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSource
import android.net.Uri
import app.myspoti.extensions.AudioStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The CENC reading of an extension's stream: a fragment whose `senc` says its samples are
 * encrypted comes out clear (the key the answer carries, each sample's IV), a clear fragment
 * passes untouched, and a layout this does not know leaves the bytes as they are.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CencCryptTest {
    private val key = ByteArray(16) { (it + 1).toByte() }
    private val keyHex = (0 until 16).joinToString("") { String.format("%02x", key[it].toInt() and 0xFF) }

    @Test fun aTrackKeyIsTheThirtyTwoHexCharsOfTheKey() {
        assertArrayEquals(key, CencCrypt.key(keyHex))
        assertNull(CencCrypt.key(null))
        assertNull(CencCrypt.key("abc")) // too short
        assertNull(CencCrypt.key("zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz")) // not hex
    }

    @Test fun theEncryptedSamplesOfAFragmentComeOutClear() {
        val samples = listOf(10, 20, 5)
        val ivs = listOf(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), byteArrayOf(9, 9, 9, 9, 9, 9, 9, 9), byteArrayOf(7, 7, 7, 7, 7, 7, 7, 7))
        val plain = ByteArray(samples.fold(0) { a, s -> a + s }) { (it * 31 + 7).toByte() }
        val (moof, mdat) = fragment(samples, ivs, plain, pairLayout = false)
        val file = ftyp() + moof + mdat
        val moofStart = ftyp().size.toLong()

        val table = CencCrypt.table(moof, moofStart)
        assertNotNull(table)
        assertEquals(samples.size, table!!.sizes.size)
        assertArrayEquals(samples.toIntArray(), table.sizes)

        val clear = file.copyOf()
        val payloadStart = (moofStart + moof.size + 8).toInt()
        CencCrypt.Cursor(table, key, payloadStart.toLong())
            .crypt(clear, payloadStart, plain.size, payloadStart.toLong())
        val got = clear.copyOfRange(payloadStart, payloadStart + plain.size)
        assertArrayEquals(plain, got)
    }

    @Test fun theDurationAndSizePairsLayoutDecryptsToo() {
        val samples = listOf(16, 32)
        val ivs = listOf(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7), byteArrayOf(8, 8, 8, 8, 8, 8, 8, 8))
        val plain = ByteArray(48) { it.toByte() }
        val (moof, mdat) = fragment(samples, ivs, plain, pairLayout = true)
        val file = moof + mdat

        val table = CencCrypt.table(moof, 0)
        assertNotNull(table)
        val payloadStart = moof.size + 8
        val clear = file.copyOf()
        CencCrypt.Cursor(table!!, key, payloadStart.toLong())
            .crypt(clear, payloadStart, plain.size, payloadStart.toLong())
        assertArrayEquals(plain, clear.copyOfRange(payloadStart, payloadStart + plain.size))
    }

    @Test fun theTfhdDefaultSampleSizeLayoutDecryptsToo() {
        // Dolby E-AC-3 fragments: the trun carries no size lanes at all; every sample is the
        // tfhd's default_sample_size (one fixed-size frame after another).
        val size = 24
        val samples = listOf(size, size, size)
        val ivs = listOf(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), byteArrayOf(9, 9, 9, 9, 9, 9, 9, 9), byteArrayOf(7, 7, 7, 7, 7, 7, 7, 7))
        val plain = ByteArray(size * 3) { (it * 17 + 3).toByte() }
        val tfhdEac3 = box("tfhd", fullBox(0, 0x2003A) + be32(1) + be32(1) + be32(1536) + be32(size) + be32(0))
        fun trunNoLanes(dataOffset: Int) = box("trun", fullBox(0, 0x1) + be32(samples.size) + be32(dataOffset))
        val mdatSize = plain.size + 8
        val moofSize = box("moof", mfhd() + box("traf", tfhdEac3 + trunNoLanes(0) + senc(ivs))).size
        val moof = box("moof", mfhd() + box("traf", tfhdEac3 + trunNoLanes(moofSize + 8) + senc(ivs)))
        val file = moof + box("mdat", encrypt(plain, samples, ivs))

        val table = CencCrypt.table(moof, 0)
        assertNotNull(table)
        assertArrayEquals(samples.toIntArray(), table!!.sizes)
        val payloadStart = moof.size + 8
        val clear = file.copyOf()
        CencCrypt.Cursor(table, key, payloadStart.toLong())
            .crypt(clear, payloadStart, plain.size, payloadStart.toLong())
        assertArrayEquals(plain, clear.copyOfRange(payloadStart, payloadStart + plain.size))
    }

    @Test fun aFragmentWithoutSencIsClearAndUntouched() {
        val plain = ByteArray(64) { it.toByte() }
        val traf = box("traf", tfhd() + trun(listOf(64), 16, null, pairLayout = false))
        val moof = box("moof", mfhd() + traf)
        assertNull(CencCrypt.table(moof, 0))
    }

    @Test fun aLayoutThisDoesNotKnowLeavesTheBytesAlone() {
        // trun whose rows are neither count*4 nor count*8: unknown, so no table (played as it is).
        val body = fullBox(0, 0x1) + be32(2) + be32(16) + ByteArray(7) // 7 bytes left: no layout
        val traf = box("traf", tfhd() + box("trun", body) + senc(listOf(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), byteArrayOf(2, 2, 2, 2, 2, 2, 2, 2))))
        val moof = box("moof", mfhd() + traf)
        assertNull(CencCrypt.table(moof, 0))
    }

    @Test fun theWholeStreamReadsBackClearInOddSizedChunks() {
        val samples = listOf(10, 20, 5, 40)
        val ivs = (0 until 4).map { byteArrayOf(it.toByte(), 0, 0, 0, 0, 0, 0, 9) }
        val plain = ByteArray(samples.fold(0) { a, s -> a + s }) { (it * 13 + 1).toByte() }
        val (moof, mdat) = fragment(samples, ivs, plain, pairLayout = false)
        val clearFile = ftyp() + moof + mdat
        val encryptedFile = ftyp() + moof + encrypt(plain, samples, ivs)

        val source = CencCrypt.CencSource(FakeSource(encryptedFile), key, listOf("${ftyp().size}-${clearFile.size - 1}"))
        source.open(DataSpec.Builder().setUri(Uri.parse("ext://song")).build())
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64)
        while (true) {
            val n = source.read(buf, 0, buf.size)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        source.close()
        assertArrayEquals(clearFile, out.toByteArray())
    }

    @Test fun aReadThatStartsInsideAFragmentGoesBackToItsMoof() {
        val samples = listOf(10, 20, 5)
        val ivs = listOf(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), byteArrayOf(9, 9, 9, 9, 9, 9, 9, 9), byteArrayOf(7, 7, 7, 7, 7, 7, 7, 7))
        val plain = ByteArray(samples.fold(0) { a, s -> a + s }) { (it * 31 + 7).toByte() }
        val (moof, mdat) = fragment(samples, ivs, plain, pairLayout = false)
        val clearFile = ftyp() + moof + mdat
        val encryptedFile = ftyp() + moof + encrypt(plain, samples, ivs)
        val moofStart = ftyp().size
        val mid = moofStart + moof.size + 8 + 7 // inside the first sample: the cache stopped here

        val source = CencCrypt.CencSource(FakeSource(encryptedFile), key, listOf("$moofStart-${clearFile.size - 1}"))
        source.open(DataSpec.Builder().setUri(Uri.parse("ext://song")).setPosition(mid.toLong()).build())
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64)
        while (true) {
            val n = source.read(buf, 0, buf.size)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        source.close()
        assertArrayEquals(clearFile.copyOfRange(mid, clearFile.size), out.toByteArray())
    }

    @Test fun anAnswerKeepsItsTrackKey() {
        val stream = AudioStream.parse("""{"url":"https://x/y.mp4","trackKey":"$keyHex"}""")
        assertNotNull(stream)
        assertEquals(keyHex, stream!!.trackKey)
        val bad = AudioStream.parse("""{"url":"https://x/y.mp4","trackKey":"nope"}""")
        assertNull(bad!!.trackKey)
        assertNull(AudioStream.parse("""{"trackKey":"$keyHex"}""")) // no url: not an answer
        val ranges = AudioStream.parse("""{"url":"https://x/y.mp4","mediaRanges":["1316-2316977","nope","40-9"]}""")
        assertEquals(listOf("1316-2316977", "40-9"), ranges!!.mediaRanges)
    }

    /* --- building a fragment the way the provider writes it --- */

    private fun be32(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun fullBox(version: Int, flags: Int) =
        byteArrayOf(version.toByte(), (flags shr 16).toByte(), (flags shr 8).toByte(), flags.toByte())
    private fun box(type: String, body: ByteArray) = be32(body.size + 8) + type.toByteArray(Charsets.US_ASCII) + body
    private fun ftyp() = box("ftyp", "mp42".toByteArray() + be32(0) + "mp42isom".toByteArray())

    private fun mfhd() = box("mfhd", fullBox(0, 0) + be32(1))
    private fun tfhd() = box("tfhd", fullBox(0, 0x20000) + be32(1)) // base-data-offset is the moof's

    private fun trun(sizes: List<Int>, dataOffset: Int, durations: List<Int>?, pairLayout: Boolean): ByteArray {
        val rows = if (pairLayout) sizes.flatMapIndexed { i, s -> listOf(durations!![i], s) } else sizes
        val flags = 0x1 // data offset only: the sizes follow, as the provider writes them
        val body = fullBox(0, flags) + be32(sizes.size) + be32(dataOffset) +
            ByteArray(0).let { rows.fold(byteArrayOf()) { a, v -> a + be32(v) } }
        return box("trun", body)
    }

    private fun senc(ivs: List<ByteArray>): ByteArray =
        box("senc", fullBox(0, 0) + be32(ivs.size) + ivs.fold(byteArrayOf()) { a, iv -> a + iv })

    /** The moof (with its mdat's layout) and the mdat whose payload is [plain] encrypted. */
    private fun fragment(sizes: List<Int>, ivs: List<ByteArray>, plain: ByteArray, pairLayout: Boolean): Pair<ByteArray, ByteArray> {
        val mdatSize = plain.size + 8
        // data offset: the moof's own size + the mdat header; the moof's size depends on the trun
        // (the only part whose length varies), so build once with a placeholder and fix it up.
        val durations = sizes.map { 882 }
        val trunFixed = trun(sizes, 0, durations, pairLayout)
        val moofSize = (box("moof", mfhd() + box("traf", tfhd() + trunFixed + senc(ivs))).size)
        val dataOffset = moofSize + 8
        val traf = box("traf", tfhd() + trun(sizes, dataOffset, durations, pairLayout) + senc(ivs))
        val moof = box("moof", mfhd() + traf)
        require(moof.size == moofSize) { "moof size changed: ${moof.size} != $moofSize" }
        return moof to box("mdat", encrypt(plain, sizes, ivs))
    }

    private fun encrypt(plain: ByteArray, sizes: List<Int>, ivs: List<ByteArray>): ByteArray {
        val out = ByteArray(plain.size)
        var at = 0
        sizes.forEachIndexed { i, s ->
            val iv16 = ivs[i] + ByteArray(8)
            val c = Cipher.getInstance("AES/CTR/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv16))
            c.update(plain, at, s, out, at)
            at += s
        }
        return out
    }

    /** A source that answers in chunks of eleven bytes: box headers arrive split. */
    private class FakeSource(private val data: ByteArray) : DataSource {
        private var pos = 0
        override fun open(dataSpec: DataSpec): Long {
            pos = dataSpec.position.toInt()
            return data.size - pos
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= data.size) return -1
            val n = minOf(length, 11, data.size - pos)
            System.arraycopy(data, pos, buffer, offset, n)
            pos += n
            return n
        }

        override fun close() {}
        override fun getUri(): Uri? = null
    }
}
