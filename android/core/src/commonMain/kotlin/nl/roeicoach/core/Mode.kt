// Correspondeert met lab/src/analysis/mode.ts
// Analysemodus: OFFLINE (opgenomen video, de hele clip is bekend) of LIVE (causaal, fase 3).
// Offline: het heupgemiddelde (bootreferentie zonder romp-volgen) heeft naar binnen geschoven randvensters, zodat het ook in de eerste en
// laatste ~1,2 s over een volledige haal middelt (anders is de eerste haal vaak "onzeker"). Zero-phase filteren (`twoPass`) is beschikbaar
// maar staat uit: het verbetert de SPM en de catch/finish-tijden niet eenduidig (zie mode.ts in het lab).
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
