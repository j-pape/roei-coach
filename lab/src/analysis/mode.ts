// Analysemodus: 'offline' (opgenomen video, de hele clip is bekend) of 'live' (causaal, fase 3).
// Offline gebruikt waar dat zinvol is globale kennis van de clip i.p.v. gaandeweg opbouwende schattingen:
//  - landmarks: zero-phase filteren (`smoothing.twoPass`) is beschikbaar maar staat in 'offline' UIT: op J06 en J07 verbetert het de SPM per haal en
//    de catch/finish-tijden t.o.v. de coach niet eenduidig (J06 hand catch 284 -> 239 ms, J07 hand 164 -> 213 ms mediane afwijking);
//  - bootreferentie (heupgemiddelde): randvensters schuiven naar binnen, zodat het ook in de eerste en laatste ~1,2 s een volledige haal
//    middelt (anders is de referentie daar vertekend en wordt de eerste haal "onzeker").
// Segmentlengtes, romplengte en voetanker (robuuste mediaan over de hele clip) zijn in beide modi al globaal.
import { DEFAULT_LEG_PARAMS, type LegModelParams } from './legs'
import { DEFAULT_SEGMENT_PARAMS, type SegmentParams } from './segments'
import { DEFAULT_PARAMS, type AnalysisParams, type BoatParams } from './types'

export type AnalysisMode = 'offline' | 'live'

export interface ModeParams {
  analysis: AnalysisParams
  boat: BoatParams
  segments: SegmentParams
  legs: LegModelParams
}

export function paramsForMode(mode: AnalysisMode, base: AnalysisParams = DEFAULT_PARAMS): ModeParams {
  const offline = mode === 'offline'
  return {
    analysis: { ...base, smoothing: { ...base.smoothing, twoPass: false }, boat: { ...base.boat, edgeShift: offline } },
    boat: { ...base.boat, edgeShift: offline },
    segments: { ...DEFAULT_SEGMENT_PARAMS, edgeShift: offline },
    legs: { ...DEFAULT_LEG_PARAMS, edgeShift: offline },
  }
}
