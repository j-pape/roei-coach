# Fase 5b — Drone-modus (bovenaanzicht): haalbaarheid

Stand: prototype in het lab (`lab/src/drone/`) en port naar `:core` (`android/core/src/commonMain/kotlin/nl/roeicoach/core/drone/`, golden-getest). De app-flow staat in `android/app` (v0.6.0): kijkhoekkeuze, analyse, voorcontrole, resultaatscherm, PDF, sessielijst. Status in de app: **experimenteel, alleen skiff**. Alle getallen komen uit `lab/eval/drone-run.mjs` op de 16 dronebeelden in `testdata/`.
Schermafdrukken, overlays en grafieken per clip: scratchpad `.../fase5b/` (`frames/`, `overlay/<id>-sheet.png`, `chart/<id>.png`, `json/<id>.json`).

## 1. Inventaris

Alle 16 clips: 848x478 (WhatsApp-herencodering, dus ruim onder de bronresolutie), H.264, 30 of 60 fps, 19 tot 160 s. In alle clips vliegt de drone **mee met de boot**
(boot blijft ongeveer in beeldmidden, achtergrond stroomt langs), niet stilhangend. Hoogte staat niet in de bestanden; schatting uit de schaal (px per meter, `σ`):
σ 40 = ca. 10-12 m, σ 20 = ca. 20-25 m, σ 10 = ca. 40-45 m (aanname: gewone drone-groothoek, FOV ca. 80-90 graden).

| Clip | fps | Boot (visueel) | Zicht | σ px/m | Opmerking |
|---|---|---|---|---|---|
| 01 | 60 | skiff | recht boven, ca. 20 m | 23 | drone draait/zoomt weg van de boot (struiken) |
| 02, 03 | 60 | skiff | recht boven, ca. 20-25 m | 24-25 | schoon water, goede blauwe lucht-reflectie |
| 04 | 60 | skiff | schuin, boot ver weg | 19 | brug in beeld, drone draait weg |
| 05 | 60 | skiff | schuin, ver (brug op achtergrond) | 11 | boot klein, ca. 45 m |
| 06 | 60 | skiff | recht boven, ca. 10 m | 41 | beste clip: groot, scherp, donker water |
| 07 | 30 | skiff | boven/schuin | 23 | drone raakt de boot kwijt (wal, bos) |
| 08 | 30 | skiff | schuin, ver | 12 | brug, ver, laag contrast |
| 09 | 60 | skiff | recht boven, ca. 12 m | 28 | schoon, donker water |
| 10 | 60 | ploeg, 4 roeiers | recht boven, ca. 40 m | 6 | romp ca. 100 px, riemen ca. 12 px |
| 11 | 60 | skiff | recht boven, ca. 25 m | 19 | schoon |
| 12 | 30 | ploeg (4x/8+), ver, tegenlicht | schuin | 15 | zon in beeld, boot ca. 25 px |
| 13, 14, 15 | 60/30/60 | ploeg (4x; 13 en 15 tonen mogelijk 5 plaatsen) | schuin tot boven | 5-11 | riemen overlappen, schaduw, laag zonlicht |
| 16 | 60 | skiff | schuin, 160 s | 15 | schaduw van riemen op water (dubbele lijnen) |

Bootklasse is handmatig bepaald (`lab/eval/drone-clips.json`); de manifest-kolom `boat` staat op `unknown`.

## 2. Aanpak (klassiek, CPU, offline, alleen eigen code)

Geen model, geen externe bibliotheek: alles is gewone beeldverwerking in pure TypeScript, dus 1-op-1 naar Kotlin te porten.

1. **Romp** (`hull.ts`): lokaal contrast (pixel min gemiddelde in 21x21), drempel, samenhangende componenten, de langste/heldere component nabij de vorige positie, PCA-as,
   daarna alleen de smalle delen van de romp (roeier, rigger en dollen eruit) voor een nauwkeurige as. Geeft positie, as, lengte, contrast.
   De boeg wordt gekozen met een hint (standaard omhoog, de drone vliegt achter de boot); een tik van de coach op de boot is het terugvalmechanisme (zoals in fase 1).
