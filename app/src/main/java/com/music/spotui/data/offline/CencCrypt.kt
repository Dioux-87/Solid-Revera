package com.music.spotui.data.offline

import android.util.Log
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The samples an `audio-source` answer's `trackKey` decrypts: CENC `cenc`, AES-128-CTR with one IV
 * per sample from the fragment's `senc`, whole samples (no subsample). Some files a provider
 * streams start clear and continue encrypted (the first fragments carry no `senc`); a [Table] is
 * the sample layout of one fragment, a [Cursor] turns a span of the file back into clear bytes, and
 * a [CencSource] reads an address through all of it so the cache below holds a file that plays
 * whole. Everything unusual — a layout this does not know, subsample flags, a bad key — leaves the
 * bytes as they are (a song that plays raw is better than one that fails to open), and nothing
 * here may throw out of a read.
 */
internal object CencCrypt {
    private const val TAG = "CencCrypt"

    /** Box types this reads, as their fourcc. */
    private const val TRAF = 0x74726166
    private const val TFHD = 0x74666864
    private const val TRUN = 0x7472756e
    private const val SENC = 0x73656e63

    /** Fragments over this are passed through unparsed (ClearStrip's rewrite cap, same value). */
    private const val MAX_MOOF = 8L * 1024 * 1024

    private fun log(message: String) = runCatching { Log.w(TAG, message) }

