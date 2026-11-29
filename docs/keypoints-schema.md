# Keypoints-schema (JSON, schemaversie 2)

Eén bestand per video, geschreven door het web-lab (`<videonaam>.roei.json`). Dit is het contract met de
Kotlin-versie: de rekenkern daar wordt getest tegen deze bestanden ("golden data"). De TypeScript-definitie staat in
`lab/src/analysis/types.ts` en `lab/src/analysis/exportSchema.ts`.

Het bestand is compact JSON (geen witruimte). Alle getallen zijn JSON-getallen (dubbele precisie); `null` betekent
"niet te bepalen / niet aanwezig". Tijden zijn in seconden, hoeken in graden.

## Top-level

| Veld | Type | Betekenis |
|---|---|---|
| `schemaVersion` | int | Nu `2`. Het lab leest `1` en `2`; andere waarden worden geweigerd. Zie "Wijzigingen ten opzichte van versie 1" onderaan. |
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
| `model.minConfidence` | number | *(optioneel, v2; ontbreekt = 0.5)* Drempel (0..1) voor `minPoseDetectionConfidence`, `minPosePresenceConfidence` en `minTrackingConfidence` van MediaPipe. Lager vindt meer (en meer foute) personen op kleine of onscherpe beelden. |
| `runningMode` | `"VIDEO"` \| `"IMAGE"` | *(optioneel, v2; ontbreekt = `VIDEO`)* Detectiemodus van MediaPipe. `VIDEO` volgt de persoon tussen frames; `IMAGE` detecteert elk frame los. |
| `rois` | array \| null | *(optioneel, v2)* Uitsnede-instellingen **per persoon-slot** (`[{personIndex, initial, longSidePx, follow}]`), zie hieronder. `null` of afwezig: het hele frame ging naar het model. Nu hooguit één element (`personIndex` 0); meerdere roeiers met elk een eigen kader (een kader per zitplaats) passen zonder schemawijziging. |
| `range` | `{startSec, endSec}` \| null | *(optioneel, v2)* Geanalyseerd tijdsbereik. `null` of afwezig: de hele video. |
| `hull` | `{enabled, okFraction}` \| null | *(optioneel, additief, fase 1e.4)* Romp-volgen (bootreferentie): of het draaide en het aandeel frames met een geslaagde meting (0..1). `null`/afwezig: geen romp-volgen (oudere bestanden); het lab valt dan terug op het heupgemiddelde. |
| `timing` | object \| null | *(optioneel, v2)* Samenvatting van het verschil tussen rastertijd en werkelijke mediatijd: `frames`, `withMediaTime`, `duplicates`, `maxAbsDriftSec`, `meanAbsDriftSec`. |
| `model.runtime`, `model.runtimeVersion` | string | `@mediapipe/tasks-vision` en versie. |
| `params` | object | Alle parameters waarmee smoothing, signalen en haaldetectie zijn berekend (zie `docs/analyse-algoritmes.md`): `smoothing{minCutoffHz,beta,dCutoffHz}`, `signals{minVisibility,side}`, `strokes{smoothingSigmaSec,prominenceFraction,minProminence,minStrokeSec,maxStrokeSec,rollingStrokes}` en *(optioneel)* `boat{smoothingSigmaSec,minCoverage,maxBridgeSec,minStrokeOkFraction,nearEventFrames,anchorWindowSec,slideMinT,slideMaxT,finishKneeMinDeg,catchKneeMaxDeg,monotonicMin,ankleSpreadMaxT,minAnkleFrames}` (bootreferentie, zie `docs/analyse-algoritmes.md` hoofdstuk 14). |

## `frames[]`

```json
{ "index": 0, "timeSec": 0.0, "persons": [ { "raw": [[x,y,z,v] x33], "smoothed": [[x,y,z,v] x33] } ] }
```