2. **Stabilisatie** (`analyze.ts` `smoothPoses`): oriënteren naar de boeg, mediaan + gemiddelde over ca. 0,4 s, interpolatie naar elk frame, geldigheid per frame
   (contrast, lengte, afstand tot de gladde baan). Schaal per frame = rompengte / referentielengte, omdat de drone van hoogte verandert.
3. **Rig kalibreren**: schaal σ, dolafstand en positie langs de romp worden per clip gezocht door de lijnscore te maximaliseren, **na aftrek van de tijdsmediaan per hoek**
   (rigger, romp en wal zijn vast in het bootkader; de riemen bewegen). Dit was de beslissende stap: zonder die aftrek lockte de zoeker op de riggerstangen.
4. **Riemhoek** (`oars.ts`): per dol straalzoektocht over -80..+75 graden (1 graad), lijncontrast langs het buitenste deel van de riem (schacht donker, blad helder),
   z-score per frame, **Viterbi** over de tijd (max 280 graden/s, kwadratische gladheid). Frames met z < 2 zijn "niet gemeten".
5. **Slagen** (`cycles.ts`): zigzag-extrema met hysterese (catch = minimum = meest naar voren, finish = maximum), adaptieve drempel (helft van de mediane boog),
   parabolische verfijning. Arc = finish - catch. SPM = 60 / mediane catch-tot-catch.
6. **Synchronisatie**: per plaats het gemiddelde van beide riemen, per haal het verschil in catch/finish met de slagroeier (achterste plaats): `timingVsStroke`.
7. **Koers**: hoek van de rompas in beeld, gladgestreken (`headingStats`).

Conventie riemhoek: Kleshnev, 0 = loodrecht op de boot, positief = blad naar achteren. Catch is dus negatief (ca. -60), finish positief (ca. +35).

## 3. Resultaten per clip (eerste 20-40 s; eindversie van de code)

"Dekking" = aandeel frames met een gemeten hoek. "Symm." = RMS (gemiddelde) van het verschil tussen bak- en stuurboordhoek op hetzelfde moment (bij een skiff horen die gelijk te zijn;
het bevat ook echte asymmetrie en asfout). "SPM ac" = onafhankelijke schatting uit de autocorrelatie van de hoekreeks. "Voorcontrole" = uitkomst van `assessDrone` (zie 5).

| Clip | px/m | geldig | dekking | SPM | SPM ac | catch (± sd) | finish (± sd) | arc | Symm. | haal | Voorcontrole |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 06 | 41 | 100% | 100% | 18,8 | 18,8 | -61 ± 2 | 36 ± 1 | 97 | 10 (-3) | 12 | **ok** |
| 02 | 24 | 100% | 95% | 15,5 | 15,5 | -62 ± 6 | 40 ± 19 | 102 | 10 (-3) | 10 | **ok** |
| 03 | 25 | 100% | 94% | 15,2 | 16,0 | -62 ± 5 | 34 ± 17 | 96 | 8 (-2) | 7 | **ok** |
| 11 | 21 | 100% | 97% | 14,8 | 14,7 | -67 ± 7 | 44 ± 3 | 111 | 5 (-3) | 4 | **ok** (kort, grens van de schaal) |
| 09 | 20 | 100% | 99% | 17,8 | 17,8 | -52 ± 6 | 3 ± 3 | 55 | 15 (-13) | 9 | onzeker: schaduw, hoeken ca. 20 graden mis |
| 01 | 22 | 90% | 86% | 15,8 | 15,9 | -57 ± 17 | 40 ± 10 | 97 | 27 (-2) | 10 | onzeker |
| 16 | 13 | 99% | 91% | 18,4 | n.v.t. | -49 ± 18 | 24 ± 31 | 72 | 35 (8) | 4 | onzeker |
| 07 | 38 | 79% | 73% | 15,6 | 42 | -46 ± 30 | 33 ± 26 | 80 | 31 (-6) | 9 | onzeker |
| 04 | 23 | 84% | 69% | 5,8 | 49 | -29 ± 11 | 49 ± 26 | 78 | 36 (-17) | 2 | onzeker |
| 05 | 12 | 97% | 88% | 39,8 | 49 | -42 ± 9 | 26 ± 13 | 67 | 39 (-27) | 3 | onzeker |
| 08 | 27 | 95% | 83% | 15,1 | 47 | -61 ± 21 | 29 ± 26 | 90 | 39 (-14) | 9 | onzeker |
| 10, 12, 13, 14, 15 | 5-15 | 88-100% | 50-74% | n.v.t. | n.v.t. | n.v.t. | n.v.t. | n.v.t. | 34-70 | n.v.t. | ploeg: niet aangeboden |

