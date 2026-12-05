package nl.roeicoach.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.math.abs

// ---- JSON-hulpjes ----

operator fun JsonElement.get(key: String): JsonElement = jsonObject[key] ?: error("sleutel '$key' ontbreekt")
fun JsonElement.opt(key: String): JsonElement? = (this as? JsonObject)?.get(key)?.takeIf { it !is JsonNull }
fun JsonElement.arr(): JsonArray = jsonArray
fun JsonElement.dbl(): Double = (this as JsonPrimitive).double
fun JsonElement.dblOrNull(): Double? = if (this is JsonNull) null else (this as JsonPrimitive).double
fun JsonElement.int(): Int = (this as JsonPrimitive).int
fun JsonElement.bool(): Boolean = (this as JsonPrimitive).boolean
fun JsonElement.str(): String = (this as JsonPrimitive).content
fun JsonElement.strOrNull(): String? = if (this is JsonNull) null else (this as JsonPrimitive).content
fun JsonElement.ptOrNull(): Pt? = if (this is JsonNull) null else arr().let { Pt(it[0].dbl(), it[1].dbl()) }

object Golden {
    val CLIPS = listOf("J03", "J06", "J07", "31")
    private val json = Json

    fun load(id: String): JsonElement {
        val stream = Golden::class.java.getResourceAsStream("/golden/$id.json") ?: error("golden/$id.json ontbreekt in de testresources")
        return stream.use { json.parseToJsonElement(it.readBytes().toString(Charsets.UTF_8)) }
    }

    fun params(base: JsonElement): AnalysisParams {
        val b = base["boat"]
        val s = base["smoothing"]
        val sig = base["signals"]
        val st = base["strokes"]
        val c = st["cycle"]
        return AnalysisParams(
            boat = BoatParams(
                b["smoothingSigmaSec"].dbl(), b["minCoverage"].dbl(), b["maxBridgeSec"].dbl(), b["minStrokeOkFraction"].dbl(), b["nearEventFrames"].int(),
                b["anchorWindowSec"].dbl(), b["slideMinT"].dbl(), b["slideMaxT"].dbl(), b["finishKneeMinDeg"].dbl(), b["catchKneeMaxDeg"].dbl(),
                b["monotonicMin"].dbl(), b["ankleSpreadMaxT"].dbl(), b["minAnkleFrames"].int(),
            ),
            smoothing = OneEuroParams(s["minCutoffHz"].dbl(), s["beta"].dbl(), s["dCutoffHz"].dbl()),
            signals = SignalParams(sig["minVisibility"].dbl(), sig["side"].str().let { if (it == "auto") null else Side.of(it) }),
            strokes = StrokeParams(
                method = StrokeMethod.entries.first { it.id == st["method"].str() },
                cycle = CycleParams(
                    c["smoothingSigmaSec"].dbl(), c["periodWindowSec"].dbl(), c["periodHopSec"].dbl(), c["minSpm"].dbl(), c["maxSpm"].dbl(),
                    c["minAutocorr"].dbl(), c["hipWeight"].dbl(), c["kneeWeight"].dbl(), c["spacingTolerance"].dbl(), c["minProminence"].dbl(),
                    c["maxMissedBeats"].int(), c["catchOffsetSec"].dbl(), c["wristJumpTorsos"].dbl(), c["wristBelowKneeTorsos"].dbl(),
                    LegModelKind.entries.first { it.id == c["legModel"].str() }, c["finishWindowStart"].dbl(), c["finishWindowEnd"].dbl(),
                ),
                smoothingSigmaSec = st["smoothingSigmaSec"].dbl(), prominenceFraction = st["prominenceFraction"].dbl(),
                minProminence = st["minProminence"].dbl(), minStrokeSec = st["minStrokeSec"].dbl(), maxStrokeSec = st["maxStrokeSec"].dbl(),
                rollingStrokes = st["rollingStrokes"].int(),
            ),
        )
    }

