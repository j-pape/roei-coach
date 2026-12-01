package nl.roeicoach.sessions

import android.content.Context
import nl.roeicoach.R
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
    "length" to R.string.kpi_length, "peakSpeed" to R.string.kpi_peakSpeed, "peakPos" to R.string.kpi_peakPos, "meanSpeed" to R.string.kpi_meanSpeed,
    "spm" to R.string.kpi_spm, "driveSec" to R.string.kpi_driveSec, "recoverSec" to R.string.kpi_recoverSec, "rhythm" to R.string.kpi_rhythm,
    "pressureBuild" to R.string.kpi_pressureBuild, "catchAll" to R.string.kpi_catchAll, "catchBefore" to R.string.kpi_catchBefore, "catchAfter" to R.string.kpi_catchAfter,
    "pressureDecay" to R.string.kpi_pressureDecay, "finishAll" to R.string.kpi_finishAll, "finishBefore" to R.string.kpi_finishBefore, "finishAfter" to R.string.kpi_finishAfter,
    "shareLegs" to R.string.kpi_shareLegs, "shareTrunk" to R.string.kpi_shareTrunk, "shareArms" to R.string.kpi_shareArms,
    "legsLength" to R.string.kpi_seg_length, "trunkLength" to R.string.kpi_seg_length, "armsLength" to R.string.kpi_seg_length,
    "legsPeak" to R.string.kpi_seg_peak, "trunkPeak" to R.string.kpi_seg_peak, "armsPeak" to R.string.kpi_seg_peak,
    "legsPeakPos" to R.string.kpi_seg_peakPos, "trunkPeakPos" to R.string.kpi_seg_peakPos, "armsPeakPos" to R.string.kpi_seg_peakPos,
    "legsMean" to R.string.kpi_seg_mean, "trunkMean" to R.string.kpi_seg_mean, "armsMean" to R.string.kpi_seg_mean,
    "placementMs" to R.string.kpi_placementMs, "extractionMs" to R.string.kpi_extractionMs,
    "legsExtPct" to R.string.kpi_legsExtPct, "restShare" to R.string.kpi_restShare,
)

private val GROUP_LABEL = mapOf(
    "stroke" to R.string.kpig_stroke, "rhythm" to R.string.kpig_rhythm, "catch" to R.string.kpig_catch, "finish" to R.string.kpig_finish, "share" to R.string.kpig_share,
    "legs" to R.string.kpig_legs, "trunk" to R.string.kpig_trunk, "arms" to R.string.kpig_arms, "turn" to R.string.kpig_turn,
)
private val GROUP_HELP = mapOf(
    "stroke" to R.string.kpih_stroke, "rhythm" to R.string.kpih_rhythm, "catch" to R.string.kpih_catch, "finish" to R.string.kpih_finish, "share" to R.string.kpih_share,
    "legs" to R.string.kpih_legs, "trunk" to R.string.kpih_trunk, "arms" to R.string.kpih_arms, "turn" to R.string.kpih_turn,
)
private val WEB_LABEL = mapOf(
    "length" to R.string.web_length, "catchAll" to R.string.web_catchAll, "pressureBuild" to R.string.web_pressureBuild, "legsPeakPos" to R.string.web_legsPeakPos,
    "trunkPeakPos" to R.string.web_trunkPeakPos, "armsPeakPos" to R.string.web_armsPeakPos, "pressureDecay" to R.string.web_pressureDecay, "finishAll" to R.string.web_finishAll,
    "recoverSec" to R.string.web_recoverSec, "peakPos" to R.string.web_peakPos,
)

/** Teksten en getalweergave voor het overzicht en het PDF-rapport; één plek, zodat scherm en rapport hetzelfde zeggen. `meters` = lengtes in m (lengte roeier bekend) in plaats van T. */
class Texts(val ctx: Context, val torsoM: Double, val meters: Boolean) {
    fun s(id: Int, vararg a: Any): String = if (a.isEmpty()) ctx.getString(id) else ctx.getString(id, *a)
    fun kpiLabel(id: String): String = s(KPI_LABEL.getValue(id))
    /** Korte naam voor de kerngetallen: zonder eenheid tussen haakjes. */
    fun shortLabel(id: String): String = when (id) {
        "length" -> s(R.string.rp_key_length)
        "peakSpeed" -> s(R.string.rp_key_peak)
        "placementMs" -> s(R.string.rp_key_placement)
        "extractionMs" -> s(R.string.rp_key_extraction)
        "legsExtPct" -> s(R.string.rp_key_legsext)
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
            SequenceFindingKind.TrunkBeforeLegs -> s(if (firm) R.string.seq_trunk_early else R.string.seq_p_trunk_early, ms)
            SequenceFindingKind.ArmsBeforeLegs -> s(if (firm) R.string.seq_arms_early else R.string.seq_p_arms_early, ms)
            SequenceFindingKind.LegsBeforeArms -> s(if (firm) R.string.seq_legs_before_arms else R.string.seq_p_legs_before_arms, ms)
            SequenceFindingKind.LegsBeforeTrunk -> s(if (firm) R.string.seq_legs_before_trunk else R.string.seq_p_legs_before_trunk, ms)
        }
    }

    /** Volledige volgorde-uitspraak voor een haal: drive en recover, met voorbehoud als de haal onzeker is. */
    fun sequenceLines(t: SequenceTiming): List<String> {
        val out = ArrayList<String>()
        if (t.statement == SequenceStatement.None) return listOf(s(R.string.seq_none))
        // onzekere haal (of armen niet gemeten): geen uitspraak, alleen eerlijk melden
        if (t.statement == SequenceStatement.Tentative) return listOf(s(R.string.seq_unsure))
        out.add(when (t.drive) {
            SequenceVerdict.Ok -> s(R.string.seq_drive_ok)
            SequenceVerdict.Unknown -> s(R.string.seq_drive_unknown)
            SequenceVerdict.Early -> t.driveFindings.joinToString("; ") { finding(it.kind, it.leadMs, it.firm) }
        })
        out.add(when (t.recovery) {
            SequenceVerdict.Ok -> s(R.string.seq_recovery_ok)
            SequenceVerdict.Unknown -> s(R.string.seq_recovery_unknown)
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

fun StrokeDerived.reasonRes(id: String): Int? = when (id) {
    "slideShort" -> R.string.check_slideShort
    "slideLong" -> R.string.check_slideLong
    "legsNotExtended" -> R.string.check_legsNotExtended
    "catchTooOpen" -> R.string.check_catchTooOpen
    "hipNotMonotonic" -> R.string.check_hipNotMonotonic
    "anchorMoves" -> R.string.check_anchorMoves
    "fewMeasurements" -> R.string.check_fewMeasurements
    "legsUncertain" -> R.string.check_legsUncertain
    else -> null
}
