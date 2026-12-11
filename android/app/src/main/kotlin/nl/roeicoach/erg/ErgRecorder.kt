package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.RawErgPacket
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.util.zip.GZIPOutputStream

/** Header line of a raw data log: who, which firmware, what the device can do, and the start times (phone clock and wall-clock time). */
data class ErgLogHeader(val deviceName: String, val kind: String, val firmware: String?, val capabilities: ErgCapabilities, val startPhoneNanos: Long, val startEpochMillis: Long, val appVersion: String = "")

/**
 * Writes ALL raw messages streaming to a gz-JSONL file (one JSON object per line). After every line the gzip stream is "sync-flushed" (and synchronised to disk at most every 2 s),
 * so after a crash or kill everything up to the last message can be read, even without a gzip trailer ([ErgLog.read] handles the truncated end).
 * The file consists of **concatenated gzip members** (each member is closed with a trailer after [MEMBER_LINES] lines or [MEMBER_MS] ms; concatenated members are valid gzip): only the
 * last member can be unfinished after a crash. Whoever shares the file while the recording is running uses [snapshotTo]: it closes the running member and copies, so standard tools (zcat, gzip -t) can read it.
 * Regels: `{"type":"header",...}`, `{"type":"packet","t":<phoneNanos>,"c":<id>,"d":"<hex>"}`, `{"type":"note","t":..,"text":..}`, `{"type":"info","t":..,"key":..,"value":..}`, `{"type":"end","t":..}`.
 * All methods are synchronised (callable from any thread). The path comes from the caller (storage in the session folder follows in step D).
 */
class ErgRecorder(file: File, header: ErgLogHeader, private val nowMs: () -> Long = System::currentTimeMillis) : AutoCloseable, ErgLogSink {
    var file: File = file
        private set
    private val fos: FileOutputStream
    private var gz: GZIPOutputStream? = null
    private var writer: OutputStreamWriter? = null
    private var memberStartMs = 0L
    private var memberLines = 0
    private var lastSync = 0L
    private var closed = false
    private var lastPhoneNanos = 0L
    override var packetCount = 0
        private set
    override val path: String get() = file.path

    init {
        file.parentFile?.mkdirs()
        fos = FileOutputStream(file)
        val caps = header.capabilities
        line(
            "{\"type\":\"header\",\"format\":1,\"device\":${q(header.deviceName)},\"kind\":${q(header.kind)},\"firmware\":${header.firmware?.let { q(it) } ?: "null"}," +
                "\"startPhoneNanos\":${header.startPhoneNanos},\"startEpochMillis\":${header.startEpochMillis},\"app\":${q(header.appVersion)}," +
                "\"capabilities\":{\"forceCurve\":${caps.forceCurve},\"strokeEvents\":${caps.strokeEvents},\"power\":${caps.power},\"strokeRate\":${caps.strokeRate}," +
                "\"heartRate\":${caps.heartRate},\"splitPace\":${caps.splitPace},\"dragFactor\":${caps.dragFactor},\"updateRateHz\":${caps.updateRateHz},\"syncMode\":${q(caps.syncMode.name)}}}",
        )
    }

    @Synchronized
    override fun write(p: RawErgPacket) {
        packetCount++; lastPhoneNanos = p.phoneNanos
        line("{\"type\":\"packet\",\"t\":${p.phoneNanos},\"c\":${p.characteristic},\"d\":\"${hex(p.bytes)}\"}")
    }

    /** Renames the file while it is open (Linux: the open stream just keeps writing). Returns false if it failed; `file` then stays the old path. */
    @Synchronized
    fun renameTo(target: File): Boolean {
        if (closed) return false
        target.parentFile?.mkdirs()
        val ok = file.renameTo(target)
        if (ok) file = target
        return ok
    }

    @Synchronized override fun note(phoneNanos: Long, text: String) = line("{\"type\":\"note\",\"t\":$phoneNanos,\"text\":${q(text)}}")
    @Synchronized override fun info(phoneNanos: Long, key: String, value: String) = line("{\"type\":\"info\",\"t\":$phoneNanos,\"key\":${q(key)},\"value\":${q(value)}}")

    /** Starts a new gzip member if needed. */
    private fun ensureMember() {
        if (writer != null) return
        val g = GZIPOutputStream(fos, 8192, true)
        gz = g
        writer = OutputStreamWriter(g, Charsets.UTF_8)
        memberStartMs = nowMs(); memberLines = 0
    }

    /** Closes the running gzip member (with trailer); the next message starts a new member. */
    private fun sealMember() {
        val w = writer ?: return
        try { w.flush(); gz?.finish(); fos.flush() } catch (_: IOException) {}
        writer = null; gz = null
    }

    @Synchronized
    private fun line(s: String) {
        if (closed) return
        try {
            ensureMember()
            val w = writer!!
            w.write(s); w.write("\n"); w.flush()
            memberLines++
            val now = nowMs()
            if (memberLines >= MEMBER_LINES || now - memberStartMs >= MEMBER_MS) sealMember()
            if (now - lastSync >= 2000) { fos.fd.sync(); lastSync = now }
        } catch (_: IOException) { /* disk full or gone: the recording continues, the log stops */ }
    }

    /**
     * Makes a valid gzip copy of the log as it is now (the running member is closed) for sharing while the recording is still running; the recording then just keeps writing to
     * its own file. Returns false if the copy failed.
     */
    @Synchronized
    fun snapshotTo(target: File): Boolean {
        sealMember()
        return try { target.parentFile?.mkdirs(); file.copyTo(target, overwrite = true); true } catch (_: IOException) { false }
    }

    override fun renameTo(target: String): Boolean = renameTo(File(target))
    override fun snapshotTo(target: String): Boolean = snapshotTo(File(target))

    @Synchronized
    override fun close() {
        if (closed) return
        line("{\"type\":\"end\",\"t\":$lastPhoneNanos}")
        closed = true
        sealMember()
        try { fos.close() } catch (_: IOException) {}
    }

    private fun hex(b: ByteArray): String { val sb = StringBuilder(b.size * 2); for (x in b) { val v = x.toInt() and 0xFF; sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 15]) }; return sb.toString() }

    companion object {
        const val MEMBER_LINES = 50
        const val MEMBER_MS = 1500L

        fun q(s: String): String {
            val sb = StringBuilder("\"")
            for (c in s) when {
                c == '"' -> sb.append("\\\""); c == '\\' -> sb.append("\\\\"); c == '\n' -> sb.append("\\n"); c == '\r' -> sb.append("\\r"); c == '\t' -> sb.append("\\t")
                c < ' ' -> sb.append("\\u%04x".format(c.code)); else -> sb.append(c)
            }
            return sb.append('"').toString()
        }
    }
}