De voorcontrole selecteert dus precies de clips die ik ook handmatig als goed beoordeelde (06, 02, 03, 11) en wijst 09 af (zie 3b). Ploegen (4 plaatsen): kalibratie-σ 5-15 px/m,
tijdsverschillen met de slag ± 250-850 ms (ruis). Bij σ ≈ 6 px/m is een riem 12 px lang en de schacht minder dan een pixel breed.

### 3b. Handmeting (validatie tegen "grondwaarheid")

Per clip 7 tot 10 frames, verdeeld over catch, midden van de drive, finish en recovery (de tijden komen uit de tracker, de meting zelf is blind: ongemarkeerde uitsneden
met een raster in beeldcoördinaten, `eval/drone-handcrops.mjs`). Per frame heb ik van beide riemen de dol en een punt op de schacht (of het blad) afgelezen, en van de romp (waar zichtbaar) twee
aspunten; de hoek is uit die vectoren berekend (`eval/drone-hand.json`, `eval/drone-handcompare.mjs`). De leesnauwkeurigheid is ca. 3 px op uitsneden met 2-4 x zoom,
dus ca. 2 graden bij lange riemen. Dit is één lezer (ik), geen onafhankelijke tweede.

Fout = |tracker - hand| in graden, hoek ten opzichte van de beeldverticaal (zodat de fout van de tracker-as er niet in zit; de as is apart gemeten):

| Clip | n riemen | mediaan | p90 | max | opmerking |
|---|---|---|---|---|---|
| 06 | 20 | **3,1** | **8,1** | 11,9 | beste clip, grote boot |
| 02 | 16 | 4,2 | 16,2 | 19,0 | klein deel van de recovery-beelden 15-19 graden mis |
| 03 | 19 | 6,6 | 16,7 | 19,1 | 2 frames in de recovery +17-19 graden mis |
| 11 | 12 | 6,1 | 12,7 | 15,6 | klein beeld (21 px/m) |
| 09 | 19 | 19,5 | 30,7 | 31,2 | systematisch: de tracker volgt de **schaduw** van de riem |

Rompas (tracker vs hand, 18 frames in 09/02/11): mediaan 1,7 graden, max 3,9 graden.

**Uitkomst volgens de afgesproken regel:** op geen enkele clip is de p90 ≤ 6 graden (beste 8,1). De hoeken worden daarom **overal met "≈" getoond** (mediane fout 3-7 graden op de
'ok'-clips; uitbijters in de recovery tot 20 graden). Op de ok-clips ligt de fout bij catch en finish (de extremen, waar de riem even stil staat) lager dan gemiddeld.
Clip 09 laat zien dat de voorcontrole nodig is: de schaduw geeft een stabiele maar foute hoek (ca. 20 graden), en die wordt gevangen door de bak/stuurboord-asymmetrie (RMS 15, verschil -13).
Een proef om de dol vrij te laten schuiven (zijwaartse verschuiving per frame) gaf geen netto winst (06: 2,8 naar 4,0; 11: 9,1 naar 5,5; links/rechts-verschil groter) en is uitgezet.

