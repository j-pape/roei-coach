package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.RawErgPacket
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.util.zip.GZIPOutputStream

/** Kopregel van een ruwe-datalog: wie, welke firmware, wat het apparaat kan, en de begintijden (telefoonklok en kloktijd). */
data class ErgLogHeader(val deviceName: String, val kind: String, val firmware: String?, val capabilities: ErgCapabilities, val startPhoneNanos: Long, val startEpochMillis: Long, val appVersion: String = "")

/**
 * Schrijft ALLE ruwe berichten streamend naar een gz-JSONL-bestand (één JSON-object per regel). Na elke regel wordt de gzip-stroom "sync-geflusht" (en maximaal elke 2 s naar schijf
 * gesynchroniseerd), dus bij een crash of kill is alles tot het laatste bericht uit te lezen, ook zonder gzip-staart ([ErgLog.read] vangt het afgebroken einde op).
 * Het bestand bestaat uit **aaneengesloten gzip-leden** (elk lid wordt na [MEMBER_LINES] regels of [MEMBER_MS] ms afgesloten met een staart; aaneengeschakelde leden zijn geldig gzip): alleen het
 * laatste lid kan na een crash onaf zijn. Wie het bestand deelt terwijl de opname loopt, gebruikt [snapshotTo]: sluit het lopende lid af en kopieert, zodat standaardtools (zcat, gzip -t) het lezen.
 * Regels: `{"type":"header",...}`, `{"type":"packet","t":<phoneNanos>,"c":<id>,"d":"<hex>"}`, `{"type":"note","t":..,"text":..}`, `{"type":"info","t":..,"key":..,"value":..}`, `{"type":"end","t":..}`.
 * Alle methoden zijn gesynchroniseerd (aanroepen vanaf elke thread). Het pad komt van de aanroeper (opslag in de sessiemap volgt in stap D).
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

    /** Hernoemt het bestand terwijl het open is (Linux: de open stroom schrijft gewoon door). Geeft false als het niet lukte; `file` blijft dan het oude pad. */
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

    /** Begint zo nodig een nieuw gzip-lid. */
    private fun ensureMember() {
        if (writer != null) return
        val g = GZIPOutputStream(fos, 8192, true)
        gz = g
        writer = OutputStreamWriter(g, Charsets.UTF_8)
        memberStartMs = nowMs(); memberLines = 0
    }

    /** Sluit het lopende gzip-lid af (met staart); het volgende bericht begint een nieuw lid. */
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
        } catch (_: IOException) { /* schijf vol of weg: de opname gaat door, de log houdt op */ }
    }

    /**
     * Maakt een geldige gzip-kopie van het log zoals het nu is (het lopende lid wordt afgesloten) voor het delen terwijl de opname nog loopt; de opname schrijft daarna gewoon door in
     * het eigen bestand. Geeft false als het kopiëren mislukte.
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
