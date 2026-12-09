package nl.roeicoach.sessions

import nl.roeicoach.ui.str
import android.content.Context
import nl.roeicoach.core.KPI_META
import nl.roeicoach.core.KpiUnit
import nl.roeicoach.core.SequenceFindingKind
import nl.roeicoach.core.SequenceStatement
import nl.roeicoach.core.SequenceTiming
import nl.roeicoach.core.SequenceVerdict
import nl.roeicoach.core.WEB_AXES
import nl.roeicoach.data.SessionDerived
import nl.roeicoach.data.StrokeDerived
import java.util.Locale
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.check_anchorMoves
import nl.roeicoach.shared.resources.check_catchTooOpen
import nl.roeicoach.shared.resources.check_fewMeasurements
import nl.roeicoach.shared.resources.check_hipNotMonotonic
import nl.roeicoach.shared.resources.check_legsNotExtended
import nl.roeicoach.shared.resources.check_legsUncertain
import nl.roeicoach.shared.resources.check_slideLong
import nl.roeicoach.shared.resources.check_slideShort
import nl.roeicoach.shared.resources.kpi_catchAfter
import nl.roeicoach.shared.resources.kpi_catchAll
import nl.roeicoach.shared.resources.kpi_catchBefore
import nl.roeicoach.shared.resources.kpi_driveSec
import nl.roeicoach.shared.resources.kpi_extractionMs
import nl.roeicoach.shared.resources.kpi_finishAfter
import nl.roeicoach.shared.resources.kpi_finishAll
import nl.roeicoach.shared.resources.kpi_finishBefore
import nl.roeicoach.shared.resources.kpi_legsExtPct
import nl.roeicoach.shared.resources.kpi_length
import nl.roeicoach.shared.resources.kpi_meanSpeed
import nl.roeicoach.shared.resources.kpi_peakPos
import nl.roeicoach.shared.resources.kpi_peakSpeed
import nl.roeicoach.shared.resources.kpi_placementMs
import nl.roeicoach.shared.resources.kpi_pressureBuild
import nl.roeicoach.shared.resources.kpi_pressureDecay
import nl.roeicoach.shared.resources.kpi_recoverSec
import nl.roeicoach.shared.resources.kpi_restShare
import nl.roeicoach.shared.resources.kpi_rhythm
import nl.roeicoach.shared.resources.kpi_seg_length
import nl.roeicoach.shared.resources.kpi_seg_mean
import nl.roeicoach.shared.resources.kpi_seg_peak
import nl.roeicoach.shared.resources.kpi_seg_peakPos
import nl.roeicoach.shared.resources.kpi_shareArms
import nl.roeicoach.shared.resources.kpi_shareLegs
import nl.roeicoach.shared.resources.kpi_shareTrunk
import nl.roeicoach.shared.resources.kpi_spm
import nl.roeicoach.shared.resources.kpig_arms
import nl.roeicoach.shared.resources.kpig_catch
import nl.roeicoach.shared.resources.kpig_finish
import nl.roeicoach.shared.resources.kpig_legs
import nl.roeicoach.shared.resources.kpig_rhythm
import nl.roeicoach.shared.resources.kpig_share
import nl.roeicoach.shared.resources.kpig_stroke
import nl.roeicoach.shared.resources.kpig_trunk
import nl.roeicoach.shared.resources.kpig_turn
import nl.roeicoach.shared.resources.kpih_arms
import nl.roeicoach.shared.resources.kpih_catch
import nl.roeicoach.shared.resources.kpih_finish
import nl.roeicoach.shared.resources.kpih_legs
import nl.roeicoach.shared.resources.kpih_rhythm
import nl.roeicoach.shared.resources.kpih_share
import nl.roeicoach.shared.resources.kpih_stroke
import nl.roeicoach.shared.resources.kpih_trunk
import nl.roeicoach.shared.resources.kpih_turn
import nl.roeicoach.shared.resources.rp_key_extraction
import nl.roeicoach.shared.resources.rp_key_legsext
import nl.roeicoach.shared.resources.rp_key_length
import nl.roeicoach.shared.resources.rp_key_peak
import nl.roeicoach.shared.resources.rp_key_placement
import nl.roeicoach.shared.resources.seq_arms_early
import nl.roeicoach.shared.resources.seq_drive_ok
import nl.roeicoach.shared.resources.seq_drive_unknown
import nl.roeicoach.shared.resources.seq_legs_before_arms
import nl.roeicoach.shared.resources.seq_legs_before_trunk
import nl.roeicoach.shared.resources.seq_none
import nl.roeicoach.shared.resources.seq_p_arms_early
import nl.roeicoach.shared.resources.seq_p_legs_before_arms
import nl.roeicoach.shared.resources.seq_p_legs_before_trunk
import nl.roeicoach.shared.resources.seq_p_trunk_early
import nl.roeicoach.shared.resources.seq_recovery_ok
import nl.roeicoach.shared.resources.seq_recovery_unknown
import nl.roeicoach.shared.resources.seq_trunk_early
import nl.roeicoach.shared.resources.seq_unsure
import nl.roeicoach.shared.resources.web_armsPeakPos
import nl.roeicoach.shared.resources.web_catchAll
import nl.roeicoach.shared.resources.web_finishAll
import nl.roeicoach.shared.resources.web_legsPeakPos
import nl.roeicoach.shared.resources.web_length
import nl.roeicoach.shared.resources.web_peakPos
import nl.roeicoach.shared.resources.web_pressureBuild
import nl.roeicoach.shared.resources.web_pressureDecay
import nl.roeicoach.shared.resources.web_recoverSec
import nl.roeicoach.shared.resources.web_trunkPeakPos

