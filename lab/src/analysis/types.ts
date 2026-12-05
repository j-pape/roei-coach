import type { Roi } from './roi'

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
/** Uitsnede per persoon-slot (`personIndex` = index in `persons`/`tracks`); ruimte voor meerdere kaders (één per roeier). */
export interface PersonRoi extends Roi {
  personIndex: number
}

/** Bootverplaatsing uit het romp-volgen (translatie t.o.v. het eerste frame, volledig-frame-pixels, ruw). Zie hull.ts. */
export interface BoatSample {
  tx: number
  ty: number
  /** false = geen betrouwbare meting (waarde = doorgeschoven schatting). */
  ok: boolean
  inliers: number
}

export interface Frame {
  /** Index op het analyseraster: nominale tijd = index / fps. */
  index: number
  /** Werkelijke mediatijd van het getoonde videoframe (valt terug op index / fps als die onbekend is). */
  timeSec: number
  persons: PersonFrame[]
  /** Uitsneden (volledig-frame, genormaliseerd) waarop het model dit frame heeft gezien, per persoon-slot; ontbreekt zonder ROI. */
  rois?: PersonRoi[]
  /** Ruwe bootverplaatsing van het romp-volgen; ontbreekt als dat niet draaide. */
  boat?: BoatSample
  /** Ruwe bootverplaatsing van het getikte bootpunt (voetenbord of boeg); ontbreekt zonder tik. */
  tap?: BoatSample
}

/** Ruwe invoer van de pose-detector voor één frame (nog zonder smoothing). */
export interface RawFrame {
  index: number
  timeSec: number
  persons: Pose[]
  rois?: PersonRoi[]
  boat?: BoatSample
  tap?: BoatSample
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
  /** Opgenomen video: vooruit én achteruit filteren en middelen (zero-phase, geen aanloop of vertraging). Live: uit (causaal). */
  twoPass?: boolean
}

export interface SignalParams {
  /** Punten onder deze zichtbaarheid worden als ontbrekend (null) behandeld. */
  minVisibility: number
  /** 'auto' kiest de zijde met de hoogste gemiddelde zichtbaarheid. */
  side: 'auto' | Side
}

/** Parameters van de haaldetectie op basis van heup- en kniehoek (methode 'cycle'). */
export interface CycleParams {
  /** Gauss-gladstrijken (s) van het gefuseerde cyclussignaal. */
  smoothingSigmaSec: number
  /** Venster (s) en stap (s) voor de periodeschatting met autocorrelatie. */
  periodWindowSec: number
  periodHopSec: number
  /** Zoekbereik voor de periode, in slagen per minuut. */
  minSpm: number
  maxSpm: number
  /** Minimale genormaliseerde autocorrelatie voor een geldige periode. */
  minAutocorr: number
  /** Gewicht van heuphoek en kniehoek in het gefuseerde signaal (de knie telt mee naar enkelzichtbaarheid). */
  hipWeight: number
  kneeWeight: number
  /** Toegestane afwijking van de periode tussen opeenvolgende catches (fractie van de periode). */
  spacingTolerance: number
  /** Minimale prominentie (genormaliseerde eenheden, bereik P5..P95 = 1) van een catch-kandidaat. */
  minProminence: number
  /** Maximaal aantal opeenvolgende ontbrekende slagen dat wordt overbrugd. */
  maxMissedBeats: number
  /** Systematische correctie (s) op de catch-tijden: kalibratie t.o.v. ground truth, niet per clip afstellen. */
  catchOffsetSec: number
  /** Pols-poort: sprong t.o.v. buurframes (romplengtes) en pols onder de kniehoogte (romplengtes); zie gates.ts. */
  wristJumpTorsos: number
  wristBelowKneeTorsos: number
  /** 'constrained' = knie uit het beperkte beenmodel (vast voetpunt, constante lengtes, IK), 'detected' = gemeten knie en enkel. */
  legModel: 'detected' | 'constrained'
  /** Zoekvenster voor de finish na een catch, als fractie van de slagduur. */
  finishWindowStart: number
  finishWindowEnd: number
}

