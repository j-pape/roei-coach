// Corresponds to lab/src/analysis/mode.ts
// Analysis mode: OFFLINE (recorded video, the whole clip is known) or LIVE (causal, phase 3).
// Offline: the hip mean (boat reference without hull tracking) has inward-shifted edge windows, so that it also averages over a full stroke in the first and
// last ~1.2 s (otherwise the first stroke is often "uncertain"). Zero-phase filtering (`twoPass`) is available
// but off: it does not unambiguously improve the SPM and the catch/finish times (see mode.ts in the lab).
package nl.roeicoach.core

enum class AnalysisMode { Offline, Live }

class ModeParams(val analysis: AnalysisParams, val boat: BoatParams, val segments: SegmentParams, val legs: LegModelParams)

fun paramsForMode(mode: AnalysisMode, base: AnalysisParams = DEFAULT_PARAMS): ModeParams {
    val offline = mode == AnalysisMode.Offline
    val boat = base.boat.copy(edgeShift = offline)
    return ModeParams(
        analysis = base.copy(smoothing = base.smoothing.copy(twoPass = false), boat = boat),
        boat = boat,
        segments = DEFAULT_SEGMENT_PARAMS.copy(edgeShift = offline),
        legs = DEFAULT_LEG_PARAMS.copy(edgeShift = offline),
    )
}