/** Kentallen per groep, in de volgorde van de tabel. */
val KPI_GROUPS: List<Pair<String, List<String>>> = listOf(
    "stroke" to listOf("length", "peakSpeed", "peakPos", "meanSpeed"),
    "rhythm" to listOf("spm", "driveSec", "recoverSec", "rhythm"),
    "catch" to listOf("pressureBuild", "catchAll", "catchBefore", "catchAfter"),
    "finish" to listOf("pressureDecay", "finishAll", "finishBefore", "finishAfter"),
    "share" to listOf("shareLegs", "shareTrunk", "shareArms", "restShare"),
    "legs" to listOf("legsLength", "legsPeak", "legsPeakPos", "legsMean", "legsExtPct"),
    "trunk" to listOf("trunkLength", "trunkPeak", "trunkPeakPos", "trunkMean"),
    "arms" to listOf("armsLength", "armsPeak", "armsPeakPos", "armsMean"),
    "turn" to listOf("placementMs", "extractionMs"),
)

private val KPI_LABEL = mapOf(
    "length" to Res.string.kpi_length, "peakSpeed" to Res.string.kpi_peakSpeed, "peakPos" to Res.string.kpi_peakPos, "meanSpeed" to Res.string.kpi_meanSpeed,
    "spm" to Res.string.kpi_spm, "driveSec" to Res.string.kpi_driveSec, "recoverSec" to Res.string.kpi_recoverSec, "rhythm" to Res.string.kpi_rhythm,
    "pressureBuild" to Res.string.kpi_pressureBuild, "catchAll" to Res.string.kpi_catchAll, "catchBefore" to Res.string.kpi_catchBefore, "catchAfter" to Res.string.kpi_catchAfter,
    "pressureDecay" to Res.string.kpi_pressureDecay, "finishAll" to Res.string.kpi_finishAll, "finishBefore" to Res.string.kpi_finishBefore, "finishAfter" to Res.string.kpi_finishAfter,
    "shareLegs" to Res.string.kpi_shareLegs, "shareTrunk" to Res.string.kpi_shareTrunk, "shareArms" to Res.string.kpi_shareArms,
    "legsLength" to Res.string.kpi_seg_length, "trunkLength" to Res.string.kpi_seg_length, "armsLength" to Res.string.kpi_seg_length,
    "legsPeak" to Res.string.kpi_seg_peak, "trunkPeak" to Res.string.kpi_seg_peak, "armsPeak" to Res.string.kpi_seg_peak,
    "legsPeakPos" to Res.string.kpi_seg_peakPos, "trunkPeakPos" to Res.string.kpi_seg_peakPos, "armsPeakPos" to Res.string.kpi_seg_peakPos,
    "legsMean" to Res.string.kpi_seg_mean, "trunkMean" to Res.string.kpi_seg_mean, "armsMean" to Res.string.kpi_seg_mean,
    "placementMs" to Res.string.kpi_placementMs, "extractionMs" to Res.string.kpi_extractionMs,
    "legsExtPct" to Res.string.kpi_legsExtPct, "restShare" to Res.string.kpi_restShare,
)

