# Keypoints-schema (JSON, schemaversie 1)

Eén bestand per video, geschreven door het web-lab (`<videonaam>.roei.json`). Dit is het contract met de
Kotlin-versie: de rekenkern daar wordt getest tegen deze bestanden ("golden data"). De TypeScript-definitie staat in
`lab/src/analysis/types.ts` en `lab/src/analysis/exportSchema.ts`.

Het bestand is compact JSON (geen witruimte). Alle getallen zijn JSON-getallen (dubbele precisie); `null` betekent
"niet te bepalen / niet aanwezig". Tijden zijn in seconden, hoeken in graden.

## Top-level

| Veld | Type | Betekenis |
|---|---|---|
| `schemaVersion` | int | Nu `1`. Importeren van een andere versie wordt geweigerd. Wijzigingen die bestaande velden breken verhogen dit getal. |
| `app` | `{name, version}` | Wie het bestand schreef (`roei-coach-lab`, versie van de lab-app). |
| `video` | object | Zie hieronder. |
| `analysis` | object | Zie hieronder. |
| `frames` | array | Per geanalyseerd frame de landmarks. |
| `tracks` | array | Per persoon-slot: zijde, richting en afgeleide signalen. |
| `strokes` | object | Gedetecteerde catches, finishes en halen (van `tracks[0]`). |
| `annotations` | array | Handmatige referentie-events. |

### `video`

| Veld | Type | Betekenis |
|---|---|---|
| `fileName` | string | Bestandsnaam van de video (alleen naam, geen pad). |
| `durationSec` | number | Duur van de video. |
| `width`, `height` | int | Afmetingen van het videobeeld in pixels (zoals de browser ze rapporteert, na rotatie-metadata). |
| `cameraView` | `"side"` \| `"top"` | Camerastandpunt. Standaard `"side"` (zijaanzicht, fiets/coachboot). `"top"` is voor opnames van boven (drone) en wordt later een aparte analysemodus (hoeken van riem en blad, synchronie). Het lab analyseert voorlopig alleen `"side"`; bij `"top"` wordt de waarde alleen bewaard. Ontbreekt het veld bij importeren, dan geldt `"side"`. |

### `analysis`

| Veld | Type | Betekenis |
|---|---|---|
| `fps` | number | Analyse-framerate. Frame `i` hoort bij `t = i / fps`. |
| `frameCount` | int | Aantal frames; gelijk aan `frames.length`. |
| `model.name` | string | `pose_landmarker_full` of `pose_landmarker_heavy` (float16, versie 1). |
| `model.delegate` | `"CPU"` \| `"GPU"` | |
| `model.numPoses` | int | Maximaal aantal personen per frame (nu 1). |
| `model.runtime`, `model.runtimeVersion` | string | `@mediapipe/tasks-vision` en versie. |
| `params` | object | Alle parameters waarmee smoothing, signalen en haaldetectie zijn berekend (zie `docs/analyse-algoritmes.md`): `smoothing{minCutoffHz,beta,dCutoffHz}`, `signals{minVisibility,side}`, `strokes{smoothingSigmaSec,prominenceFraction,minProminence,minStrokeSec,maxStrokeSec,rollingStrokes}`. |

## `frames[]`

```json
{ "index": 0, "timeSec": 0.0, "persons": [ { "raw": [[x,y,z,v] x33], "smoothed": [[x,y,z,v] x33] } ] }
```

- `index`: 0-gebaseerd, aaneengesloten. `timeSec = index / analysis.fps` (afgerond op 6 decimalen).
- `persons`: lijst met persoon-slots. **Leeg** (`[]`) als er in dit frame geen persoon is gevonden. Met `numPoses = 1` heeft
  een frame 0 of 1 persoon. Het model is klaar voor meer personen, maar er is nog geen tracking: slot `k` is gewoon de
  `k`-de detectie in dat frame en hoeft niet dezelfde persoon te zijn als slot `k` in het vorige frame.
- `raw` en `smoothed`: altijd exact 33 landmarks in de volgorde van MediaPipe Pose (hieronder).
  `raw` is de uitvoer van het model; `smoothed` is `raw` na het One Euro-filter.

### Landmark `[x, y, z, visibility]`

- `x`, `y`: genormaliseerde **beeldcoördinaten** van MediaPipe (`landmarks`, niet `worldLandmarks`). `x` loopt van 0 (linkerrand)
  naar 1 (rechterrand), `y` van 0 (bovenrand) naar 1 (onderrand). **y wijst naar beneden.** Punten buiten het beeld kunnen
  waarden buiten 0..1 hebben. De beeldverhouding is niet gecorrigeerd: reken voor hoeken en afstanden eerst om naar pixels
  met `x * video.width` en `y * video.height`.
- `z`: relatieve diepte volgens MediaPipe (zelfde schaal als `x`, kleiner = dichter bij de camera, met de heup als oorsprong).
  Wordt nu door geen enkele berekening gebruikt.
