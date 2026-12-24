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
}