    /** The key of an answer's `trackKey` (32 hex chars), or null when there is none usable. */
    fun key(hex: String?): ByteArray? =
        hex?.takeIf { it.length == 32 && it.all { c -> c in "0123456789abcdefABCDEF" } }
            ?.let { s -> ByteArray(16) { i -> Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16).toByte() } }

    /**
     * The sample layout of the fragment whose moof is [moof] (the box's own bytes, starting at
     * [moofStart] in the file): null when it carries no `senc` (a clear fragment) or its boxes are
     * not the layout this knows (then its mdat is played as it is).
     */
    fun table(moof: ByteArray, moofStart: Long): Table? = try {
        var dataOffset: Long? = null // trun: where sample 0 is, from the moof when tfhd says so
        var fromMoof = false
        var defaultSize: Int? = null // tfhd: the size of every sample when the trun carries none
        var sizes: IntArray? = null
        var ivs: Array<ByteArray>? = null
        forEachBox(moof, 8, moof.size) { s, type, size ->
            if (type == TRAF) forEachBox(moof, s + 8, s + size) { s2, t2, sz2 ->
                val body = s2 + 8
                when (t2) {
                    TFHD -> {
                        val flags = be32(moof, body) and 0xFFFFFF
                        fromMoof = flags and 0x20000 != 0
                        // After version/flags and the track id, the optional fields in spec order.
                        var p = body + 8
                        if (flags and 0x1 != 0) p += 8 // base_data_offset
                        if (flags and 0x20000 != 0) p += 4 // sample_description_index
                        if (flags and 0x8 != 0) p += 4 // default_sample_duration
                        if (flags and 0x10 != 0) { defaultSize = be32(moof, p); p += 4 }
                    }
                    TRUN -> {
                        val flags = be32(moof, body) and 0xFFFFFF
                        val count = be32(moof, body + 4)
                        var p = body + 8
                        if (flags and 0x1 != 0) {
                            dataOffset = be32(moof, p).toLong()
                            p += 4
                        }
                        val remaining = s2 + sz2 - p
                        sizes = when {
                            remaining == count * 4 -> IntArray(count) { be32(moof, p + 4 * it) }
                            remaining == count * 8 -> IntArray(count) { be32(moof, p + 8 * it + 4) }
                            // No lanes at all (Dolby E-AC-3 fragments): tfhd's default sizes them all.
                            remaining == 0 && (defaultSize ?: 0) > 0 -> IntArray(count) { defaultSize!! }
                            else -> null // not the layout seen in practice: leave the bytes alone
                        }
                    }
                    SENC -> {
                        val flags = be32(moof, body) and 0xFFFFFF
                        if (flags and 0x6 == 0) { // whole-sample encryption only
                            val count = be32(moof, body + 4)
                            val ivLen = if (flags and 0x1 != 0) 16 else 8
                            val p = body + 8
                            if (p + count * ivLen <= moof.size && count > 0) {
                                ivs = Array(count) { i ->
                                    val raw = moof.copyOfRange(p + i * ivLen, p + (i + 1) * ivLen)
                                    if (raw.size == 16) raw else raw + ByteArray(16 - raw.size)
                                }
                            }
                        }
                    }
                }
            }
        }
        val sz = sizes
        val iv = ivs
        val offset = dataOffset
        if (sz != null && iv != null && sz.size == iv.size && sz.isNotEmpty() && sz.all { it > 0 }) {
            Table(offset?.let { (if (fromMoof) moofStart else 0L) + it }, sz, iv)
        } else null
    } catch (t: Throwable) {
        log("cenc: moof unreadable, its mdat plays as it is: $t")
        null
    }

    /** One fragment's samples: [sizes] bytes each with [ivs] to decrypt them, sample 0 at [dataOffset] (file offset, when given; else the mdat payload's start). */
    internal class Table(
        val dataOffset: Long?,
        val sizes: IntArray,
        val ivs: Array<ByteArray>,
    )

    /**
     * Decrypts, in order, the samples of one fragment's `mdat` (payload starting at [payloadStart]
     * in the file). Bytes outside the samples — the payload before them, a fragment that is clear —
     * pass untouched; a failure turns it off and leaves the rest as it is.
     */
    internal class Cursor(private val tbl: Table, key: ByteArray, payloadStart: Long) {
        private val secret = SecretKeySpec(key, "AES")
        private val sampleBase = tbl.dataOffset ?: payloadStart
        private val end = sampleBase + tbl.sizes.fold(0L) { a, s -> a + s }
        private var idx = -1
        private var curAbs = sampleBase
        private var left = 0
        private var cipher: Cipher? = null
        private var broken = false

        /** Turns the [len] bytes of [buf] at [off], which are the file's [abs, abs + len), back into clear bytes as far as they are samples. */
        fun crypt(buf: ByteArray, off: Int, len: Int, abs: Long) {
            if (broken || len <= 0) return
            try {
                var i = 0
                var a = abs
                while (i < len) {
                    if (a < sampleBase) { // the payload before the first sample: clear already
                        val j = minOf((len - i).toLong(), sampleBase - a).toInt()
                        i += j; a += j; continue
                    }
                    if (a >= end) break
                    while (a >= curAbs + left) next()
                    if (a > curAbs) { // a read started inside this sample: catch the cipher up
                        val skip = (a - curAbs).toInt()
                        cipher!!.update(ByteArray(skip))
                        left -= skip; curAbs = a
                    }
                    val take = minOf(len - i, (curAbs + left - a).toInt())
                    cipher!!.update(buf, off + i, take, buf, off + i)
                    left -= take; curAbs += take; i += take; a += take
                }
            } catch (t: Throwable) {
                broken = true
                log("cenc: decrypt failed, the rest plays as it is: $t")
            }
        }

        private fun next() {
            idx++
            val c = Cipher.getInstance("AES/CTR/NoPadding")
            c.init(Cipher.DECRYPT_MODE, secret, IvParameterSpec(tbl.ivs[idx]))
            cipher = c
            left = tbl.sizes[idx]
        }
    }

    private fun forEachBox(b: ByteArray, from: Int, until: Int, at: (Int, Int, Int) -> Unit) {
        var i = from
        while (i + 8 <= until && i + 8 <= b.size) {
            val size = be32(b, i)
            if (size < 8 || i + size > until || i + size > b.size) return
            at(i, be32(b, i + 4), size)
            i += size
        }
    }

    private fun be32(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    /**
     * An extension's address read through [inner]: the fragments its answer's `trackKey` encrypts
     * come out clear (the cache and the player below ClearStrip see clear bytes), the rest passes
     * through. A seek walks on from the position asked (the extractor seeks to fragment starts,
     * the `sidx` says where they are); anything unexpected turns the walk off for the rest of the
     * open and serves the bytes as they are.
     */
    @OptIn(UnstableApi::class)
    internal class CencSource(private val inner: DataSource, private val key: ByteArray, ranges: List<String>) : BaseDataSource(false) {
        private companion object {
            const val HDR = 0
            const val PASS = 1
            const val MOOF = 2
            const val MDAT = 3
        }

        /** The provider's fragment boundaries: a read that starts inside one goes back to its moof. */
        private val starts: LongArray
        private val ends: LongArray

        init {
            val s = ArrayList<Long>(ranges.size)
            val e = ArrayList<Long>(ranges.size)
            for (r in ranges) {
                val dash = r.indexOf('-')
                if (dash <= 0) continue
                val a = r.substring(0, dash).toLongOrNull() ?: continue
                val b = r.substring(dash + 1).toLongOrNull() ?: continue
                if (b >= a) { s.add(a); e.add(b) }
            }
            starts = s.toLongArray()
            ends = e.toLongArray()
        }

        /** File offset of the next byte [inner] will give. */
        private var pos = 0L
        private var phase = HDR
        private var hdr = ByteArray(16)
        private var hdrAt = 0
        private var hdrNeed = 8
        private var headLen = 8
        private var boxStart = 0L
        private var left = 0L
        private var moof = ByteArray(0)
        private var moofAt = 0
        private var table: Table? = null
        private var cursor: Cursor? = null
        private var broken = false
        private var said = false

        override fun open(dataSpec: DataSpec): Long {
            pos = dataSpec.position
            boxStart = pos
            phase = HDR
            hdrAt = 0
            hdrNeed = 8
            left = 0
            table = null
            cursor = null
            broken = false
            said = false
            // A read that starts inside a fragment (the cache stopped mid-file): take that
            // fragment's moof from where its range says it is, then carry on from here. A clear
            // fragment's moof has no `senc` (table null): the mdat then simply passes through.
            val hit = rangeOf(pos)
            if (hit >= 0 && starts[hit] < pos) {
                val moofBytes = readBoxAt(dataSpec, starts[hit], "moof")
                if (moofBytes != null) {
                    table = CencCrypt.table(moofBytes, starts[hit])
                    cursor = table?.let { Cursor(it, key, starts[hit] + moofBytes.size + 8) }
                    phase = MDAT
                    left = ends[hit] + 1 - pos
                }
            }
            val n = inner.open(dataSpec)
            transferStarted(dataSpec)
            return n
        }

        /** The fragment whose range holds [p], or -1 (the clear start of the file, a hole). */
        private fun rangeOf(p: Long): Int {
            for (i in starts.indices) if (p >= starts[i] && p <= ends[i]) return i
            return -1
        }

        /** The whole box of type [want] starting at [at], read on its own; null when it is not one. */
        private fun readBoxAt(from: DataSpec, at: Long, want: String): ByteArray? = try {
            val spec = from.buildUpon().setPosition(at).setLength(androidx.media3.common.C.LENGTH_UNSET.toLong()).build()
            inner.open(spec)
            try {
                val head = ByteArray(8)
                if (readFully(head) != 8) null else {
                    val size = be32(head, 0)
                    val type = String(head, 4, 4, Charsets.US_ASCII)
                    if (type != want || size < 8 || size > MAX_MOOF) null else {
                        val body = ByteArray(size - 8)
                        if (readFully(body) == body.size) head + body else null
                    }
                }
            } finally {
                runCatching { inner.close() }
            }
        } catch (t: Throwable) {
            null
        }

        private fun readFully(dst: ByteArray): Int {
            var at = 0
            while (at < dst.size) {
                val n = inner.read(dst, at, dst.size - at)
                if (n < 0) break
                at += n
            }
            return at
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val n = inner.read(buffer, offset, length)
            if (n > 0) {
                bytesTransferred(n)
                if (!broken) walk(buffer, offset, n)
                pos += n
            }
            return n
        }

        override fun close() {
            runCatching { inner.close() }
        }

        override fun getUri(): Uri? = inner.uri

        private fun fail(message: String) {
            broken = true
            if (!said) {
                said = true
                log("cenc: $message; the rest of this open plays as it is")
            }
        }

        /** Sorts the [n] bytes just read at [off] (the file's [pos, pos + n)) into boxes, decrypting what is samples. */
        private fun walk(buf: ByteArray, off: Int, n: Int) {
            var i = 0
            var at = pos
            while (i < n) {
                when (phase) {
                    HDR -> {
                        if (hdrAt == 0) boxStart = at
                        val need = minOf(hdrNeed - hdrAt, n - i)
                        System.arraycopy(buf, off + i, hdr, hdrAt, need)
                        hdrAt += need; i += need; at += need
                        if (hdrAt < hdrNeed) break
                        var size = be32(hdr, 0)
                        var head = 8
                        if (size == 1 && hdrNeed == 8) { // largesize: eight more header bytes
                            hdrNeed = 16
                            continue
                        }
                        if (size == 1) {
                            var big = 0L
                            for (k in 0 until 8) big = (big shl 8) or (hdr[8 + k].toLong() and 0xFF)
                            if (big > Int.MAX_VALUE) { fail("box over 2 GB"); return }
                            size = big.toInt()
                            head = 16
                        }
                        hdrAt = 0
                        hdrNeed = 8
                        headLen = head
                        val type = String(hdr, 4, 4, Charsets.US_ASCII)
                        val body = size.toLong() - head
                        when {
                            size == 0 -> { phase = PASS; left = Long.MAX_VALUE } // to the end of the file
                            size < head -> { fail("box of $size bytes"); return }
                            type == "moof" && body <= MAX_MOOF -> {
                                moof = ByteArray(body.toInt()); moofAt = 0; phase = MOOF; left = body
                            }
                            type == "moof" -> { fail("moof of $body bytes"); phase = PASS; left = body }
                            type == "mdat" -> {
                                phase = MDAT; left = body
                                cursor = table?.let { Cursor(it, key, at) }
                            }
                            else -> { phase = PASS; left = body }
                        }
                    }
                    PASS -> {
                        val take = minOf(left, (n - i).toLong()).toInt()
                        i += take; at += take; left -= take
                        if (left == 0L) phase = HDR
                    }
                    MOOF -> {
                        val take = minOf(left, (n - i).toLong()).toInt()
                        System.arraycopy(buf, off + i, moof, moofAt, take)
                        moofAt += take; i += take; at += take; left -= take
                        if (left == 0L) {
                            // [table] wants the whole box: its header is still in [hdr].
                            table = CencCrypt.table(hdr.copyOf(headLen) + moof, boxStart)
                            phase = HDR
                        }
                    }
                    MDAT -> {
                        val take = minOf(left, (n - i).toLong()).toInt()
                        cursor?.crypt(buf, off + i, take, at)
                        i += take; at += take; left -= take
                        if (left == 0L) phase = HDR
                    }
                }
            }
        }
    }
}
