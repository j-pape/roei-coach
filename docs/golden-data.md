# Golden data voor de Kotlin-analysekern

Het lab (`lab/src/analysis`) is de referentie; `android/core` (Kotlin) moet op dezelfde invoer dezelfde uitvoer geven. De golden
bestanden staan in `android/core/src/test/resources/golden/<clip>.json` (clips J03, J06, J07 en 31; ca. 0,7 tot 1,9 MB elk, geen video).

## Maken

```sh
cd lab
npm run golden        # bouwt de analysekern voor Node en draait eval/golden.mjs
```

Bronnen (in `lab/eval/out`, niet in git): `hull1e4c/json/{J03,J06,J07}-roi.roei.json` (met romp-volgresultaat per frame) en
`json/31-roi.roei.json` (oudere export zonder romp-volgen en zonder params: test de terugval op het heupgemiddelde en de standaardparameters).
Coach-cycli komen uit `lab/eval/groundtruth/<clip>.json`. Opnieuw genereren is nodig zodra de lab-rekenkern verandert; de Kotlin-tests tonen dan de verschillen.

## Structuur (alle getallen op 9 decimalen afgerond, NaN/Infinity = null)

- `format`, `clip`, `video {fileName,width,height,fps,frameCount}`, `roiInitial {x,y,w,h}`
- `params.base`: volledige `AnalysisParams` (boat, smoothing, signals, strokes incl. cycle); `params.variants`: de drie stroke-varianten die zijn gedraaid
  (`hand`; `cycle` met legModel `detected`; `cycleIk` = cycle met `constrained`).
- `input.footTap {x, y, norm}` en `input.frames[].tap` (zelfde vorm als `boat`): het getikte bootpunt en zijn metingen (J03/J06/J07; uit `eval/pixel-track.mjs` + `manifest.json`, `footTap`). Blok `hull-synthetic.json`: pariteit van de pixelstap (Hull.kt) op een synthetische beeldreeks (lab-standaard en `APP_HULL`).
- `input.frames[]`: `{i, t, boat: [tx, ty, ok(0/1), inliers] | null, persons: [[x,y,v]*33 afgevlakt]}`. Ruwe landmarks (z valt weg, wordt 0), de uitkomst van het
  romp-volgen is dus invoer (de beeldverwerking zelf is niet geport).
- `expected`:
  - `smoothed {step, frames[{i, persons[[x,y]*33]}]}`: One Euro-uitvoer, elk 10e frame.
  - `tracks[]`: `personIndex, side, sideScores, direction, directionConfidence, signals {kneeAngleDeg, hipAngleDeg, trunkInclinationDeg, elbowAngleDeg, handPosition}` (per frame, null = onbekend).
  - `wrist {plausible, pos [[x,y]|null], source}`: polspoort en polsspoor (met onderarmcontrole).
  - `cycle {inputs {knee,hip,elbow,wristShoulder,ankleVis}, fused, periods[{timeSec,periodSec,autocorr}]}`.
  - `strokes {hand, cycle, cycleIk}`: `{catches[{t,v}], finishes[{t,v}], strokes[{index,catchTimeSec,finishTimeSec,nextCatchTimeSec,durationSec,driveDurationSec,recoveryDurationSec,spm,rollingSpm}]}`.
  - `hipMean {reference [[x,y]|null], boat {source, offset, estConfidence, estSource}}`.
  - `scenarios.detected` (cycli uit de cyclusmethode) en `scenarios.coach` (coach-cycli), elk: `cycles`, `boat` (bootkader: source, coverage, offset, measured, estConfidence, estSource),
    `series` en `seriesHipMean` (segmentsnelheden legs/trunk/arms/handle, torsoPx, armsDerived), `legs` en `legsHipMean` (beenmodel: knee, foot, ref, footConfidence, footRel,
    thighT, shankT, torsoPx, clampedFraction, `strokes` per slag met gekozen bron, `uncertain` en hull/hipMean-controle, `anchor`), `profiles` (cyclusprofielen met 201 punten,
    piektijden, `valid`, `armsDerivedFraction` en `quality` = strokeAssess-oordeel: reliable, source, checks, hullChecks, legs {source, uncertain}, metrics), `sequence`, `average`, `averageUpTo`.
  - `roi {rois [[x,y,w,h]], wide [[x,y,w,h]]}`: de volgcamera opnieuw afgespeeld over de ruwe pose van persoon 0 (kader vóór de update) en de brede uitsnede.

## Tolerantie in `GoldenTest`

| grootheid | tolerantie |
|---|---|
| catch/finish-tijden | 1e-6 s (dus hetzelfde frame) |
| aantallen halen/cycli, bron, reliable/onzeker, checks, hullChecks, legs-bron | exact gelijk |
| SPM | 0,05 (feitelijk ~1e-9) |
| hoeken, signalen, gefilterde landmarks, bootverplaatsing | 1e-6 absoluut + 1e-6 relatief |
| segmentsnelheden en profielcurven | 1e-4 |
| beenmodel knie/voet | 1e-3 romplengte |

Het rapport per clip staat na `:core:test` in `android/core/build/golden-report/<clip>.txt` (grootste afwijking per grootheid).
