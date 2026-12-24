package app.myspoti.host.android

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File

/**
 * How the app last ended, put back in the diagnostic report of the next run: the report lives in
 * memory and died with the process, so a crash or a freeze ("app isn't responding") left nothing
 * to read (reported: crashes while typing in a playlist's search, with an empty report after).
 *
 * - A Kotlin/Java crash: its stack, written to storage by the default handler before Android ends
 *   the app, read and deleted at the next start.
 * - A freeze Android ended (ANR) or a native crash: Android's own record of the exit (API 30+),
 *   with the main thread's stack for an ANR.
 *
 * Release builds rename the app's classes: the build's mapping file reads them back.
 */
object LastExit {
    private const val FILE = "last_crash.txt"
    private const val PREFS = "last_exit"
    private const val SEEN = "seen_at"

    /** Called first thing at start: records crashes from now on, reports the last exit. */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val text = buildString {
                    append("crash on ").append(thread.name).append(": ").append(error.toString()).append('\n')
                    error.stackTrace.take(40).forEach { append("  at ").append(it.toString()).append('\n') }
                    generateSequence(error.cause) { it.cause }.take(3).forEach { c ->
                        append("caused by ").append(c.toString()).append('\n')
                        c.stackTrace.take(15).forEach { append("  at ").append(it.toString()).append('\n') }
                    }
                }
                File(app.filesDir, FILE).writeText(text)
            }
            previous?.uncaughtException(thread, error)
        }
        runCatching { reportCrashFile(app) }
        runCatching { reportExitInfo(app) }
    }

    private fun reportCrashFile(context: Context) {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return
        AppLog.d("previous run crashed:")
        f.readLines().take(60).forEach { AppLog.d("  $it") }
        f.delete()
    }

    private fun reportExitInfo(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getLong(SEEN, 0L)
        val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 5).filter { it.timestamp > seen }
        exits.maxOfOrNull { it.timestamp }?.let { prefs.edit().putLong(SEEN, it).apply() }
        for (e in exits.sortedBy { it.timestamp }) {
            val reason = when (e.reason) {
                ApplicationExitInfo.REASON_ANR -> "not responding (ANR)"
                ApplicationExitInfo.REASON_CRASH -> "crash"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
                ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> continue
                ApplicationExitInfo.REASON_EXIT_SELF, ApplicationExitInfo.REASON_SIGNALED -> continue
                else -> "reason ${e.reason}"
            }
            val at = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(e.timestamp))
            AppLog.d("previous exit at $at: $reason${e.description?.let { " ($it)" } ?: ""}")
            // An ANR's trace: the main thread's stack is what was holding it.
            if (e.reason == ApplicationExitInfo.REASON_ANR) runCatching {
                val trace = e.traceInputStream?.bufferedReader()?.use { it.readText() } ?: return@runCatching
                val main = trace.substringAfter("\"main\"", "").lineSequence().take(30).toList()
                main.forEach { AppLog.d("  $it") }
            }
            // A native crash's record is Android's tombstone (a protobuf): its readable strings, the
            // abort message, the signal and the stack's libraries and functions, say where it was
            // (dev 3135 crashed natively and the report had nothing but "native crash").
            if (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) runCatching {
                val bytes = e.traceInputStream?.use { it.readBytes() } ?: return@runCatching
                tombstoneLines(bytes).forEach { AppLog.d("  $it") }
            }
        }
    }

    /**
     * The tombstone's printable strings worth reading, in the order that answers "what died":
     * the signal and abort message, the header with the crashed thread's name, then the first
     * (crashed thread's) frames, then whatever else matches. Without the order the signal drowned
     * below unrelated threads' frames (reported: an E-AC-3 decoder crash whose report was a jumble
     * of wait frames). No parsing of the protobuf: its strings are stored as they are.
     */
    internal fun tombstoneLines(bytes: ByteArray): List<String> {
        val strings = ArrayList<String>()
        val cur = StringBuilder()
        fun flush() { if (cur.length >= 6) strings += cur.toString(); cur.setLength(0) }
        for (b in bytes) { val c = b.toInt() and 0xff; if (c in 0x20..0x7e) cur.append(c.toChar()) else flush() }
        flush()
        val wanted = Regex("abort|signal|SIG[A-Z]+|JNI|Exception|Error|\\.so\\b|\\.apk|java_|Java_|onnx|art::", RegexOption.IGNORE_CASE)
        val signal = strings.filter { it.contains("signal ", true) || it.contains("abort message", true) }
        val header = strings.filter { it.contains(">>>") } // pid, tid and the crashed thread's name
        // Strings after the signal line are the crashed thread's frames first (the record's order).
        val fromSignal = strings.indexOfFirst { it.contains("signal ", true) }
        val frames = (if (fromSignal >= 0) strings.drop(fromSignal + 1) else strings)
            .filter { wanted.containsMatchIn(it) }.take(8)
        val rest = strings.filter { wanted.containsMatchIn(it) }
        return (signal + header + frames + rest).distinct().take(28).map { it.take(200) }
    }

    /** A minimal protobuf wire reader: just enough to walk a tombstone's fields. */
    private class Wire(private val b: ByteArray) {
        var p = 0
        fun varint(): Long {
            var r = 0L
            var s = 0
            while (p < b.size) {
                val x = b[p++].toInt() and 0xFF
                r = r or ((x and 0x7F).toLong() shl s)
                if (x and 0x80 == 0) return r
                s += 7
                if (s > 63) break
            }
            return r
        }
        fun delimited(): ByteArray {
            val n = varint().toInt()
            if (n < 0 || p + n > b.size) { p = b.size; return ByteArray(0) }
            val out = b.copyOfRange(p, p + n); p += n; return out
        }
        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> p = minOf(b.size, p + 8)
                2 -> delimited()
                5 -> p = minOf(b.size, p + 4)
                else -> p = b.size
            }
        }
    }

    private fun wireFields(b: ByteArray, handle: (Int, Int, Wire) -> Unit) {
        val w = Wire(b)
        while (w.p < b.size) {
            val tag = w.varint()
            handle((tag shr 3).toInt(), (tag and 7).toInt(), w)
        }
    }

    /**
     * The tombstone read as the protobuf it is (system/core debuggerd/tombstone.proto): the
     * signal, the abort message and the crashed thread's own backtrace — the thread whose id the
     * record's tid names. Field numbers are that schema's; an unknown shape throws and the caller
     * falls back to [tombstoneLines].
     */
    internal fun tombstoneCrashLines(bytes: ByteArray): List<String> {
        var tid = -1L
        var signo = -1L
        var signame = ""
        var sigcode = -1L
        var codeName = ""
        var fault = -1L
        var abort = ""
        val threads = HashMap<Long, Pair<String, List<String>>>()
        wireFields(bytes) { num, wire, w ->
            when (num) {
                6 -> if (wire == 0) tid = w.varint() else w.skip(wire)
                14 -> if (wire == 2) abort = String(w.delimited(), Charsets.UTF_8) else w.skip(wire)
                10 -> if (wire == 2) wireFields(w.delimited()) { n2, w2, r ->
                    when (n2) {
                        1 -> if (w2 == 0) signo = r.varint() else r.skip(w2)
                        2 -> if (w2 == 2) signame = String(r.delimited(), Charsets.UTF_8) else r.skip(w2)
                        3 -> if (w2 == 0) sigcode = r.varint() else r.skip(w2)
                        4 -> if (w2 == 2) codeName = String(r.delimited(), Charsets.UTF_8) else r.skip(w2)
                        9 -> if (w2 == 0) fault = r.varint() else r.skip(w2)
                        else -> r.skip(w2)
                    }
                } else w.skip(wire)
                16 -> if (wire == 2) { // threads map entry: 1 = the thread's id, 2 = the thread
                    var key = -1L
                    var value: ByteArray? = null
                    wireFields(w.delimited()) { n2, w2, r ->
                        when (n2) {
                            1 -> if (w2 == 0) key = r.varint() else r.skip(w2)
                            2 -> if (w2 == 2) value = r.delimited() else r.skip(w2)
                            else -> r.skip(w2)
                        }
                    }
                    val vb = value
                    if (key >= 0 && vb != null) threads[key] = parseThread(vb)
                } else w.skip(wire)
                else -> w.skip(wire)
            }
        }
        val (threadName, frames) = threads[tid] ?: ("" to emptyList())
        val out = ArrayList<String>()
        out += buildString {
            append("signal ").append(signo).append(' ').append(signame)
            if (codeName.isNotEmpty()) append(" (").append(sigcode).append(' ').append(codeName).append(')')
            if (fault >= 0) append(" fault 0x").append(java.lang.Long.toHexString(fault))
            if (threadName.isNotEmpty()) append(" thread '").append(threadName).append("' tid ").append(tid)
        }
        if (abort.isNotEmpty()) out += "abort: $abort"
        frames.take(10).forEachIndexed { i, f -> out += "  #$i $f" }
        return out
    }

    private fun parseThread(b: ByteArray): Pair<String, List<String>> {
        var name = ""
        val frames = ArrayList<String>()
        wireFields(b) { num, wire, w ->
            when (num) {
                2 -> if (wire == 2) name = String(w.delimited(), Charsets.UTF_8) else w.skip(wire)
                4 -> if (wire == 2) frames += parseFrame(w.delimited()) else w.skip(wire)
                else -> w.skip(wire)
            }
        }
        return name to frames
    }

    private fun parseFrame(b: ByteArray): String {
        var pc = -1L
        var func = ""
        var off = -1L
        var file = ""
        wireFields(b) { num, wire, w ->
            when (num) {
                2 -> if (wire == 0) pc = w.varint() else w.skip(wire)
                4 -> if (wire == 2) func = String(w.delimited(), Charsets.UTF_8) else w.skip(wire)
                5 -> if (wire == 0) off = w.varint() else w.skip(wire)
                6 -> if (wire == 2) file = String(w.delimited(), Charsets.UTF_8) else w.skip(wire)
                else -> w.skip(wire)
            }
        }
        val where = StringBuilder()
        if (func.isNotEmpty()) where.append(func)
        if (file.isNotEmpty()) {
            if (where.isNotEmpty()) where.append(' ')
            where.append('(').append(file)
            if (off > 0) where.append("+0x").append(java.lang.Long.toHexString(off))
            where.append(')')
        }
        if (where.isEmpty()) where.append("pc 0x").append(java.lang.Long.toHexString(pc))
        return where.toString()
    }
}