private val GROUP_LABEL = mapOf(
    "stroke" to Res.string.kpig_stroke, "rhythm" to Res.string.kpig_rhythm, "catch" to Res.string.kpig_catch, "finish" to Res.string.kpig_finish, "share" to Res.string.kpig_share,
    "legs" to Res.string.kpig_legs, "trunk" to Res.string.kpig_trunk, "arms" to Res.string.kpig_arms, "turn" to Res.string.kpig_turn,
)
private val GROUP_HELP = mapOf(
    "stroke" to Res.string.kpih_stroke, "rhythm" to Res.string.kpih_rhythm, "catch" to Res.string.kpih_catch, "finish" to Res.string.kpih_finish, "share" to Res.string.kpih_share,
    "legs" to Res.string.kpih_legs, "trunk" to Res.string.kpih_trunk, "arms" to Res.string.kpih_arms, "turn" to Res.string.kpih_turn,
)
private val WEB_LABEL = mapOf(
    "length" to Res.string.web_length, "catchAll" to Res.string.web_catchAll, "pressureBuild" to Res.string.web_pressureBuild, "legsPeakPos" to Res.string.web_legsPeakPos,
    "trunkPeakPos" to Res.string.web_trunkPeakPos, "armsPeakPos" to Res.string.web_armsPeakPos, "pressureDecay" to Res.string.web_pressureDecay, "finishAll" to Res.string.web_finishAll,
    "recoverSec" to Res.string.web_recoverSec, "peakPos" to Res.string.web_peakPos,
)

/** Teksten en getalweergave voor het overzicht en het PDF-rapport; één plek, zodat scherm en rapport hetzelfde zeggen. `meters` = lengtes in m (lengte roeier bekend) in plaats van T. */
class Texts(val ctx: Context, val torsoM: Double, val meters: Boolean) {
    fun s(id: org.jetbrains.compose.resources.StringResource, vararg a: Any): String = str(id, *a)
    fun kpiLabel(id: String): String = s(KPI_LABEL.getValue(id))
    /** Korte naam voor de kerngetallen: zonder eenheid tussen haakjes. */
    fun shortLabel(id: String): String = when (id) {
        "length" -> s(Res.string.rp_key_length)
        "peakSpeed" -> s(Res.string.rp_key_peak)
        "placementMs" -> s(Res.string.rp_key_placement)
        "extractionMs" -> s(Res.string.rp_key_extraction)
        "legsExtPct" -> s(Res.string.rp_key_legsext)
        else -> kpiLabel(id).substringBefore(" (")
    }
    fun groupLabel(g: String): String = s(GROUP_LABEL.getValue(g))
    fun groupHelp(g: String): String = s(GROUP_HELP.getValue(g))
    fun webLabel(id: String): String = s(WEB_LABEL.getValue(id))
    val webAxisLabels get() = WEB_AXES.map { webLabel(it.id) }

    fun unit(id: String): String = when (KPI_META.getValue(id).unit) {
        KpiUnit.T -> if (meters) "m" else "T"
        KpiUnit.TPerSec -> if (meters) "m/s" else "T/s"
        KpiUnit.Percent -> "%"
        KpiUnit.Sec -> "s"
        KpiUnit.Spm -> ""
        KpiUnit.Ms -> "ms"
    }

    /** Waarde van een kental in de gekozen eenheid, of "—" als die ontbreekt. Indicatieve kentallen krijgen een "≈" ervoor. */
    fun value(id: String, v: Double?): String {
        if (v == null) return "—"
        val meta = KPI_META.getValue(id)
        val x = if (meters && (meta.unit == KpiUnit.T || meta.unit == KpiUnit.TPerSec)) v * torsoM else v
        val txt = when (meta.unit) {
            KpiUnit.Percent -> String.format(Locale.US, "%.0f", x)
            KpiUnit.Spm -> String.format(Locale.US, "%.1f", x)
            KpiUnit.Ms -> String.format(Locale.US, "%.0f", x)
            else -> String.format(Locale.US, "%.2f", x)
        }.replace('.', ',')
        return (if (meta.indicative) "≈" else "") + txt
    }