**Wijziging tijdens de app-bouw (v0.6.0):** de rigkalibratie (schaal en dolafstand) had een vlak optimum: kleine verschillen in de invoer (de app decodeert met MediaCodec, het lab met ffmpeg) gaven 10% andere schaal en een catch-hoek die 4 graden verschilde tussen app en lab. De dolafstand is daarom begrensd op 0,78 tot 0,95 maal de schaal (een skiff-dol ligt ca. 0,85 m uit de middenlijn); daarna zijn lab en app op clip 06 gelijk (zie 7). Alle tabellen in dit document zijn met deze versie opnieuw berekend; de validatie met de hand (3b) is hierop herhaald.

### 3c. Andere controles
- *Visuele controle* van 12 overlays per clip (`overlay/<id>-sheet.png`), zie ook de handmeting hierboven: mijn eerdere oordeel dat 09 "goed" was, was fout (de overlay-lijnen volgen de schaduw).
- *SPM*: stroke-detector en autocorrelatie wijken op de ok-clips ≤ 0,8 spm af (06: 0,1; 02: 0,1; 03: 0,8; 11: 0,1); 15,4 spm op clip 02 klopt met de telling van 7 catches in 27 s op de grafiek.
- *Synthetische ondergrens* (`tests/drone.test.ts`): gerenderde riemen op ruis (sd 25 grijswaarden) binnen 2 graden.
- *Alle goede clips zijn rustig roeien (15-19 spm).* Hoge slagfrequenties zijn niet getest; bij 36 spm en 30 fps beweegt de riem tot ca. 8 graden per frame.
- *Koers*: de rompas in beeld, sd 1-6 graden op de goede clips. Draait de drone mee met de boot, dan is sturen onzichtbaar. Daarom toont de app alleen
  "koersvastheid t.o.v. het beeld (drone volgt mee: sturen niet zichtbaar)"; er is geen extern referentiestuk.

### Faalmodi
- **Drone volgt de boot niet** (draait weg, zoomt, boot bij de rand): clips 01, 04, 07; gevangen door geldigheid en dekking.
- **Schuine opname / grote afstand**: σ < ca. 15 px/m, riemen korter dan ca. 30 px; de schacht is dan subpixel.
- **Schaduw van riemen en rigger op het water** (09, 16, laag zonlicht): de tracker kan de schaduw kiezen; gevangen door de symmetriecontrole.
- **Glans en lage zon** (12): rompdetectie faalt (horizon), boot ca. 25 px.
- **Ploegen**: riemen van naburige plaatsen overlappen en de rig is niet te kalibreren bij deze resolutie.
- **Bedekking** (bladeren, 02): enkele frames fout; Viterbi vangt de meeste op.
- **Blad in/uit het water**: niet gevalideerd, **niet getoond**.

## 4. Minimale eisen aan een opname (voor de coach-handleiding)
- **Recht boven de boot** (niet schuin), camera loodrecht naar beneden, drone vliegt mee en houdt de boeg ongeveer omhoog in beeld.
- **Schaal**: skiff ≥ 20 px/m, dus bij 848 px breed een zichtveld van ≤ 40 m = hoogte **≤ 20 m**; beter 10-15 m. Voor een 4x/8+ moet de riemlengte (ca. 2 m) ≥ 30 px blijven,
  dus per roeier hetzelfde ≥ 20 px/m: bij 1080p kan dat vanaf ca. 30 m; bij 848 px niet.
- **Resolutie**: minimaal 1080p, bronbestand (geen WhatsApp-herencodering; die smeert de dunne schacht uit). Liefst 4K.
- **Beeldfrequentie**: 60 fps (30 fps volstaat tot ca. 24 spm).
- **Licht**: zon niet laag achter of voor de boot (schaduw van riemen), geen directe glans; bewolkt of hoge zon is het best. Donker water geeft het meeste contrast (06, 09).
- **Stabiel**: boot de hele tijd in beeld, geen pannen of zoomen tijdens de opname.

## 5. Go / no-go en productbesluit

