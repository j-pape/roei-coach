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
    `series` en `seriesHipMean` (segmentsnelheden legs/trunk/arms/handle, torsoPx, armsDerived, `reach` = rechte afstand heup-enkel in T voor het strekmoment van de benen), `legs` en `legsHipMean` (beenmodel: knee, foot, ref, footConfidence, footRel,
    thighT, shankT, torsoPx, clampedFraction, `strokes` per slag met gekozen bron, `uncertain` en hull/hipMean-controle, `anchor`), `profiles` (cyclusprofielen met 201 punten,
    piektijden, `rest` (niet toegewezen: beensnelheid na het strekmoment), `legsExtSec`/`legsExtUncertain` (strekmoment van de benen, zie analyse-algoritmes 16.4b), `valid`, `armsDerivedFraction` en `quality` = strokeAssess-oordeel: reliable, source, checks, hullChecks, legs {source, uncertain}, metrics), `sequence`, `average`, `averageUpTo`, en (fase 4) `kpis` (per slag `valid`, `reason`, `drift`, `kpis` en `odiagram` uit `strokeKpis`), `kpiSummary` (`n`, `mean`, `spread`, `odiagram`, `web`, `compare` over de betrouwbare slagen) en `timing` (per slag `sequenceTiming`: ms-pieken, onsets, afwijkingen, oordeel, zekerheid).
  - `roi {rois [[x,y,w,h]], wide [[x,y,w,h]]}`: de volgcamera opnieuw afgespeeld over de ruwe pose van persoon 0 (kader vóór de update) en de brede uitsnede.

## Waar de golden-tests draaien (sinds 9a2)

De golden-tests (`GoldenTest`, `GoldenOfflineTest`, `GoldenLegsInvariantTest`, `HullTest`, `CrewTest`, `OdiagramPhaseTest`, `DroneGoldenTest`, `ComModuleRealTest`) staan in `android/core/src/commonTest` en draaien op de JVM (`:core:jvmTest`), op Linux native (`:core:linuxX64Test`) en op de iOS-simulator (`:core:iosSimulatorArm64Test`, alleen op macOS/CI), met dezelfde toleranties. De bestanden blijven in `core/src/test/resources`; Gradle-taak `prepareGoldenNative` kopieert ze naar `core/build/golden-native/` en pakt de `.gz`-frames uit, en de tests lezen die map via de omgevingsvariabele `ROEI_GOLDEN_DIR` (kotlinx-io). Een mislukte stap noemt clip, stap en veld. `PlausibilityTest` en `LiveWindowBenchTest` blijven JVM-only (String.format, klokmeting).

## Tolerantie in `GoldenTest`

| grootheid | tolerantie |
|---|---|
| catch/finish-tijden | 1e-6 s (dus hetzelfde frame) |
| aantallen halen/cycli, bron, reliable/onzeker, checks, hullChecks, legs-bron | exact gelijk |
| SPM | 0,05 (feitelijk ~1e-9) |
| hoeken, signalen, gefilterde landmarks, bootverplaatsing | 1e-6 absoluut + 1e-6 relatief |
| segmentsnelheden en profielcurven | 1e-4 |
| beenmodel knie/voet | 1e-3 romplengte |
| kentallen, O-diagram, ms-timing (fase 4) | 1e-6 absoluut + 1e-6 relatief; geldig/reden/oordeel/zekerheid exact |

Het rapport per clip staat na `:core:test` in `android/core/build/golden-report/<clip>.txt` (grootste afwijking per grootheid).


## Ground truth per plaats (slag, boeg, ...)

Voor de ploeganalyse ("de slag is de waarheid") is er per plaats een eigen ground-truthbestand. Het ground-truthformaat (`formatVersion` 1) heeft
hiervoor het optionele veld `seat` (`slag`, `2` .. `8`, `boeg`); een bestand zonder `seat` is de slag.

- Naamgeving in `lab/eval/groundtruth`: slag `<id>.json` (bijv. `J06.json`), andere plaatsen `<id>-<plaats>.json` (bijv. `J06-boeg.json`).
  Laden met `loadSeatGroundtruth(dir, id, seat)` uit `lab/eval/seatGroundtruth.mjs` (geeft `null` als het bestand ontbreekt).
  `eval/score.mjs` gebruikt alleen slag-bestanden (documenten met een andere `seat` worden overgeslagen).
- Het lab bewaart en exporteert per video én plaats: autosave-sleutel `roei-lab:v1:<bestand>:<duur>` (slag, ongewijzigd) of `...:seat-boeg`;
  exportnaam `<video>.groundtruth.json` (slag) of `<video>.boeg.groundtruth.json`. Het kader om de roeier (ROI) en het bootpunt zijn ook per plaats.
- Het bestand van de coach (alleen catch/finish, `seat: "boeg"`) komt in `testdata/coaches/Jos/VID_20220525_182749.boeg.groundtruth.json`.
  Samenvoegen in het ontwikkelaarsbestand dat de gewrichtsframes (joints) bevat, zonder die te verliezen:

```sh
cd lab
node eval/merge-seat-events.mjs ../testdata/coaches/Jos/VID_20220525_182749.boeg.groundtruth.json eval/groundtruth/J06-boeg.json
```

  Het script vervangt `events`, zet `eventRange`, `eventsSource`/`eventsAnnotator`/`eventsNote` uit het coachbestand, en laat `jointFrames`, `clip` (met `#boeg`
  zodat `score.mjs` het bestand niet voor de slag kiest) en `source: developer` ongemoeid. Het weigert een export van een andere plaats dan het doelbestand.

## Ploeggolden (fase 5a): `golden/J06-crew.json`

Gemaakt met `node eval/golden-crew.mjs` (na `npm run build:analysis`; leest `golden/J06.json` voor de slag en `eval/out/boeg/J06-roi.roei.json` voor de boeg). Bevat de ruwe landmarks van de boeg (`bow.frames`: `i`, `t`, `p` = 33 x (x, y, zichtbaarheid), leeg zonder detectie), de coach-cycli van de slag en de verwachte uitvoer van de lab-kern (`expected`): signalen per plaats, per haal en gebeurtenis centrum / lag / piek / keerpunt / eens, kentallen per haal en het sessie-overzicht. `CrewTest.j06SignalenEnTimingGelijkAanLab` toetst de Kotlin-kern daartegen (1e-6 op tijden en signalen).

**J06-crew.json (0.5.1):** `expected.segments` = per haal het verschil per segment (slag vs boeg, `crewSegmentDiff` op de eigen cyclusprofielen, coach-cycli); de boeg-frames krijgen het bootkader van de slag mee. Opnieuw maken: `npm run build:analysis && node eval/golden-crew.mjs`.

## Uitzondering: alleen Kotlin (geen golden)

Sommige kernbestanden hebben geen lab-tweeling en dus geen golden JSON; ze hebben eigen unit tests met vaste testdata: `Trail.kt` en `CrewTrack.kt` (pure Kotlin) en de ergometerlaag `android/core/.../erg/` (`ErgTypes.kt`, `Pm5Parser.kt`, `FtmsRowerParser.kt`, `ErgSync.kt`, met kopregel "Alleen Kotlin"). Besluit ergometer (2 december 2026, `docs/plan-ergometer.md`): de website heeft geen Bluetooth, dus er is geen TypeScript-tweeling; de tests in `core/src/commonTest/.../erg/` gebruiken met de hand gebouwde bytes volgens de specificatie en synthetische synchronisatiedata (hoofdstuk 20 van `analyse-algoritmes.md`).
