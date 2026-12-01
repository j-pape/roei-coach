// Correspondeert met lab/src/drone/precheck.ts: eerlijke voorcontrole voor het bovenaanzicht (EXPERIMENTEEL, alleen skiff).
// Onder de drempels: "onzeker", geen hoeken tonen. Ploegen: nog niet betrouwbaar.
package nl.roeicoach.core.drone

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

enum class PrecheckLevel { OK, ONZEKER, PLOEG }

data class Precheck(val level: PrecheckLevel, val reasons: List<String>)

data class PrecheckInput(
    val pxPerM: Double,
    val validShare: Double,
    val coverage: Double,
    val seats: Int,
    val symmetry: Symmetry?,
    val spm: Double?,
    val spmAuto: Double?,
    val strokes: Int,
)

object DronePrecheck {
    const val MIN_PX_PER_M = 18.5 // ca. 19 px/m
    const val MIN_VALID_SHARE = 0.9
    const val MIN_COVERAGE = 0.85
    const val MAX_SYMMETRY_RMS_DEG = 12.0
    const val MAX_SYMMETRY_BIAS_DEG = 8.0
    const val MAX_SPM_DISAGREE = 1.0
    const val MIN_STROKES = 4

    const val CREW_TEXT = "Ploegen: nog niet betrouwbaar, zie opnamehandleiding."
    const val HEADING_LABEL = "Koersvastheid t.o.v. het beeld (drone volgt mee: sturen niet zichtbaar)"

    /** Hoeken worden ook bij "ok" met een benaderingsteken getoond: de handmeting gaf 3 tot 7 graden mediane fout (docs/fase-5b-drone.md). */
    const val ANGLE_PREFIX = "≈"

    /** Hulptekst in de app (opnamehandleiding). */
    val HELP_NL: List<String> = listOf(
        "Bovenaanzicht is experimenteel en werkt alleen voor een skiff.",
        "Vlieg recht boven de boot, camera loodrecht omlaag, de drone vliegt mee met de boeg ongeveer omhoog in beeld.",
        "Hoogte: 20 m of lager (liefst 10 tot 15 m). De boot moet minstens ca. 19 pixels per meter groot zijn; dat is bij 848 pixels breed een zichtveld van hooguit 45 m.",
        "Gebruik het originele bestand in 1080p of 4K en 60 beelden per seconde, niet een via WhatsApp doorgestuurde kopie.",
        "Zon hoog of bewolkt; geen lage zon, die geeft schaduw van de riemen op het water. Geen glans.",
        "Niet pannen of zoomen; houd de boot de hele opname in beeld.",
        "Ploegen (2x, 4x, 8+): nog niet betrouwbaar met deze opnames.",
    )

    private fun f0(x: Double) = String.format(Locale.ROOT, "%.0f", x)
    private fun f1(x: Double) = String.format(Locale.ROOT, "%.1f", x)

    fun assess(i: PrecheckInput): Precheck {
        if (i.seats > 1) return Precheck(PrecheckLevel.PLOEG, listOf(CREW_TEXT))
        val r = ArrayList<String>()
        if (i.pxPerM < MIN_PX_PER_M) r.add("te ver weg: ${f0(i.pxPerM)} px/m (minimaal ${ceil(MIN_PX_PER_M).toInt()})")
        if (i.validShare < MIN_VALID_SHARE) r.add("boot slechts op ${f0(i.validShare * 100)}% van de beelden gevonden (minimaal ${f0(MIN_VALID_SHARE * 100)}%)")
        if (i.coverage < MIN_COVERAGE) r.add("riemen slechts op ${f0(i.coverage * 100)}% van de beelden gemeten")
        if (i.strokes < MIN_STROKES) r.add("te weinig halen (${i.strokes})")
        val sym = i.symmetry
        if (sym == null) {
            r.add("geen symmetriecontrole mogelijk")
        } else {
            if (sym.rms > MAX_SYMMETRY_RMS_DEG) r.add("bak- en stuurboord wijken ${f0(sym.rms)} graden af (RMS)")
            if (abs(sym.meanDiff) > MAX_SYMMETRY_BIAS_DEG) r.add("systematisch verschil bak/stuurboord ${f0(sym.meanDiff)} graden (schaduw of scheve as?)")
        }
        if (i.spm == null || i.spmAuto == null) r.add("slagfrequentie niet te controleren")
        else if (abs(i.spm - i.spmAuto) > MAX_SPM_DISAGREE) r.add("slagfrequentie twee methoden: ${f1(i.spm)} en ${f1(i.spmAuto)}")
        return Precheck(if (r.isEmpty()) PrecheckLevel.OK else PrecheckLevel.ONZEKER, r)
    }
}
