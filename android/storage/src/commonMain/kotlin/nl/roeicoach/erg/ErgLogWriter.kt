package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.RawErgPacket
import nl.roeicoach.storage.Lock
import okio.BufferedSink
import okio.FileHandle
import okio.FileSystem
import okio.GzipSink
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer

/** Header line of a raw data log: who, which firmware, what the device can do, and the start times (phone clock and wall-clock time). */
data class ErgLogHeader(val deviceName: String, val kind: String, val firmware: String?, val capabilities: ErgCapabilities, val startPhoneNanos: Long, val startEpochMillis: Long, val appVersion: String = "")

/** A raw data log that is being written (Android: `ErgRecorder` on `java.util.zip`; iOS: [OkioErgRecorder]). Paths are text, so common code does not need a `File` for it. */
interface ErgLogSink {
    /** The current path of the file (changes after [renameTo]). */
    val path: String
    val packetCount: Int
    fun write(p: RawErgPacket)
    fun note(phoneNanos: Long, text: String)
    fun info(phoneNanos: Long, key: String, value: String)

    /** Renames the file while it is open; false if it did not work (the path then stays the old one). */
    fun renameTo(target: String): Boolean

    /** Makes a valid gzip copy of the log as it is now, for sharing while the recording is running. */
    fun snapshotTo(target: String): Boolean
    fun close()
}

/**
 * The text of the log lines (one JSON object per line), exactly the lines that the Android `ErgRecorder` writes:
 * `{"type":"header",...}`, `{"type":"packet","t":<phoneNanos>,"c":<id>,"d":"<hex>"}`, `{"type":"note","t":..,"text":..}`, `{"type":"info","t":..,"key":..,"value":..}`, `{"type":"end","t":..}`.
 */
object ErgLogLines {
    fun header(h: ErgLogHeader): String {
        val caps = h.capabilities
        return "{\"type\":\"header\",\"format\":1,\"device\":${q(h.deviceName)},\"kind\":${q(h.kind)},\"firmware\":${h.firmware?.let { q(it) } ?: "null"}," +
            "\"startPhoneNanos\":${h.startPhoneNanos},\"startEpochMillis\":${h.startEpochMillis},\"app\":${q(h.appVersion)}," +
            "\"capabilities\":{\"forceCurve\":${caps.forceCurve},\"strokeEvents\":${caps.strokeEvents},\"power\":${caps.power},\"strokeRate\":${caps.strokeRate}," +
            "\"heartRate\":${caps.heartRate},\"splitPace\":${caps.splitPace},\"dragFactor\":${caps.dragFactor},\"updateRateHz\":${caps.updateRateHz},\"syncMode\":${q(caps.syncMode.name)}}}"
    }

    fun packet(p: RawErgPacket): String = "{\"type\":\"packet\",\"t\":${p.phoneNanos},\"c\":${p.characteristic},\"d\":\"${hex(p.bytes)}\"}"
    fun note(phoneNanos: Long, text: String): String = "{\"type\":\"note\",\"t\":$phoneNanos,\"text\":${q(text)}}"
    fun info(phoneNanos: Long, key: String, value: String): String = "{\"type\":\"info\",\"t\":$phoneNanos,\"key\":${q(key)},\"value\":${q(value)}}"
    fun end(phoneNanos: Long): String = "{\"type\":\"end\",\"t\":$phoneNanos}"

    fun hex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) { val v = x.toInt() and 0xFF; sb.append(HEX[v ushr 4]).append(HEX[v and 15]) }
        return sb.toString()
    }

    fun q(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) when {
            c == '"' -> sb.append("\\\""); c == '\\' -> sb.append("\\\\"); c == '\n' -> sb.append("\\n"); c == '\r' -> sb.append("\\r"); c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append("\\u").append(c.code.toString(16).padStart(4, '0')); else -> sb.append(c)
        }
        return sb.append('"').toString()
    }

    private const val HEX = "0123456789abcdef"
}

