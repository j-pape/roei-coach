// Rekenkern: pure TypeScript, geen DOM- of MediaPipe-imports.
// Alle types hier vormen samen het datamodel van het JSON-bestand
// (zie docs/keypoints-schema.md).

/** Eén landmark: [x, y, z, visibility]. x,y genormaliseerd 0..1 (x naar rechts, y naar beneden). */
export type Landmark = [x: number, y: number, z: number, visibility: number]

/** 33 landmarks van MediaPipe Pose, of null als er geen persoon is. */
export type Pose = Landmark[]

/** Eén persoon in één frame: ruwe en gladgestreken landmarks. */
export interface PersonFrame {
  raw: Pose
  smoothed: Pose
}

/** Eén geanalyseerd frame. `persons` is leeg als er geen persoon is gevonden. */
export interface Frame {
  index: number
  timeSec: number
  persons: PersonFrame[]
}

/** Ruwe invoer van de pose-detector voor één frame (nog zonder smoothing). */
export interface RawFrame {
  index: number
  timeSec: number
  persons: Pose[]
}

export type Side = 'left' | 'right'
export type Direction = 1 | -1

export interface OneEuroParams {
  /** Minimale cutoff-frequentie in Hz. Lager = gladder, meer vertraging. */
  minCutoffHz: number
  /** Snelheidscoëfficiënt. Hoger = minder vertraging bij snelle bewegingen. */
  beta: number
  /** Cutoff in Hz voor het filteren van de afgeleide. */
  dCutoffHz: number
}

export interface SignalParams {
  /** Punten onder deze zichtbaarheid worden als ontbrekend (null) behandeld. */
  minVisibility: number
  /** 'auto' kiest de zijde met de hoogste gemiddelde zichtbaarheid. */
  side: 'auto' | Side
}

export interface StrokeParams {
  /** Standaardafwijking (s) van de Gauss-gladstrijking op het handsignaal. */
  smoothingSigmaSec: number
  /** Hysterese: minimale zwaai als fractie van het robuuste bereik (p5..p95). */
  prominenceFraction: number
  /** Absolute ondergrens voor de zwaai, in torso-lengtes. */
  minProminence: number
  /** Minimale tijd tussen twee opeenvolgende catches (s). */
  minStrokeSec: number
  /** Maximale tijd tussen twee catches om als haal te tellen (s). */
  maxStrokeSec: number
  /** Aantal halen voor de voortschrijdende SPM. */
  rollingStrokes: number
}

export interface AnalysisParams {
  smoothing: OneEuroParams
  signals: SignalParams
  strokes: StrokeParams
}

/** Afgeleide signalen, één waarde per frame; null = niet te bepalen. */
export interface Signals {
  kneeAngleDeg: (number | null)[]
  hipAngleDeg: (number | null)[]
  trunkInclinationDeg: (number | null)[]
  elbowAngleDeg: (number | null)[]
  /** Hand ten opzichte van heup langs de bootas, in torso-lengtes; + = naar de voeten. */
  handPosition: (number | null)[]
}

export interface Track {
  personIndex: number
  side: Side
  sideScores: { left: number; right: number }
  direction: Direction
  directionConfidence: number
  signals: Signals
}

export interface StrokeEvent {
  timeSec: number
  /** Waarde van handPosition op dat moment. */
  value: number
}

export interface Stroke {
  index: number
  catchTimeSec: number
  finishTimeSec: number
  nextCatchTimeSec: number
  /** Catch tot volgende catch (s). */
  durationSec: number
  driveDurationSec: number
  recoveryDurationSec: number
  spm: number
  /** Gemiddelde SPM over de laatste `rollingStrokes` halen, inclusief deze. */
  rollingSpm: number
}

export interface StrokeResult {
  catches: StrokeEvent[]
  finishes: StrokeEvent[]
  strokes: Stroke[]
}

export interface Annotation {
  type: 'catch' | 'finish'
  timeSec: number
}

export const DEFAULT_PARAMS: AnalysisParams = {
  smoothing: { minCutoffHz: 1.5, beta: 20, dCutoffHz: 1.0 },
  signals: { minVisibility: 0.5, side: 'auto' },
  strokes: {
    smoothingSigmaSec: 0.04,
    prominenceFraction: 0.3,
    minProminence: 0.15,
    minStrokeSec: 1.0,
    maxStrokeSec: 6.0,
    rollingStrokes: 3,
  },
}
