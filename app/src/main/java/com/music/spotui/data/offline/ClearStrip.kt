package com.music.spotui.data.offline

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec

/**
 * An extension's streamed fMP4 (cyan-dl) is marked protected — `enca` sample entry, Widevine
 * `pssh`, per-fragment `senc`/`saiz`/`saio` — while its content is clear: the same files, remuxed
 * to plain FLAC by the downloads, play at full volume. The player would take the marking for real
 * DRM (there is no license to get) and play the stream near-silently. Here each `moov` and `moof`
 * (small boxes) is read whole and its DRM box types are renamed away in place — same sizes, every
 * offset untouched — so the extractor sees the clear file it is. Every open of such a stream is
 * walked: a seek lands on a box boundary (the extractor's own index points at moof starts), so
 * the markings are stripped there too — passing a mid-file open through left the
 * `senc`/`saiz`/`saio` markers for the extractor to trip on. A read that is not at a boundary
 * degrades at the first header that is not a box and goes out untouched.
 */
@UnstableApi
internal class ClearStrip(private val upstream: DataSource) : BaseDataSource(false) {

    /** A box whose bytes were rewritten, served from here. */
    private var ready: ByteArray? = null
    private var readyAt = 0
    /** Bytes of a pass-through box body still to come. */
    private var bodyLeft = 0L
    /** A size-0 box: everything left belongs to it. */
    private var toEof = false
    private var walking = false
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        // Only an extension's stream (ext://) carries the false marking; anything else passes.
        // Walked at every position: a mid-file seek still meets moov/moof boxes to strip.
        walking = dataSpec.uri.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME
        app.myspoti.host.android.AppLog.d("clearstrip: open pos=${dataSpec.position} walk=$walking")
        ready = null; readyAt = 0; bodyLeft = 0; toEof = false
        val left = upstream.open(dataSpec)
        opened = true
        transferStarted(dataSpec)
        return left
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        ready?.let { r ->
            val n = minOf(length, r.size - readyAt)
            System.arraycopy(r, readyAt, buffer, offset, n)
            readyAt += n
            if (readyAt >= r.size) { ready = null; readyAt = 0 }
            bytesTransferred(n)
            return n
        }
        if (!walking || toEof) return direct(buffer, offset, length)
        if (bodyLeft > 0) {
            val n = direct(buffer, offset, minOf(length.toLong(), bodyLeft).toInt())
            if (n > 0) bodyLeft -= n
            return n
        }
        // At a box boundary: the header is read and ALWAYS handed back out with its body — the
        // extractor must see every byte in its original place; only fourccs inside moov/moof
        // change. A header that is not a box (raw ADTS, a lying server) ends the walk and the
        // rest of the stream goes out untouched instead of killing playback.
        val head = header() ?: return -1
        var size = readInt(head, 0)
        val type = String(head, 4, 4, Charsets.US_ASCII)
        if (size == 1) { // 64-bit size: the extended size follows the type
            val ext = header() ?: return -1
            val big = (readInt(ext, 0).toLong() shl 32) or (readInt(ext, 4).toLong() and 0xffffffffL)
            val bodyOf = big - 16
            if (type in REWRITE && bodyOf in 1..MAX_REWRITE) {
                val body = ByteArray(bodyOf.toInt())
                if (!fill(body)) return -1
                serve(head + ext + strip(type, body))
                return read(buffer, offset, length)
            }
            serve(head + ext)
            bodyLeft = bodyOf
            return read(buffer, offset, length)
        }
        if (size == 0) { serve(head); toEof = true; return read(buffer, offset, length) }
        if (size < 8) { serve(head); toEof = true; return read(buffer, offset, length) }
        val bodyOf = size - 8L
        if (type in REWRITE && bodyOf in 1..MAX_REWRITE) {
            val body = ByteArray(bodyOf.toInt())
            if (!fill(body)) return -1
            serve(head + strip(type, body))
            return read(buffer, offset, length)
        }
        serve(head)
        bodyLeft = bodyOf
        return read(buffer, offset, length)
    }

    /** Reads exactly [b] from upstream; false at the end of the input. Not counted here: these
     *  bytes reach the caller through [serve] and are counted when served. */
    private fun fill(b: ByteArray): Boolean {
        var at = 0
        while (at < b.size) {
            val n = upstream.read(b, at, b.size - at)
            if (n < 0) return false
            at += n
        }
        return true
    }

    /** The next box header (8 bytes), or null at the end of the input. */
    private fun header(): ByteArray? {
        val h = ByteArray(8)
        return if (fill(h)) h else null
    }

    private fun direct(buffer: ByteArray, offset: Int, length: Int): Int {
        val n = upstream.read(buffer, offset, length)
        if (n > 0) bytesTransferred(n)
        return n
    }

    private fun serve(b: ByteArray) { ready = b; readyAt = 0 }

    /** Renames the DRM box types of one `moov`/`moof`, descending only where they live. */
    private fun strip(top: String, b: ByteArray): ByteArray {
        try {
            if (top == "moov") {
                boxes(b, 0, b.size) { t, s, e ->
                    when (t) {
                        "pssh" -> rename(b, s, "xssh")
                        "trak" -> trak(b, s + 8, e)
                    }
                }
            } else {
                boxes(b, 0, b.size) { t, s, e ->
                    when (t) {
                        "pssh" -> rename(b, s, "xssh")
                        "traf" -> boxes(b, s + 8, e) { t2, s2, _ ->
                            when (t2) {
                                "senc" -> rename(b, s2, "xenc")
                                "saiz" -> rename(b, s2, "xaiz")
                                "saio" -> rename(b, s2, "xaio")
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            // A shape this walker does not know: the box goes out as it came.
            app.myspoti.host.android.AppLog.d("clearstrip: keep $top as-is (${e.javaClass.simpleName})")
        }
        return b
    }

    /** trak → mdia → minf → stbl → stsd → the sample entry: `enca` becomes its clear `fLaC`. */
    private fun trak(b: ByteArray, from: Int, to: Int) {
        level(b, from, to, "mdia") { s, e ->
            level(b, s, e, "minf") { s2, e2 ->
                level(b, s2, e2, "stbl") { s3, e3 ->
                    level(b, s3, e3, "stsd") { s4, e4 ->
                        // s4 is the body: version/flags + entry_count, then the entries.
                        boxes(b, s4 + 8, e4) { t, s5, e5 ->
                            if (t == "enca") {
                                rename(b, s5, "fLaC")
                                boxes(b, s5 + 36, e5) { t2, s6, _ ->
                                    if (t2 == "sinf") rename(b, s6, "xinf")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** The single child of [from]..[to] named [want], fed with its body. */
    private inline fun level(b: ByteArray, from: Int, to: Int, want: String, use: (Int, Int) -> Unit) {
        boxes(b, from, to) { t, s, e -> if (t == want) use(s + 8, e) }
    }

    /** The direct child boxes of one box body, in order. */
    private inline fun boxes(b: ByteArray, from: Int, to: Int, fn: (type: String, start: Int, end: Int) -> Unit) {
        var i = from
        while (i + 8 <= to) {
            var size = readInt(b, i)
            if (size == 0) size = to - i
            if (size < 8 || i + size > to) return
            fn(String(b, i + 4, 4, Charsets.US_ASCII), i, i + size)
            i += size
        }
    }

    /** The box's fourcc at [at], a same-length rename (sizes and offsets never change). */
    private fun rename(b: ByteArray, at: Int, to: String) {
        if (at + 8 <= b.size) for (k in 0..3) b[at + 4 + k] = to[k].code.toByte()
    }

    private fun readInt(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xff) shl 24) or ((b[at + 1].toInt() and 0xff) shl 16) or
            ((b[at + 2].toInt() and 0xff) shl 8) or (b[at + 3].toInt() and 0xff)

    override fun getUri(): Uri? = upstream.uri

    override fun close() {
        if (opened) { transferEnded(); opened = false }
        runCatching { upstream.close() }
        ready = null
    }

    /** The media source factory of [upstream], stripping the DRM marking of extension streams. */
    class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = ClearStrip(upstream.createDataSource())
    }

    companion object {
        private const val MAX_REWRITE = 8L * 1024 * 1024
        private val REWRITE = setOf("moov", "moof")
    }
}