/**
 * The raw data log on Okio (iOS; the same format and the same crash safety as the Android `ErgRecorder`): ALL raw messages streaming to a gz-JSONL file. After every line the gzip stream is
 * sync-flushed (so after a crash or kill everything up to the last message can be read, see [ErgLog.read]) and the file is synchronised to disk (`fsync`) at most every 2 s. The file consists
 * of **concatenated gzip members** (a member is closed with a trailer after [MEMBER_LINES] lines or [MEMBER_MS] ms); only the last member can be unfinished after a crash.
 * [snapshotTo] closes the running member and copies, so standard tools can read the copy while the recording keeps writing. All methods are safe to call from any thread.
 */
class OkioErgRecorder(private val fs: FileSystem, file: Path, header: ErgLogHeader, private val nowMs: () -> Long) : ErgLogSink {
    private val lock = Lock()
    private var file: Path = file
    private val handle: FileHandle
    private var gz: BufferedSink? = null
    private var memberStartMs = 0L
    private var memberLines = 0
    private var lastSync = 0L
    private var closed = false
    private var lastPhoneNanos = 0L
    override var packetCount = 0
        private set
    override val path: String get() = lock.withLock { file.toString() }

    init {
        file.parent?.let { fs.createDirectories(it) }
        handle = fs.openReadWrite(file)
        handle.resize(0) // a new log replaces an old file of the same name, like `FileOutputStream`
        line(ErgLogLines.header(header))
    }

    override fun write(p: RawErgPacket) = lock.withLock {
        packetCount++; lastPhoneNanos = p.phoneNanos
        line(ErgLogLines.packet(p))
    }

    override fun note(phoneNanos: Long, text: String) = lock.withLock { line(ErgLogLines.note(phoneNanos, text)) }
    override fun info(phoneNanos: Long, key: String, value: String) = lock.withLock { line(ErgLogLines.info(phoneNanos, key, value)) }

    /** Renames the file while it is open (the open handle keeps writing to the same file). Returns false if it failed; the path then stays the old one. */
    override fun renameTo(target: String): Boolean = lock.withLock {
        if (closed) return@withLock false
        val to = target.toPath()
        try {
            to.parent?.let { fs.createDirectories(it) }
            fs.atomicMove(file, to)
            file = to
            true
        } catch (_: IOException) { false }
    }

    override fun snapshotTo(target: String): Boolean = lock.withLock {
        sealMember()
        try {
            val to = target.toPath()
            to.parent?.let { fs.createDirectories(it) }
            if (fs.exists(to)) fs.delete(to)
            fs.copy(file, to)
            true
        } catch (_: IOException) { false }
    }

    override fun close() = lock.withLock {
        if (closed) return@withLock
        line(ErgLogLines.end(lastPhoneNanos))
        closed = true
        sealMember()
        try { handle.flush() } catch (_: IOException) {}
        try { handle.close() } catch (_: IOException) {}
    }

    /** Starts a new gzip member if needed. */
    private fun ensureMember(): BufferedSink {
        gz?.let { return it }
        val g = GzipSink(handle.appendingSink()).buffer()
        gz = g
        memberStartMs = nowMs(); memberLines = 0
        return g
    }

    /** Closes the running gzip member (with trailer); the next message starts a new member. */
    private fun sealMember() {
        val g = gz ?: return
        gz = null
        try { g.close() } catch (_: IOException) {} // writes the gzip trailer; the file handle itself stays open
    }

    private fun line(s: String) {
        if (closed) return
        try {
            val g = ensureMember()
            g.writeUtf8(s).writeUtf8("\n")
            g.flush() // sync flush of the deflater and write to the file
            memberLines++
            val now = nowMs()
            if (memberLines >= MEMBER_LINES || now - memberStartMs >= MEMBER_MS) sealMember()
            if (now - lastSync >= 2000) { handle.flush(); lastSync = now } // fsync
        } catch (_: IOException) { /* disk full or gone: the recording continues, the log stops */ }
    }

    companion object {
        const val MEMBER_LINES = 50
        const val MEMBER_MS = 1500L
    }
}
