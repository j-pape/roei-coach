package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgBodyStroke
import nl.roeicoach.core.erg.ErgCombined
import nl.roeicoach.core.erg.ErgCombinedResult
import nl.roeicoach.core.erg.ErgStrokeInfo
import nl.roeicoach.data.SessionDerived
import nl.roeicoach.data.StrokeDerived

/** Converts a session's erg data and the derived video analysis into the input of [ErgCombined] (core, pure) and runs it. Computed on opening, not stored. */
object ErgFindingsBuilder {
    fun bodyOf(d: StrokeDerived): ErgBodyStroke {
        val pp = d.phaseProfile
        val kp = d.kpi?.takeIf { it.valid }?.kpis
        return ErgBodyStroke(
            d.index, pp?.catchSec ?: d.calibrated.catchSec, pp?.finishSec ?: d.calibrated.finishSec, pp?.nextCatchSec ?: d.calibrated.nextCatchSec, d.reliable,
            d.timing, pp?.legs, pp?.trunk, pp?.arms, pp?.legsExtSec, mapOf("reachT" to kp?.get("length"), "trunkOpenT" to kp?.get("trunkLength")),
        )
    }

    fun build(erg: ErgSessionData, derived: SessionDerived): ErgCombinedResult {
        val body = derived.strokes.associate { it.index to bodyOf(it) }
        val infos = erg.rows.mapIndexed { i, r ->
            val s = r.stroke
            ErgStrokeInfo(i, r.videoIndex, r.videoStartSec, s.driveTimeSec, s.forceCurve, s.powerW?.toDouble(), s.splitSec500, s.spm, s.driveLengthM)
        }
        return ErgCombined.analyze(erg.sync.mode, infos, body)
    }
}