Besluit (coördinator): **experimenteel, alleen skiff**, met een strikte voorcontrole.
- **Voorcontrole** (`assessDrone` in het lab, `DronePrecheck` in `:core`): schaal ≥ 18,5 px/m (ca. 19), boot op ≥ 90% van de beelden gevonden, riemen op ≥ 85% gemeten, ≥ 4 halen,
  bak/stuurboord RMS ≤ 12 graden en systematisch verschil ≤ 8 graden, en SPM van de twee methoden binnen 1,0 spm. Anders: "onzeker", **geen hoeken tonen**, met de redenen in gewoon Nederlands.
- **Hoeken** (catch, finish, boog) worden bij "ok" met "≈" getoond (p90 fout 8-17 graden, mediaan 3-7 graden).
- **Ploegen**: niet aangeboden; de app toont "Ploegen: nog niet betrouwbaar, zie opnamehandleiding." (`DronePrecheck.CREW_TEXT`).
- **Koers**: alleen "koersvastheid t.o.v. het beeld (drone volgt mee: sturen niet zichtbaar)".
- **Blad in/uit water**: niet getoond.
- **Opnamehandleiding**: sectie 4 hierboven en `DronePrecheck.HELP_NL` (hulptekst in de app).

Cijfers: 4 van 16 clips (4 van 11 skiff-clips) halen de voorcontrole; geen enkele clip haalt p90 ≤ 6 graden. De coach beslist over nieuwe opnames (zie 4).

## 6. Core-API (gebouwd)

Pakket `nl.roeicoach.core.drone` in `android/core/src/commonMain/kotlin/nl/roeicoach/core/drone/` (alleen nieuwe bestanden, `android/app` ongemoeid):

| Bestand | Inhoud (lab-tegenhanger) |
|---|---|
| `DroneTypes.kt` | `GrayFrame`, `BoatPose`, `DroneConfig` (+ `PRESETS`), `OarStroke`, `OarTrack`, `SeatTiming`, `SeatSummary`, `DroneResult` (`types.ts`) |
| `DroneGeometry.kt` | `toBoat`/`fromBoat`, `oarAngleDeg`, `oarDirectionImage`, `orientAxis`, `headingDeg` (`geometry.ts`) |
| `DroneCycles.kt` | `detectStrokes`, `spmFromStrokes`, `spmAutocorr`, `timingVsStroke`, `symmetryRmsDeg`, `headingStats` (`cycles.ts`) |
| `DroneHull.kt` | `DroneHull.detect(frame, prev)` (`hull.ts`) |
| `DroneOars.kt` | `RigModel`, `rigOars`, `lineScore`, `scoreOarFrame`, `viterbi`, `zscore`, `medianPerBin` (`oars.ts`) |
| `DroneAnalyzer.kt` | `DroneAnalyzer(config, hint).analyze(fps) { frames }` (twee passes), `smoothPoses`, `calibrateRig`, `summarize` (`analyze.ts`) |
| `DronePrecheck.kt` | `DronePrecheck.assess`, drempels, `CREW_TEXT`, `HEADING_LABEL`, `ANGLE_PREFIX`, `HELP_NL` (`precheck.ts`) |

Tests (`android/core/src/jvmTest/kotlin/nl/roeicoach/core/drone/DroneGoldenTest.kt`, golden uit `node lab/eval/golden-drone.mjs`):
- geometrie: exact (1e-9);
- slagen/SPM/symmetrie/koers/voorcontrole: exact op synthetische reeksen en op de **per-frame metingen** van 06, 02, 03, 11 en 09 (hoek per riem en koers per frame);
- romp en lijnscore: op 4 vaste echte frames (gzip, ca. 1,2 MB), 1e-6 px, score 1e-3, argmax binnen 0,5 graad;
- Viterbi, z-score, mediaan per bin: op een deterministische pseudoreeks.

Waarom meetreeksen en geen frames voor de clips: één clip van 30 s is bij 60 fps ca. 700 MB aan grijze frames; de meetreeksen zijn ca. 30-50 kB. De volledige keten `DroneAnalyzer.analyze`
(video in, resultaat uit) is dus **niet end-to-end tegen het lab getoetst**; alleen de onderdelen (romp, lijnscore, Viterbi, cycli, voorcontrole) zijn dat wel. De glue (`smoothPoses`, `calibrateRig`, pass 1/2) is een directe
port maar alleen door de compiler en de onderdelen gedekt. Een end-to-end toets vraagt een kort fragment als frame-reeks (ca. 80 MB voor 200 frames) of de decoderketen van de app.