    fun variant(p: AnalysisParams, method: StrokeMethod, legModel: LegModelKind): AnalysisParams =
        p.copy(strokes = p.strokes.copy(method = method, cycle = p.strokes.cycle.copy(legModel = legModel)))

    /** Frames uit het `input`-blok: ruwe landmarks (x, y, zichtbaarheid; z = 0) en het romp-volgresultaat. */
    fun rawFrames(input: JsonElement): List<RawFrame> = input["frames"].arr().map { f ->
        val boat = f.opt("boat")?.arr()?.let { BoatSample(it[0].dbl(), it[1].dbl(), it[2].int() == 1, it[3].int()) }
        val persons = f["persons"].arr().map { p ->
            val a = p.arr()
            List(a.size / 3) { k -> Landmark(a[3 * k].dbl(), a[3 * k + 1].dbl(), 0.0, a[3 * k + 2].dbl()) }
        }
        val tap = f.opt("tap")?.arr()?.let { BoatSample(it[0].dbl(), it[1].dbl(), it[2].int() == 1, it[3].int()) }
        RawFrame(f["i"].int(), f["t"].dbl(), persons, null, boat, tap)
    }

    /** Het getikte voetpunt (volledig-frame-pixels) uit het `input`-blok, of null als de clip geen bootpunt-metingen heeft. */
    fun footTap(input: JsonElement): Pt? = input.opt("footTap")?.let { Pt(it["x"].dbl(), it["y"].dbl()) }
}

/** Eén vergeleken grootheid: aantal vergelijkingen, grootste afwijking en aantal overschrijdingen van de tolerantie. */
class Quantity(val name: String, val tolerance: String) {
    var n = 0
    var maxDev = 0.0
    var maxAt = ""
    var fails = 0
    val examples = ArrayList<String>()

    fun fail(msg: String) {
        fails++
        if (examples.size < 4) examples.add(msg)
    }

    fun line(): String = "%-34s n=%-7d maxafw=%-10.3e tol=%-16s %s".format(name, n, maxDev, tolerance, if (fails == 0) "OK" else "FAALT ($fails)")
}

/** Verzamelt vergelijkingen per clip; schrijft aan het eind een rapport naar build/golden-report. */
class GoldenReport(val clip: String) {
    val quantities = LinkedHashMap<String, Quantity>()

    fun q(name: String, tolerance: String): Quantity = quantities.getOrPut(name) { Quantity(name, tolerance) }

    /** |a - b| <= abs + rel*|b|, afwijking gedeeld door `scale` (bijv. romplengte). */
    fun num(q: Quantity, where: String, actual: Double?, expected: Double?, abs: Double, rel: Double = 0.0, scale: Double = 1.0) {
        q.n++
        if (actual == null || expected == null) {
            if (actual != expected) q.fail("$where: ${actual} != ${expected}")
            return
        }
        if (actual.isNaN() && expected.isNaN()) return
        val dev = abs(actual - expected) / scale
        if (dev > q.maxDev) { q.maxDev = dev; q.maxAt = where }
        if (!(dev <= abs + rel * abs(expected) / scale)) q.fail("$where: $actual != $expected (afw ${"%.3e".format(dev)})")
    }

    fun exact(q: Quantity, where: String, actual: Any?, expected: Any?) {
        q.n++
        if (actual != expected) q.fail("$where: $actual != $expected")
    }

    fun failures(prefix: String): List<String> = quantities.values.filter { it.name.startsWith(prefix) && it.fails > 0 }.flatMap { q -> listOf("${q.name}: ${q.fails} afwijkingen") + q.examples.map { "   $it" } }

    fun text(prefix: String? = null): String =
        quantities.values.filter { prefix == null || it.name.startsWith(prefix) }.joinToString("\n") { it.line() }

    fun write() {
        val dir = File("build/golden-report")
        dir.mkdirs()
        File(dir, "$clip.txt").writeText("Golden-vergelijking clip $clip\n" + text() + "\n")
    }
}
