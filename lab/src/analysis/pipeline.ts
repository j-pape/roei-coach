import { detectDirection, pickSide, sideVisibilityScores } from './direction'
import { smoothFrames } from './oneEuro'
import { computeSignals } from './signals'
import { cycleInputs, detectStrokesCycle, estimatePeriods, fuseCycle } from './cycle'
import { applyRobustTempo } from './tempo'
import { legModel } from './legs'
import { DEFAULT_WRIST_GATE } from './gates'
import { detectStrokes } from './strokes'
import { handHeightSeries, refineStrokeEvents } from './strokeEvents'
import { DEFAULT_PARAMS, type AnalysisParams, type Frame, type RawFrame, type StrokeResult, type Track } from './types'

export interface VideoSize {
  width: number
  height: number
}

export interface Derived {
  tracks: Track[]
  /** Halen van track 0 (de enige persoon voorlopig). */
  strokes: StrokeResult
}

/** Vult ontbrekende (nieuwere) parameters aan met standaardwaarden, bijv. bij een oud exportbestand. */
export function withDefaults(params: AnalysisParams): AnalysisParams {
  return {
    boat: { ...DEFAULT_PARAMS.boat, ...params.boat },
    smoothing: { ...DEFAULT_PARAMS.smoothing, ...params.smoothing },
    signals: { ...DEFAULT_PARAMS.signals, ...params.signals },
    strokes: { ...DEFAULT_PARAMS.strokes, ...params.strokes, cycle: { ...DEFAULT_PARAMS.strokes.cycle, ...params.strokes?.cycle } },
  }
}

export const EMPTY_STROKES: StrokeResult = { catches: [], finishes: [], strokes: [] }

/** Afgeleide data uit gladgestreken frames: zijde, richting, signalen, halen. */
export function derive(frames: Frame[], size: VideoSize, paramsIn: AnalysisParams): Derived {
  const params = withDefaults(paramsIn)
  const slots = frames.reduce((n, f) => Math.max(n, f.persons.length), 0)
  const tracks: Track[] = []
  for (let k = 0; k < slots; k++) {
    const scores = sideVisibilityScores(frames, k)
    const side = params.signals.side === 'auto' ? pickSide(scores) : params.signals.side
    const dir = detectDirection(frames, size.width, params.signals.minVisibility, k)
    tracks.push({
      personIndex: k,
      side,
      sideScores: scores,
      direction: dir.direction,
      directionConfidence: dir.confidence,
      signals: computeSignals(
        frames,
        k,
        side,
        dir.direction,
        size.width,
        size.height,
        params.signals.minVisibility,
      ),
    })
  }
  const first = tracks[0]
  let strokes = EMPTY_STROKES
  if (first) {
    strokes =
      params.strokes.method === 'cycle'
        ? detectStrokesCycle(
            cycleInputs(
              frames,
              first.personIndex,
              first.side,
              first.direction,
              size.width,
              size.height,
              params.signals.minVisibility,
              { ...DEFAULT_WRIST_GATE, wristJumpTorsos: params.strokes.cycle.wristJumpTorsos, wristJumpNeighbours: 2, wristBelowKneeTorsos: params.strokes.cycle.wristBelowKneeTorsos },
              params.strokes.cycle.legModel === 'constrained'
                ? legModel(frames, first.personIndex, first.side, size.width, size.height, params.signals.minVisibility)
                : null,
            ),
            params.strokes,
            params.signals.minVisibility,
          )
        : detectStrokes(
            frames.map((f) => f.timeSec),
            first.signals.handPosition,
            params.strokes,
          )
    if (params.strokes.method === 'hand' && params.strokes.eventDefinition === 'blade') {
      const hh = handHeightSeries(frames, first.personIndex, first.side, first.direction, size.width, size.height, params.signals.minVisibility)
      strokes = refineStrokeEvents(frames.map((f) => f.timeSec), hh, strokes, params.strokes)
    }
  }
  if (first && strokes.strokes.length > 0) {
    // robuuste SPM: periode uit de autocorrelatie van het cyclussignaal (ook bij de handmethode), zie tempo.ts
    const cp = params.strokes.cycle
    const inp = cycleInputs(
      frames, first.personIndex, first.side, first.direction, size.width, size.height, params.signals.minVisibility,
      { ...DEFAULT_WRIST_GATE, wristJumpTorsos: cp.wristJumpTorsos, wristJumpNeighbours: 2, wristBelowKneeTorsos: cp.wristBelowKneeTorsos },
      null,
    )
    const fused = fuseCycle(inp, cp, params.signals.minVisibility)
    const samples = inp.times.flatMap((t, i) => (fused[i] !== null && fused[i] !== undefined ? [{ t, v: fused[i]! }] : []))
    strokes = { ...strokes, strokes: applyRobustTempo(strokes.strokes, estimatePeriods(samples, cp), params.strokes.rollingStrokes) }
  }
  return { tracks, strokes }
}

/** Volledige keten: One Euro op de ruwe landmarks, daarna `derive`. */
export function analyse(
  raw: RawFrame[],
  size: VideoSize,
  params: AnalysisParams,
): Derived & { frames: Frame[] } {
  const frames = smoothFrames(raw, params.smoothing)
  return { frames, ...derive(frames, size, params) }
}