### App-flow (gebouwd in v0.6.0)
Bestanden in `android/app/src/main/kotlin/nl/roeicoach/drone/` en kleine, aanvullende wijzigingen in `gallery/` en `sessions/`.
1. **Galerij-import** (`GalleryScreen`): op het selectiescherm staan nu twee keuzes naast elkaar: kijkhoek ("Zijaanzicht" / "Bovenaanzicht (drone, experimenteel)") en bootsoort (1x/2x/4x/2-/4-/4+/8+). Bij bovenaanzicht wordt de roeierdetectie overgeslagen (pose werkt van bovenaf niet), tikt de coach op de boot (cirkel met kruis), en telt alleen de skiff: een ploegboot toont de ploegtekst en de analyseknop blijft uit.
2. **Analyse** (`DroneRunner`): twee passes over de video met MediaCodec (grijs, op het analyseraster; de beeldfrequentie volgt de bron tot 60 fps, de breedte wordt tot 1280 px verkleind), voortgang via het bestaande analysescherm, hooguit 60 s vanaf het gekozen beeld. Daarna de voorcontrole.
3. **Resultaat** (`DroneScreen`): bij "onzeker" de redenen in gewoon Nederlands plus de opnamehandleiding en geen hoeken. Anders: video met dunne overlay (boot-as geel, riemlijnen rood/blauw), SPM met de tweede methode, riemhoekgrafiek (bak/stuurboord, catch/finish gemarkeerd, tikken om te zoeken), tabel catch/finish/boog met ≈, koersvastheid met het afgesproken label, en de knop PDF.
4. **PDF** (`DroneReportPdf`): pagina 1 samenvatting (of de redenen bij "onzeker"), pagina 2 bijlage met methode, voorcontrole, handmeting (mediaan en p90 per opname), waarom ≈, en de opnamehandleiding.
5. **Opslag**: Room schema 5 (`sessions.viewMode`, migratie 4 naar 5 met test), per sessie `drone.json.gz` met de per-frame-metingen (zoals `raw.json.gz`). Heropenen leest alleen dat bestand en draait `DroneAnalyzer.summarize`: geen videodecodering. In de sessielijst staat "Drone · bovenaanzicht (experimenteel)" met halen en SPM, of "onzeker, geen hoeken". Drone-sessies doen niet mee aan het vergelijken van sessies (geen kentallen).

## 7. Controle op de emulator (v0.6.0, echte UI)

Clip 06 en clip 09 zijn via de echte UI (selectiescherm, tik op de boot, "Analyseer bovenaanzicht") op de emulator geanalyseerd, beginbeeld 3 s, hooguit 60 s; het lab draaide dezelfde clip met dezelfde instellingen (`node eval/drone-run.mjs <id> 3 60`).

| | Lab (ffmpeg) | App (MediaCodec) | Verschil | Eis |
|---|---|---|---|---|
| 06 voorcontrole | ok | ok | | moet ok zijn |
| 06 SPM | 18,74 | 18,79 | 0,05 | ≤ 0,2 |
| 06 catch | -61,63 | -62,04 | 0,41 | ≤ 1 graad |
| 06 finish | 35,44 | 35,76 | 0,32 | ≤ 1 graad |
| 06 boog | 97,07 | 97,80 | 0,73 | ≤ 1 graad |
| 06 schaal (σ) | 40,3 | 40,3 | 0 | |
| 09 voorcontrole | onzeker (RMS 14,7, verschil -12,8) | onzeker (RMS 13,7, verschil -12,0) | | moet onzeker zijn |

Dit sluit de end-to-end-lacune uit 6 voor de videoketen: de volledige keten (decoder, grijsbeeld, romp, kalibratie, volgen, slagen, voorcontrole) komt in de app op dezelfde uitkomst als in het lab.

