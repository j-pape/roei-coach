import { detectDirection, pickSide, sideVisibilityScores } from './direction'
import { smoothFrames } from './oneEuro'
import { computeSignals } from './signals'
import { detectStrokes } from './strokes'
import type { AnalysisParams, Frame, RawFrame, StrokeResult, Track } from './types'

export interface VideoSize {
  width: number
  height: number
}

export interface Derived {
  tracks: Track[]
  /** Halen van track 0 (de enige persoon voorlopig). */
  strokes: StrokeResult
}

export const EMPTY_STROKES: StrokeResult = { catches: [], finishes: [], strokes: [] }

/** Afgeleide data uit gladgestreken frames: zijde, richting, signalen, halen. */
export function derive(frames: Frame[], size: VideoSize, params: AnalysisParams): Derived {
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
  const strokes = first
    ? detectStrokes(
        frames.map((f) => f.timeSec),
        first.signals.handPosition,
        params.strokes,
      )
    : EMPTY_STROKES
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