    fun num(x: Double?, d: Int = 1): String = if (x == null) "—" else String.format(Locale.US, "%.${d}f", x).replace('.', ',')

    fun lengthUnit(): String = if (meters) "m" else "T"
    fun speedUnit(): String = if (meters) "m/s" else "T/s"
    fun lenValue(t: Double): Double = if (meters) t * torsoM else t

    /** Eén zin per afwijking, in coachtaal. */
    fun finding(kind: SequenceFindingKind, leadMs: Double, firm: Boolean): String {
        val ms = Math.round(leadMs / 10.0) * 10
        return when (kind) {
            SequenceFindingKind.TrunkBeforeLegs -> s(if (firm) Res.string.seq_trunk_early else Res.string.seq_p_trunk_early, ms)
            SequenceFindingKind.ArmsBeforeLegs -> s(if (firm) Res.string.seq_arms_early else Res.string.seq_p_arms_early, ms)
            SequenceFindingKind.LegsBeforeArms -> s(if (firm) Res.string.seq_legs_before_arms else Res.string.seq_p_legs_before_arms, ms)
            SequenceFindingKind.LegsBeforeTrunk -> s(if (firm) Res.string.seq_legs_before_trunk else Res.string.seq_p_legs_before_trunk, ms)
        }
    }

    /** Volledige volgorde-uitspraak voor een haal: drive en recover, met voorbehoud als de haal onzeker is. */
    fun sequenceLines(t: SequenceTiming): List<String> {
        val out = ArrayList<String>()
        if (t.statement == SequenceStatement.None) return listOf(s(Res.string.seq_none))
        // onzekere haal (of armen niet gemeten): geen uitspraak, alleen eerlijk melden
        if (t.statement == SequenceStatement.Tentative) return listOf(s(Res.string.seq_unsure))
        out.add(when (t.drive) {
            SequenceVerdict.Ok -> s(Res.string.seq_drive_ok)
            SequenceVerdict.Unknown -> s(Res.string.seq_drive_unknown)
            SequenceVerdict.Early -> t.driveFindings.joinToString("; ") { finding(it.kind, it.leadMs, it.firm) }
        })
        out.add(when (t.recovery) {
            SequenceVerdict.Ok -> s(Res.string.seq_recovery_ok)
            SequenceVerdict.Unknown -> s(Res.string.seq_recovery_unknown)
            SequenceVerdict.Early -> t.recoveryFindings.joinToString("; ") { finding(it.kind, it.leadMs, it.firm) }
        })
        return out
    }
}

/** Korte samenvatting van de volgorde over de hele sessie (aantal halen met kloppende drive- en recovery-volgorde). */
class SequenceCounts(val driveOk: Int, val driveEarly: Int, val driveUnknown: Int, val recoveryOk: Int, val recoveryEarly: Int, val recoveryUnknown: Int, val firm: Int)

fun sequenceCounts(d: SessionDerived): SequenceCounts {
    val t = d.strokes.mapNotNull { it.timing }.filter { it.statement == SequenceStatement.Firm }
    return SequenceCounts(
        t.count { it.drive == SequenceVerdict.Ok }, t.count { it.drive == SequenceVerdict.Early }, t.count { it.drive == SequenceVerdict.Unknown },
        t.count { it.recovery == SequenceVerdict.Ok }, t.count { it.recovery == SequenceVerdict.Early }, t.count { it.recovery == SequenceVerdict.Unknown },
        t.count { it.statement == SequenceStatement.Firm },
    )
}

fun StrokeDerived.reasonRes(id: String): org.jetbrains.compose.resources.StringResource? = when (id) {
    "slideShort" -> Res.string.check_slideShort
    "slideLong" -> Res.string.check_slideLong
    "legsNotExtended" -> Res.string.check_legsNotExtended
    "catchTooOpen" -> Res.string.check_catchTooOpen
    "hipNotMonotonic" -> Res.string.check_hipNotMonotonic
    "anchorMoves" -> Res.string.check_anchorMoves
    "fewMeasurements" -> Res.string.check_fewMeasurements
    "legsUncertain" -> Res.string.check_legsUncertain
    else -> null
}