- `visibility`: 0..1, kans dat het punt zichtbaar en niet afgedekt is (MediaPipe `visibility`). Niet gefilterd: `smoothed` heeft
  dezelfde waarde als `raw`.
- Afronding: `x,y,z` op 6 decimalen, `visibility` op 4 decimalen.

### Gebruikte landmark-indices

| Index | Punt | | Index | Punt |
|---|---|---|---|---|
| 0 | neus | | 24 | rechterheup |
| 11 / 12 | linker- / rechterschouder | | 25 / 26 | linker- / rechterknie |
| 13 / 14 | linker- / rechterelleboog | | 27 / 28 | linker- / rechterenkel |
| 15 / 16 | linker- / rechterpols (hand) | | 29 / 30 | linker- / rechterhiel |
| 23 | linkerheup | | 31 / 32 | linker- / rechtervoorvoet (foot index) |

"Links" en "rechts" zijn die van de persoon (MediaPipe), niet die van het beeld. De overige 20 indices (gezicht, vingers) staan
wel in het bestand maar worden niet gebruikt.

## `tracks[]`

Eén element per persoon-slot dat in minstens één frame voorkomt (nu hooguit één).

| Veld | Type | Betekenis |
|---|---|---|
| `personIndex` | int | Slotindex in `frames[].persons`. |
| `side` | `"left"` \| `"right"` | Zijde waarmee de signalen zijn berekend (de zijde die naar de camera gericht is). |
| `sideScores` | `{left, right}` | Gemiddelde zichtbaarheid per zijde (schouder, elleboog, pols, heup, knie, enkel; over alle frames met persoon; ruwe waarden). |
| `direction` | `1` \| `-1` | `1`: de voeten van de roeier wijzen naar **rechts** in het beeld (+x), `-1`: naar links. "Naar voren" (richting voeten) heeft dus altijd het teken van `direction`. |
| `directionConfidence` | number 0..1 | 1 = in alle frames wijzen knie en enkel dezelfde kant op ten opzichte van de heup. |
| `signals` | object | Afgeleide signalen: elk een array met precies `frames.length` waarden, `null` als niet te bepalen (geen persoon, of een benodigd punt heeft `visibility < params.signals.minVisibility`). |

### `signals`

| Veld | Eenheid | Definitie |
|---|---|---|
| `kneeAngleDeg` | graden, 0..180 | Hoek in de knie tussen knie→heup en knie→enkel. 180 = gestrekt been. |
| `hipAngleDeg` | graden, 0..180 | Hoek in de heup tussen heup→schouder en heup→knie. |
| `trunkInclinationDeg` | graden, -180..180 | Hoek van de vector heup→schouder met verticaal omhoog. Positief = schouder ligt aan de kant van de voeten (voorover), negatief = achterover. |
| `elbowAngleDeg` | graden, 0..180 | Hoek in de elleboog tussen elleboog→schouder en elleboog→pols. 180 = gestrekte arm. |
| `handPosition` | torso-lengtes (dimensieloos) | `direction * (pols.x - heup.x) / |schouder - heup|`, in pixels. Positief = hand voor de heup, richting de voeten. Eén torso-lengte is de afstand schouder–heup van hetzelfde frame. |

Afronding: hoeken op 3 decimalen, `handPosition` op 5. Alle signalen komen uit `smoothed` van de gekozen zijde.

## `strokes`

```json
{ "catches": [{"timeSec":..,"value":..}], "finishes": [...], "strokes": [ {...} ] }
```

- `catches[]` / `finishes[]`: `timeSec` (verfijnd, kan tussen twee frames in liggen) en `value` (handPosition op dat moment, op het licht gladgestreken signaal). Gesorteerd op tijd.
- `strokes[]`: een haal loopt van een catch tot de volgende catch. Velden: `index` (0-gebaseerd), `catchTimeSec`, `finishTimeSec`, `nextCatchTimeSec`, `durationSec` (catch→volgende catch), `driveDurationSec` (catch→finish), `recoveryDurationSec` (finish→volgende catch), `spm` = 60 / `durationSec`, `rollingSpm` = 60 / (gemiddelde `durationSec` van deze haal en de `rollingStrokes - 1` voorgaande, aaneengesloten halen).

## `annotations[]`

Handmatige referentie: `{ "type": "catch" | "finish", "timeSec": number }`, gesorteerd op tijd. Tijdstip van het videoframe waarop de gebruiker de toets indrukte.

## Importeren

Het lab leest alle velden terug zonder het model opnieuw te draaien (`raw` wordt gebruikt om smoothing opnieuw te kunnen toepassen).
Valideren: `schemaVersion`, 33 landmarks van 4 getallen, signalen met lengte `frames.length`, geldige `side`/`direction`/`cameraView`.
De video zelf zit niet in het bestand; laad die los. Het lab waarschuwt bij een andere bestandsnaam of duur.