export interface StrokeParams {
  /** 'hand' = handpositie (pols); 'cycle' = heup- en kniehoek met periodeschatting. */
  method: 'hand' | 'cycle'
  /**
   * Waar catch en finish op liggen: 'hand' = extrema van de handpositie (handen vooraan / achteraan, 215-295 ms na blad in/uit het water);
   * 'blade' = grootste stijg- en daalsnelheid van de handhoogte (blad in/uit het water), zie strokeEvents.ts. Alleen met `method: 'hand'`. Ontbreekt = 'hand' (staat bewust niet in DEFAULT_PARAMS: exports en golden-bestanden blijven ongewijzigd).
   */
  eventDefinition?: 'hand' | 'blade'
  cycle: CycleParams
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

/** Instellingen van het bootkader (romp-volgen met terugvallen). */
export interface BoatParams {
  /** Heupgemiddelde-kader met naar binnen geschoven randvensters (opgenomen video); zie `slidingMean`. Standaard uit. */
  edgeShift?: boolean
  /** Gauss (s) op de bootverplaatsing; de piektijd van de benen hangt hiervan af (de volgorde niet). */
  smoothingSigmaSec: number
  /** Minimaal aandeel gemeten frames voor het hull-kader; daaronder valt alles terug op het heupgemiddelde. */
  minCoverage: number
  /** Gaten tot zoveel seconden worden lineair overbrugd; langere gaten volgen het heupgemiddelde. */
  maxBridgeSec: number
  /** Een slag is betrouwbaar bij minstens dit aandeel gemeten frames, en een meting vlak bij catch en finish. */
  minStrokeOkFraction: number
  nearEventFrames: number
  /** Venster (±s) voor het voetanker in bootcoördinaten. */
  anchorWindowSec: number
  /** Voetenbordcontrole `anchorMoves` op de spreiding van het gevolgde voetenbordpunt zelf (tap-metingen t.o.v. de romp) in plaats van de enkel; de enkel blijft de terugval zonder gemeten punt. */
  footPointSpread?: boolean
  // ---- plausibiliteit per slag (onafhankelijk van de eigen ok-vlag van het volgen; zie docs hoofdstuk 14) ----
  /** Heupverplaatsing t.o.v. de boot per drive (romplengtes): ondergrens en bovengrens. */
  slideMinT: number
  slideMaxT: number
  /** Kniehoek bij de finish moet minstens, bij de catch hoogstens dit zijn (graden, IK-been). */
  finishKneeMinDeg: number
  catchKneeMaxDeg: number
  /** Minimaal aandeel van de driveframes waarin de heup in de driverichting beweegt. */
  monotonicMin: number
  /** Maximale robuuste spreiding (romplengtes, x) van de zekere enkels in het bootkader binnen een slag, en minimaal aantal enkelframes. */
  ankleSpreadMaxT: number
  minAnkleFrames: number
}

export interface AnalysisParams {
  boat: BoatParams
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
  /**
   * Robuuste SPM (§3b, meerdere technieken met terugval): de catch-interval-SPM (`spm`) als die binnen `TEMPO_TOLERANCE` van de lokale
   * autocorrelatieperiode ligt, anders de periode-SPM. Zie `tempo.ts`.
   */
  spmRobust: number
  /** Voor deze haal is de periode-SPM gebruikt omdat de catch-interval-SPM afweek (tempo geschat). */
  tempoEstimated: boolean
  /** Voortschrijdende SPM (harmonisch over de laatste `rollingStrokes` aaneengesloten halen) van `spmRobust`. */
  rollingSpmRobust: number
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

export const DEFAULT_BOAT_PARAMS: BoatParams = {
  smoothingSigmaSec: 0.2,
  minCoverage: 0.5,
  maxBridgeSec: 1.0,
  minStrokeOkFraction: 0.8,
  nearEventFrames: 3,
  anchorWindowSec: 4,
  footPointSpread: true,
  slideMinT: 0.8,
  slideMaxT: 1.7,
  // knie-controles (benen gestrekt bij finish / niet te gestrekt bij catch) staan sinds 0.5.0 uit (niet-bindende waarden): de benen worden alleen nog beoordeeld op de afstand heup-voetenbord (slideShort/slideLong)
  finishKneeMinDeg: 0,
  catchKneeMaxDeg: 180,
  monotonicMin: 0.8,
  ankleSpreadMaxT: 0.8,
  minAnkleFrames: 10,
}

export const DEFAULT_PARAMS: AnalysisParams = {
  boat: DEFAULT_BOAT_PARAMS,
  smoothing: { minCutoffHz: 1.5, beta: 20, dCutoffHz: 1.0 },
  signals: { minVisibility: 0.5, side: 'auto' },
  strokes: {
    method: 'hand',
    cycle: {
      smoothingSigmaSec: 0.05,
      periodWindowSec: 12,
      periodHopSec: 3,
      minSpm: 14,
      maxSpm: 50,
      minAutocorr: 0.3,
      hipWeight: 1,
      kneeWeight: 1,
      spacingTolerance: 0.3,
      minProminence: 0.2,
      maxMissedBeats: 2,
      catchOffsetSec: 0,
      wristJumpTorsos: 0.5,
      wristBelowKneeTorsos: 0.15,
      legModel: 'detected',
      finishWindowStart: 0.15,
      finishWindowEnd: 0.7,
    },
    smoothingSigmaSec: 0.04,
    prominenceFraction: 0.3,
    minProminence: 0.15,
    minStrokeSec: 1.0,
    maxStrokeSec: 6.0,
    rollingStrokes: 3,
  },
}
