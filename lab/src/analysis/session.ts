// Sessie-samenvatting: de keten van de app (SessionAnalytics.derive in Kotlin) in pure TypeScript, voor de website (/analyse/) en tests.
// Gedetecteerde halen -> gecalibreerd venster -> beoordeling per haal (assessedProfiles) -> kentallen en O-diagram op de keerpunten van het handvat
// -> keuze van de beste halen -> gemiddelde. Zelfde regels en volgorde als eval/plausibility.mjs (`summarise`, gedetecteerd) en de Kotlin-app.
import { assessedProfiles } from './strokeAssess'
import { CYCLE_POINTS, DEFAULT_SEGMENT_PARAMS, cycleProfiles, sequenceTiming, type Cycle, type SequenceTiming } from './segments'
import {
  PHASE_CALIBRATION,
  calibrateCycle,
  meanKpis,
  meanODiagram,
  selectStrokes,
  sessionQuality,
  spreadKpis,
  strokeOdiagram,
  type Kpis,
  type ODiagram,
  type OdiagramStroke,
  type SessionQuality,
  type StrokeSelection,
} from './strokeMetrics'
import { withDefaults, type VideoSize } from './pipeline'
import type { Pt } from './geometry'
import type { BoatKind } from './boat'
import type { LegModel } from './legs'
import type { AnalysisParams, Frame, StrokeResult, Track } from './types'

export interface SessionStroke {
  index: number
  /** Gedetecteerde catch, finish en volgende catch (s). */
  cycle: Cycle
  /** Gecalibreerd venster waarop de tijdkentallen en het volgorde-oordeel berekend zijn. */
  calibrated: Cycle
  /** Robuuste SPM van deze haal. */
  spm: number
  tempoEstimated: boolean
  /** Betrouwbaar: gemeten bootreferentie of goedgekeurd heupgemiddelde, plausibel en een geldige handvatbaan. */
  reliable: boolean
  /** Mag in het gemiddelde: betrouwbaar, bootreferentie gemeten (niet heupgemiddelde) en geldige handvatbaan. */
  eligible: boolean
  boatSource: BoatKind | null
  /** Codes van de gefaalde plausibiliteitscontroles (zie CheckCode in strokeAssess.ts). */
  checks: string[]
  od: OdiagramStroke
  timing: SequenceTiming | null
  /** Slide in de boot (T) uit de plausibiliteitscontrole, of null. */
  slideT: number | null
}

export interface SessionSummary {
  strokes: SessionStroke[]
  reliableCount: number
  meanSpm: number | null
  spmStd: number | null
  /** Gemiddelde, spreiding en O-diagram over de gekozen halen (null zonder zulke halen). */
  kpiMean: Kpis | null
  kpiSpread: Kpis | null
  odiagram: ODiagram | null
  /** Indexen (in `strokes`) van de halen in het gemiddelde. */
  averageIndices: number[]
  selection: StrokeSelection
  quality: SessionQuality | null
  /** Bootreferentie over de hele clip: romp gemeten (aandeel gemeten frames 0..1) of terugval op het heupgemiddelde. */
  boat: { source: BoatKind; coverage: number }
  /** Beenmodel zoals getoond (knie en voet per frame, in pixels), voor het skelet in de speler. */
  legs: LegModel
}

export interface SessionOptions {
  /** Getikt voetpunt (volledig-frame-pixels op het eerste frame), alleen voor het voetanker van het beenmodel. */
  footTap?: Pt | null
  fps: number
  /** Door de coach gekozen halen voor het gemiddelde; null/weglaten = automatisch (de 5 meest consistente). */
  manualSelection?: number[] | null
  /** Eigen (al gecalibreerde) haalvensters in plaats van de gedetecteerde halen, bijvoorbeeld coach-markeringen (plausibiliteitstoets). Het tempo volgt dan uit het venster. */
  cycles?: Cycle[] | null
}

/** Leidt de sessie-samenvatting af uit een analyse (`analyse()` of `derive()` van pipeline.ts). */
export function summariseSession(
  result: { frames: Frame[]; tracks: Track[]; strokes: StrokeResult },
  size: VideoSize,
  paramsIn: AnalysisParams,
  opts: SessionOptions,
): SessionSummary | null {
  const tr = result.tracks[0]
  if (!tr || result.frames.length === 0) return null
  const params = withDefaults(paramsIn)
  const cal = PHASE_CALIBRATION[params.strokes.method]
  const detected = result.strokes.strokes
  const cycles: Cycle[] = opts.cycles ?? detected.map((s) => calibrateCycle({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }, cal))
  const assessed = assessedProfiles(
    result.frames, tr.personIndex, tr.side, tr.direction, size.width, size.height, params.signals.minVisibility, cycles, params.boat,
    undefined, undefined, opts.footTap ?? null,
  )
  const strokes: SessionStroke[] = cycles.map((cy, k) => {
    const q = assessed.profiles[k]?.quality ?? null
    const od = strokeOdiagram(assessed.series[k]!, cy)
    const pathOk = od.result.valid
    const reliable = !!q?.reliable && pathOk
    const prof = cycleProfiles(assessed.series[k]!, [cy], DEFAULT_SEGMENT_PARAMS, CYCLE_POINTS, null)[0]
    const timing = prof ? sequenceTiming({ ...prof, quality: q ? { ...q, reliable } : q }) : null
    return {
      index: k,
      cycle: opts.cycles ? cy : { catchSec: detected[k]!.catchTimeSec, finishSec: detected[k]!.finishTimeSec, nextCatchSec: detected[k]!.nextCatchTimeSec },
      calibrated: cy,
      spm: opts.cycles ? 60 / (cy.nextCatchSec - cy.catchSec) : detected[k]!.spmRobust,
      tempoEstimated: opts.cycles ? false : detected[k]!.tempoEstimated,
      reliable,
      eligible: reliable && q!.source !== 'hipMean',
      boatSource: q?.source ?? null,
      checks: q?.checks ?? [],
      od,
      timing,
      slideT: q?.metrics?.slideT ?? null,
    }
  })
  const selection = selectStrokes(strokes.map((s) => ({
    index: s.index,
    eligible: s.eligible,
    handle: s.od.result.odiagram?.drive.handle ?? [],
    driveSec: s.od.turn ? s.od.turn.finishSec - s.od.turn.catchSec : 0,
    length: s.od.result.kpis.length ?? 0,
  })), opts.manualSelection ?? null)
  const good = selection.indices
  const spms = strokes.map((s) => s.spm)
  const meanSpm = spms.length ? spms.reduce((a, b) => a + b, 0) / spms.length : null
  const spmStd = spms.length >= 2 ? Math.sqrt(spms.reduce((a, b) => a + (b - meanSpm!) ** 2, 0) / (spms.length - 1)) : null
  const kpis = good.map((i) => strokes[i]!.od.result.kpis)
  const torsoPx = assessed.series[0]?.torsoPx
  return {
    strokes,
    reliableCount: strokes.filter((s) => s.reliable).length,
    meanSpm,
    spmStd,
    kpiMean: good.length ? meanKpis(kpis) : null,
    kpiSpread: good.length ? spreadKpis(kpis) : null,
    odiagram: good.length ? meanODiagram(good.map((i) => strokes[i]!.od.result.odiagram!)) : null,
    averageIndices: good,
    selection,
    quality: torsoPx && torsoPx > 0 ? sessionQuality(torsoPx, opts.fps) : null,
    boat: { source: assessed.boat.source, coverage: assessed.boat.coverage },
    legs: assessed.legs,
  }
}
