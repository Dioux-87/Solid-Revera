package app.myspoti.host.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The native-crash record's readable lines (see LastExit.tombstoneLines): the signal, the abort
 * message and the crashed thread's header first, then the crashed thread's frames — not whatever
 * unrelated thread's frames happened to be stored first.
 */
class LastExitTest {
    /** Printable strings separated by a control byte, the way the record stores them. */
    private fun recordOf(vararg lines: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        lines.forEachIndexed { i, s ->
            if (i > 0) out.write(0)
            out.write(s.toByteArray(Charsets.US_ASCII))
        }
        return out.toByteArray()
    }

    @Test fun `the signal, header and first frames come first`() {
        val lines = LastExit.tombstoneLines(recordOf(
            "an unrelated thread waits in libfoo.so (bar+12)",
            "pid: 12, tid: 34, name: c2.decoder >>> com.music.spotui <<<",
            "signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0",
            "Abort message: 'the decoder died'",
            "#00 pc 0000000001 /system/lib64/libcodec.so (mapReadView+0x10)",
            "#01 pc 0000000002 /system/lib64/libmedia.so (decode+0x20)",
            "another thread in libart.so (Monitor::Wait)",
        ))
        assertTrue(lines[0], lines[0].contains("signal 11"))
        assertTrue(lines[1], lines[1].contains("Abort message"))
        assertTrue(lines[2], lines[2].contains("pid: 12"))
        assertTrue(lines[3], lines[3].startsWith("#00"))
        assertTrue(lines[4], lines[4].startsWith("#01"))
    }

    @Test fun `without a signal the matching strings still read in order`() {
        val lines = LastExit.tombstoneLines(recordOf(
            "first frame liba.so (one+1)",
            "second Abort message here",
            "tiny", // under six printable chars: dropped by the extraction
            "third frame libb.so (two+2)",
        ))
        assertEquals(3, lines.size)
        assertTrue(lines[0], lines[0].contains("Abort message"))
        assertTrue(lines[1], lines[1].contains("liba.so"))
        assertTrue(lines[2], lines[2].contains("libb.so"))
    }

    @Test fun `every line is capped at two hundred chars`() {
        val long = "libx.so (" + "f".repeat(400) + ")"
        val lines = LastExit.tombstoneLines(recordOf(long))
        assertEquals(listOf(long.take(200)), lines)
        assertFalse(lines[0].contains(">>>"))
    }

    /* --- the protobuf reading: field numbers are debuggerd's tombstone.proto --- */

    private fun v(value: Long): ByteArray {
        var rest = value
        val out = java.io.ByteArrayOutputStream()
        do {
            var b = (rest and 0x7F).toInt()
            rest = rest ushr 7
            if (rest != 0L) b = b or 0x80
            out.write(b)
        } while (rest != 0L)
        return out.toByteArray()
    }
    private fun vf(num: Int, value: Long) = v((num shl 3).toLong()) + v(value)
    private fun lf(num: Int, payload: ByteArray) = v(((num shl 3) or 2).toLong()) + v(payload.size.toLong()) + payload
    private fun sf(num: Int, s: String) = lf(num, s.toByteArray(Charsets.UTF_8))

    @Test fun `the crashed thread and its frames are read from the record`() {
        fun frame(func: String, file: String, off: Long): ByteArray =
            sf(4, func) + vf(2, 0x1234) + vf(5, off) + sf(6, file)
        fun thread(id: Long, name: String, frames: List<ByteArray>): ByteArray =
            vf(1, id) + sf(2, name) + frames.fold(ByteArray(0)) { a, f -> a + lf(4, f) }
        fun entry(id: Long, t: ByteArray) = lf(16, vf(1, id) + lf(2, t))

        val signal = vf(1, 11) + sf(2, "SIGSEGV") + vf(3, 1) + sf(4, "SEGV_MAPERR") + vf(8, 1) + vf(9, 0xDEAD)
        val waiting = thread(111, "Signal Catcher", listOf(frame("wait", "libart.so", 8)))
        val crashed = thread(4242, "c2.decoder", listOf(
            frame("mapReadView", "/system/lib64/libmedia.so", 0x20),
            frame("decodeFrame", "/system/lib64/libmedia.so", 0x99),
        ))
        val tombstone = vf(5, 999) + vf(6, 4242) + lf(10, signal) + sf(14, "something died") +
            entry(111, waiting) + entry(4242, crashed)

        val lines = LastExit.tombstoneCrashLines(tombstone)
        assertTrue(lines[0], lines[0].contains("signal 11 SIGSEGV"))
        assertTrue(lines[0], lines[0].contains("SEGV_MAPERR"))
        assertTrue(lines[0], lines[0].contains("fault 0xdead"))
        assertTrue(lines[0], lines[0].contains("c2.decoder"))
        assertTrue(lines[1], lines[1].contains("abort: something died"))
        assertTrue(lines[2], lines[2].contains("#0 mapReadView (/system/lib64/libmedia.so+0x20)"))
        assertTrue(lines[3], lines[3].contains("#1 decodeFrame"))
        assertFalse(lines.joinToString("\n").contains("Signal Catcher"))
    }
}