- `index`: rasterindex, **absoluut** vanaf het begin van de video (het raster heeft nominale tijd `index / analysis.fps`). Zonder `analysis.range` begint het bij 0 en is het aaneengesloten; met `range` begint het bij `ceil(startSec * fps)`. Gebruik de **arraypositie** om `frames[]` met de signaalarrays te koppelen, niet `index`.
- `timeSec`: de **werkelijke mediatijd** van het videoframe dat het model zag (via `requestVideoFrameCallback` bepaald). Bij constante framerate ligt die op of vlak bij `index / fps`; bij variabele framerate (VFR, bijv. WhatsApp-herencodering of slow-motion) kan het tot een bronframe afwijken. Is de mediatijd niet te bepalen, dan is `timeSec = index / fps`. Alle berekeningen (filters, SPM) gebruiken `timeSec`. Afgerond op 6 decimalen.
- `rois`: *(optioneel, v2)* lijst `{personIndex, x, y, w, h}`: per persoon-slot de uitsnede die voor dit frame aan het model is gegeven, in genormaliseerde coördinaten van het volledige frame. `personIndex` verwijst naar `tracks[].personIndex` / de positie in `persons`. Staat los van `persons`, zodat het kader ook bestaat in een frame zonder gedetecteerde persoon. Afwezig als er geen ROI is gebruikt.
- `boat`: *(optioneel, additief, fase 1e.4)* `{tx, ty, ok, inliers}`: verplaatsing van de boot in dit frame t.o.v. het eerste geanalyseerde frame, in pixels van het volledige frame (beeld = boot + `(tx, ty)`, dus boot = beeld - `(tx, ty)`; alleen translatie). `ok = false`: geen betrouwbare meting in dit frame (dan is `(tx, ty)` de doorgeschoven laatste schatting); `inliers`: aantal punten dat de meting steunt. Twee decimalen. Afwezig als er geen romp-volgen is gedraaid. Het gladgestreken bootkader (sigma, gaten overbrugd) wordt niet opgeslagen maar bij het laden uit deze ruwe metingen berekend, zodat de sigma achteraf aan te passen is. Het schema blijft versie 2: het veld is optioneel en oudere lezers negeren het.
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
- **Met ROI** geven MediaPipe-coördinaten relatief aan de uitsnede (0..1 binnen de uitsnede). Het lab zet die vóór het opslaan terug om naar het volledige frame, dus de betekenis van `x`, `y`, `z` in dit bestand is **altijd** die van het volledige frame: `x = roi.x + x_uitsnede * roi.w`, `y = roi.y + y_uitsnede * roi.h`, `z = z_uitsnede * roi.w`. `visibility` ongewijzigd. Hierdoor verandert er niets voor signalen en overlay.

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

## ROI (uitsnede) en tijdsbereik

`analysis.rois[k] = { personIndex, initial: {x,y,w,h}, longSidePx, follow }` (genormaliseerd, volledig frame), per persoon-slot:

- `initial`: startkader om de roeier voor het eerste geanalyseerde frame.
- `longSidePx`: de uitsnede wordt zo opgeschaald dat de lange zijde dit aantal pixels is (standaard 512), beeldverhouding behouden.
- `follow`: `true` = het kader volgt de roeier; `false` = het blijft staan. Het volgen is een volgcamera met een grootte die op de torso-lengte (schouder-heup) is gebaseerd en een positie die het midden van de torso volgt; zie `docs/analyse-algoritmes.md`. Het gebruikte kader per frame staat in `frames[].rois`.

## Wijzigingen ten opzichte van versie 1

Versie 2 is een uitbreiding; alle velden van versie 1 hebben dezelfde betekenis, met twee precisiezaken:

1. `frames[].index` is een absolute rasterindex (kan bij `range` niet met 0 beginnen) en `frames[].timeSec` is de werkelijke mediatijd in plaats van `index / fps`. Een v1-lezer die `timeSec = index / fps` aanneemt, gaat bij VFR-video's of een tijdsbereik fout. Daarom is dit een versieverhoging.
2. Nieuwe optionele velden: `analysis.runningMode`, `analysis.rois`, `analysis.range`, `analysis.timing`, `video.cameraView` (ontbreekt het, dan `"side"`) en `frames[].rois`.

Een v1-bestand is geldig als v2-bestand zonder die velden.

Fase 1e.4 voegt zonder versieverhoging de optionele velden `frames[].boat`, `analysis.hull` en `analysis.params.boat` toe; ontbreken ze, dan geldt de terugval op het heupgemiddelde.