Looptijd (emulator, x86_64, clip 06: 53,7 s video, 60 fps, 3219 beelden, twee passes): **60 s** op een rustige machine (ongeveer 1,1 maal de videoduur, 107 beelden per seconde) en 151 s toen er tegelijk een Gradle-build op dezelfde machine liep. Clip 09: 32,4 s video in 113 s onder belasting. Heropenen van een bewaarde sessie: ca. 5 s (waarvan 2 s het lezen van het bestand, de rest het opstarten van de app), zonder videodecodering. Op een echt toestel verwacht ik minder, maar dat is niet gemeten (alleen de emulator is gebruikt).

Schermafdrukken: `scratchpad/fase5b/app/` (selectiescherm, analyse, resultaat 06, "onzeker" 09, sessielijst, heropende sessie, ploegtekst, PDF-pagina's).

## 8. Open vragen
1. Nieuwe opnames (coach beslist): 1080p of beter, ≤ 20 m, recht boven, 60 fps, hoge zon. Daarmee valt p90 ≤ 6 graden mogelijk binnen bereik; nu niet aangetoond.
2. De handmeting is door één lezer gedaan. Een tweede lezer (of de coach op ca. 10 frames) zou de ≈-claim kunnen aanscherpen.
3. Hoge slagfrequenties (> 24 spm) en andere bootkleuren/-typen zijn niet getest.
4. De rigkalibratie is gevoelig (zie 3b). De grens op de dolafstand maakt app en lab gelijk op clip 06, maar een andere skiff (andere rigger-afstand) kan buiten 0,78 tot 0,95 vallen.
5. Een echt toestel is niet gebruikt (alleen de emulator); de looptijd daar is dus onbekend.

## 9. Bestanden
- `lab/src/drone/`: `types.ts`, `geometry.ts`, `cycles.ts`, `hull.ts`, `oars.ts`, `analyze.ts`, `precheck.ts`, `summary.ts`, `index.ts`
- `lab/src/ui/DronePanel.vue` (+ import en tag in `lab/src/ui/App.vue`): laadt een drone-JSON; toont voorcontrole, "onzeker" zonder hoeken, "≈"-hoeken, koersvastheid-label en handleiding
- `lab/tests/drone.test.ts` (14 tests)
- `lab/eval/`: `drone-run.mjs`, `drone-lib.mjs`, `drone-overlay.mjs`, `drone-chart.mjs`, `drone-hulltest.mjs`, `drone-handcrops.mjs`, `drone-handcompare.mjs`, `drone-hand.json`, `drone-clips.json`, `drone-vite.config.mjs`, `golden-drone.mjs`
- `android/core/src/commonMain/kotlin/nl/roeicoach/core/drone/*.kt` (7 bestanden), `android/core/src/jvmTest/kotlin/nl/roeicoach/core/drone/DroneGoldenTest.kt`,
  `android/core/src/test/resources/golden/drone-geometry.json`, `drone-cycles.json`, `drone-oars.json`, `drone-frames/*.gray.gz`
- `android/app/src/main/kotlin/nl/roeicoach/drone/`: `DroneRunner.kt`, `DroneStore.kt`, `DroneScreen.kt`, `DroneReportPdf.kt`, `DroneTexts.kt`; aanpassingen in `gallery/GalleryViewModel.kt`, `GalleryScreen.kt`, `DebugAutoRun.kt`, `sessions/SessionsScreen.kt`, `SessionsViewModel.kt`, `data/Entities.kt`, `AppDatabase.kt`, `SessionStore.kt`, `MainActivity.kt` (debug-intent), tests `app/src/test/.../drone/DroneAppTest.kt` en `MigrationTest.kt`, schema `app/schemas/.../5.json`
- `.gitignore`: regel `lab/eval/.build-drone/`
- Bouwen/draaien: `cd lab && npx vite build -c eval/drone-vite.config.mjs && node eval/drone-run.mjs 06 3 40`; golden: `node eval/golden-drone.mjs`; Kotlin: `cd android && docker compose --profile tools run --rm gradle :core:jvmTest`.
