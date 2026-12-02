package nl.roeicoach.erg

import android.content.Context
import nl.roeicoach.R
import nl.roeicoach.core.erg.ErgFinding
import java.util.Locale

/** Tekst bij een bevinding (kern geeft alleen sleutels en getallen). Getallen en procenten worden hier opgemaakt en als tekst doorgegeven, zodat de teksten geen "%%" hoeven te bevatten. */
object ErgFindingTexts {
    private fun pct(x: Double) = String.format(Locale.US, "%.0f", x) + "%"
    private fun n0(x: Double) = String.format(Locale.US, "%.0f", x)
    private fun n1(x: Double) = String.format(Locale.US, "%.1f", x).replace('.', ',')
    private fun n2(x: Double) = String.format(Locale.US, "%.2f", x).replace('.', ',')

    fun featureName(ctx: Context, id: String): String = ctx.getString(
        when (id) { "reachT" -> R.string.erg_feat_reach; "trunkOpenT" -> R.string.erg_feat_trunk_open; "legsTrunkMs" -> R.string.erg_feat_legs_trunk; else -> R.string.erg_feat_ratio },
    )

    /** Werkwoordsvorm bij het segment: de rug is enkelvoud (vertraagt, versnelt), de benen en de armen meervoud (vertragen, versnellen). */
    private fun decelVerb(id: String?) = if (id == "trunk") "vertraagt" else "vertragen"
    private fun accelVerb(id: String?) = if (id == "trunk") "versnelt" else "versnellen"

    private fun segName(ctx: Context, id: String?): String = ctx.getString(when (id) { "legs" -> R.string.erg_seg_legs; "trunk" -> R.string.erg_seg_trunk; else -> R.string.erg_seg_arms })

    fun text(ctx: Context, f: ErgFinding): String {
        val a = f.args
        fun g(k: String) = a[k] ?: Double.NaN
        val body = when (f.key) {
            "late_peak" -> ctx.getString(R.string.erg_f_late_peak, n0(g("n")), n0(g("total")), pct(50.0), pct(g("medianPeakPct")), pct(g("overallMedianPeakPct")))
            "late_peak.back_late" -> ctx.getString(R.string.erg_f_late_peak_back, n0(g("n")), n0(g("total")), pct(50.0), pct(g("medianPeakPct")), pct(g("overallMedianPeakPct")), n0(g("trunkMinusLegsMs")))
            "late_peak.arms_early" -> ctx.getString(R.string.erg_f_late_peak_arms, n0(g("n")), n0(g("total")), pct(50.0), pct(g("medianPeakPct")), pct(g("overallMedianPeakPct")))
            "double_peak" -> ctx.getString(R.string.erg_f_double, n0(g("n")), n0(g("total")), pct(g("medianDentPct")), pct(g("medianSecondPeakPct")))
            "double_peak.transition" -> ctx.getString(R.string.erg_f_double_transition, n0(g("n")), n0(g("total")), pct(g("medianDentPct")), pct(g("medianSecondPeakPct")), segName(ctx, f.labels["from"]), segName(ctx, f.labels["to"]), decelVerb(f.labels["from"]), accelVerb(f.labels["to"]))
            "trunk_early" -> ctx.getString(R.string.erg_f_trunk_early, n0(g("n")), n0(g("total")), pct(40.0))
            "trunk_early.high_force" -> ctx.getString(R.string.erg_f_trunk_early_force, n0(g("n")), n0(g("total")), pct(40.0), pct(g("medianForceFraction") * 100))
            "inconsistent_curve" -> ctx.getString(R.string.erg_f_inconsistent, pct(g("medianRms") * 100), if (g("medianCorrelation").isNaN()) "-" else n2(g("medianCorrelation")))
            "peak_force_variability" -> ctx.getString(R.string.erg_f_peak_cv, pct(g("cv") * 100), n0(g("meanPeakN")))
            "peak_position_variability" -> ctx.getString(R.string.erg_f_peak_pos, n1(g("sdPct")), pct(g("medianPeakPct")))
            "power_posture_link" -> ctx.getString(R.string.erg_f_link, featureName(ctx, f.labels["feature"] ?: ""), ctx.getString(if (f.labels["direction"] == "more") R.string.erg_f_link_more else R.string.erg_f_link_less), n2(g("rho")), n0(g("n")))
            "power_variability" -> ctx.getString(R.string.erg_f_power_cv, pct(g("cv") * 100), n0(g("meanW")))
            "tempo_variability" -> ctx.getString(R.string.erg_f_tempo, n1(g("sd")), n1(g("meanSpm")))
            "ratio_variability" -> ctx.getString(R.string.erg_f_ratio, pct(g("cv") * 100))
            else -> f.key
        }
        return if (f.indicative) body + " " + ctx.getString(R.string.erg_f_indicative) else body
    }
}
