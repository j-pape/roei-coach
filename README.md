# Roei-Coach

Een hulpmiddel waarmee een roeicoach een roeier analyseert aan de hand van video: skelet (pose), slagfrequentie (SPM) en de
bewegingsvolgorde benen → romp → armen. Het uiteindelijke product is een Android-app (Kotlin); het volledige plan staat in
[`PLAN.md`](PLAN.md). Dit is de eerste stap: het **web-analyselab** waarin de algoritmes worden ontwikkeld en getest op echte
roeibeelden, met hetzelfde model als de app (MediaPipe Pose Landmarker).

Alles draait lokaal in de browser: geen accounts, geen betalingen, geen analyse-tools en geen externe verzoeken tijdens gebruik.
Video's verlaten je computer niet.

## Structuur

```
PLAN.md          projectplan (met de stand van elke fase en de open punten)
CHANGELOG.md     wijzigingen per versie (0.4.1 tot 0.7.0)
lab/             web-analyselab (Vite + TypeScript + Vue 3)
  src/analysis/  rekenkern: pure TypeScript, geen DOM of MediaPipe (wordt later naar Kotlin overgezet)
  src/pose/      MediaPipe-koppeling (video frame voor frame analyseren)
  src/ui/        Vue-interface
  src/i18n/      alle teksten (nu alleen Nederlands, nl.ts)
  tests/         Vitest-tests van de rekenkern
  e2e/           Playwright-rooktest van de MediaPipe-pijplijn
  scripts/       model/WASM ophalen, testclip maken
  eval/          batch-evaluatie op de echte video's (manifest, runner, rapport; uitvoer in eval/out, niet in git)
android/         Android-project: :core (Kotlin-analysekern, port van lab/src/analysis) en :app (Compose)
website/         promotiesite roei-coach.nl (Nuxt, statisch)
docs/            play-store/ (Play Store-pakket en checklist), fase-*-notities.md, golden-data.md, keypoints-schema.md (JSON-contract), analyse-algoritmes.md
testpakket/      (niet in git) wat de coach nodig heeft om te testen: debug-APK, release-APK (uploadsleutel) en AAB, TESTHANDLEIDING.md, schermafdrukken
testdata/        je eigen testvideo's en exports (niet in git), zie testdata/README.md
```

`android/` (Kotlin-app en analysekern, zie hieronder) en `website/` (promotiesite roei-coach.nl, Nuxt statisch; zie [`website/README.md`](website/README.md), lokaal op http://127.0.0.1:5175, uitrol-runbook in `website/DEPLOY.md`, nog niet uitgerold).

## Het lab draaien

### Met Docker (aanbevolen)

```sh
cd lab
docker compose up -d --build --wait dev     # http://127.0.0.1:5173
docker compose down                         # stoppen
docker compose --profile test run --rm test # typecheck + unit-tests
sh scripts/make-test-clip.sh                # (host, vereist ffmpeg) synthetische testclip
docker compose --profile qa run --rm e2e    # rooktest MediaPipe in een echte browser
```

**Stabiele instantie voor gebruik (aanrader zodra je markeert):** `docker compose --profile app up -d --build app` bouwt een productie-build en serveert die op **http://127.0.0.1:5174**, zonder hot-reload. Een lopende dev-wijziging kan je pagina daar dus niet herladen. Opnieuw bouwen na een nieuwe versie met hetzelfde commando; stoppen met `docker compose --profile app stop app`. De dev-server blijft op 127.0.0.1:5173. Markeringen worden per video automatisch in de browser bewaard (localStorage, per adres: 5173 en 5174 hebben elk hun eigen opslag).

De `dev`-service bindt alleen aan `127.0.0.1`. Bij de eerste start worden het model en de WASM-bestanden gedownload en op hash
gecontroleerd (zie hieronder).

### Zonder Docker

Node 24:

```sh
cd lab
npm ci
npm run dev          # http://127.0.0.1:5173 (haalt eerst model + WASM op)
npm test             # unit-tests
npm run typecheck    # vue-tsc
npm run build        # typecheck + productiebouw naar lab/dist
npm run test:e2e     # rooktest (eerst: npx playwright install chromium firefox en sh scripts/make-test-clip.sh)
```

### Model en WASM

`lab/scripts/fetch-models.mjs` (draait automatisch voor `npm run dev` en `npm run build`) downloadt de modellen
`pose_landmarker_full` en `pose_landmarker_heavy` van de officiële Google-opslag naar `lab/public/models/` en kopieert de WASM-bestanden uit
het gepinde npm-pakket `@mediapipe/tasks-vision` naar `lab/public/wasm/`. Alle bestanden worden tegen een SHA-256 gecontroleerd. De
map staat in `.gitignore`. De pagina heeft een Content-Security-Policy die externe verzoeken blokkeert (MediaPipe probeert anders
gebruiksstatistieken naar Google te sturen).

## Batch-evaluatie op de testvideo's

`lab/eval/manifest.json` beschrijft elke video in `testdata/` (zijaanzicht of drone, boottype, afstand, startkader om de roeier).
De runner draait de analyse headless in Chrome (H.264 nodig voor de WhatsApp-bestanden) met dezelfde code als de UI:

```sh
cd lab
docker compose --profile eval run --rm eval            # alle zijaanzicht-clips, modi full en roi
docker compose --profile eval run --rm eval sh -c "node eval/run.mjs --only 31,21 --modes full,roi --conf 0.25"
docker compose --profile eval run --rm eval sh -c "node eval/render-video.mjs --jobs 31:roi"   # overlay-video
```

Uitvoer in `lab/eval/out/` (niet in git): `json/` (exports), `png/` (overlay-afbeeldingen), `video/` (overlay-video's),
`report.md` (samenvatting per clip en modus, frametiming, rowergrootte). De dronebeelden (nr. 01 t/m 16) worden niet geanalyseerd.

### Scoren tegen de ground truth

`lab/eval/groundtruth/<clip>.json` bevat de referentie (catch/finish en gewrichtspunten; formaat in `docs/groundtruth-formaat.md`; nu door de ontwikkelaar aangeklikt, door de coach te controleren). Elke `.roei.json` (ook uit andere pijplijnen) is te scoren:

```sh
cd lab
npm run score -- eval/out/json                       # hele map, handmethode en cyclusmethode, in tabellen op het scherm
npm run score -- eval/out/py/json --method both --calibrate --md scoring.md   # met catch-offset-kalibratie, naar bestand
node eval/score.mjs <bestand.roei.json> --method cycle --offset-cycle 0.18    # eigen catch-offset
```

De koppeling met de ground truth loopt via `video.fileName` in de export (anders het nummer aan het begin van de bestandsnaam). `npm run score` bouwt eerst de analysekern voor Node (`npm run build:analysis`). Het batchrapport (`eval/out/report.md`) krijgt dezelfde tabellen onder "Scoring tegen ground truth".

## Android-app en Kotlin-kern (`android/`)

Bouwen en testen gaat via Docker (JDK 21 + Android SDK, geen Android Studio nodig). De eerste keer duurt lang (SDK en Gradle-afhankelijkheden); daarna staan ze in het volume `gradle-cache`.

```sh
cd android
docker compose run --rm core-test     # :core (KMP): JVM-tests incl. golden data uit het lab, plus dezelfde tests, golden data inbegrepen, native op Linux (:core:linuxX64Test; vangt Kotlin/Native-fouten zonder Mac)
docker compose run --rm app-build     # debug-APK: android/app/build/outputs/apk/debug/app-debug.apk
docker compose run --rm gradle :core:jvmTest --tests '*GoldenTest*'   # willekeurige Gradle-opdracht
docker compose --profile build run --rm app-release   # release-AAB en -APK met R8 (ondertekend als keystore.properties of ROEI_*-variabelen er zijn)
```

**App-tests (`:app:testDebugUnitTest`, Robolectric):** `docker compose --profile tools run --rm gradle :app:testDebugUnitTest`. Robolectric downloadt zijn Android-jar bij de eerste run; zonder netwerk kan de jar van buiten de repo worden gemount (`-Drobolectric.offline=true -Drobolectric.dependency.dir=...`). De release-APK ondertekenen en de R8-test staan in [`docs/play-store/release-bouwen.md`](docs/play-store/release-bouwen.md).

**Installeren:** de debug-APK gebruikt een vaste debug-sleutel (volume `android-home`), dus een nieuwe debug-APK installeert over de vorige (`adb install -r app-debug.apk`). Een release-APK met een andere sleutel vraagt eerst om de debug-app te verwijderen.

**Stand 0.7.0:** nieuwe stand **Ergometer** (Concept2 PM5 en WaterRower via Bluetooth, `erg/`, `core/erg/`, plan en status in [`docs/plan-ergometer.md`](docs/plan-ergometer.md), algoritmen in `docs/analyse-algoritmes.md` hoofdstuk 20). Eerder, 0.6.2: huisstijl "Verfijnd klassiek" (`ui/theme/Theme.kt`, `docs/huisstijl.md`), boordroeien per kant van de riem, benen tot het strekmoment (`core/LegsExtension.kt`, lab `legsExtension.ts`), spoor aan het volgkader (`TrailMath.anchor`) en de website-analyse `/analyse/` (deelt `lab/src/analysis/session.ts` met het lab en de plausibiliteitstoets). Zie [`CHANGELOG.md`](CHANGELOG.md).

**Bediening (0.6.0):** startscherm met Live, Opname analyseren en Analyse; rechtsboven Instellingen (`ui/SettingsScreen.kt`, `ui/AppSettings.kt`: GPU/CPU, standaardlengte, standaard spoor-modus) en Hulp en over (`ui/HelpScreen.kt`). Gemeenschappelijke bouwstenen (kaart, schermkop, knoppen, chips) staan in `ui/Components.kt`, de typeschaal in `ui/theme/Theme.kt`. Alle schermteksten staan in `app/src/main/res/values/strings.xml`; de teksten van de PDF-rapporten (`ReportPdf`, `DroneReportPdf`), van de ploegkaarten (`gallery/CrewTexts.kt`) en van de voorcontrole van de drone (`:core`, `DronePrecheck`) staan nog in code (zie open punten in PLAN.md).

De golden data maak je in het lab met `npm run golden` (zie [`docs/golden-data.md`](docs/golden-data.md)). Versies: Gradle 9.9.3, AGP 9.5.3, Kotlin 2.4.21, compileSdk 37.1 en targetSdk 37 (Android 17), minSdk 29.

### Stand 2 "Galerij" (fase 2b)

Knop "Opname analyseren" (tot 0.5 "Galerij"), Android Photo Picker (alleen video's, geen opslagrechten), tik op de roeier (of de app kiest de grootste, meest centrale persoon), voortgangsbalk met annuleerknop, daarna afspelen (Media3 ExoPlayer) met skelet, HUD (tijd, SPM), flits bij catch/finish en een lijst met halen en onzeker-redenen. Elke analyse wordt daarna als sessie bewaard (zie Stand 3 "Analyse").

- **Decoderen:** `MediaExtractor` + `MediaCodec` naar buffers, op het 30 fps-analyseraster van het lab (`video/FrameRaster.kt`: frame `i` = laatste bronframe met pts <= `i/30 + 3 ms`, `timeSec` = werkelijke pts). `MediaMetadataRetriever` geeft geen pts per frame en decodeert elk verzoek opnieuw vanaf een sleutelframe. De volgcamera-uitsnede wordt op volle resolutie uit het YUV-frame geknipt (`video/YuvCrop.kt`, met videorotatie) en op 512 px lange zijde aan MediaPipe gegeven. Valt de standaarddecoder uit (de emulator-decoder `c2.goldfish` doet dat), dan volgt een terugval op de software-decoder.
- **Model:** MediaPipe Tasks Vision 1.2.3 (zelfde versie als het lab), `pose_landmarker_heavy` voor de analyse van opgenomen video (galerij, ploeg) en `pose_landmarker_full` voor de live-stand, VIDEO-modus, CPU. De modellen staan niet in git: de Gradle-taken `fetchPoseModelHeavy` en `fetchPoseModelFull` downloaden ze (zelfde URL en SHA-256 als `lab/scripts/fetch-models.mjs`) naar `app/build/generated/poseModel` en voegt het als asset toe.
- **Rekenkern:** `:core` met de handmethode. **Bootreferentie (fase 2c):** de pixelstap draait in de app (`analysis/HullStep.kt` + `core/Hull.kt`, 1:1 Kotlin-port van het lab, geen OpenCV: golden-pariteit en geen APK-groei). Per beeld wordt uit de luma (Y-plane) van het gedecodeerde frame de uitsnede rond de roeier geknipt (`video/LumaCrop.kt`, met rotatie) en gaan romp-volgen en, als de coach het voetenbord heeft aangewezen, het getikte bootpunt door de `HullTracker`; de pose van hetzelfde beeld is de hint. Per haal kiest de beoordeling de eerste bron die de fysische controles haalt (romp, voetenbord, heupgemiddelde); de bron staat per haal in de lijst en in de krachtbron-grafiek ("bootref.: romp / voetenbord / heupgem."). Telefoon-voorinstelling `APP_HULL`: 2 piramideniveaus en een startschatting uit de laatste verplaatsing (zelfde uitkomst op de testclips, ~2-3x sneller dan de lab-standaard).
- **Voetenbord aanwijzen (optioneel):** de app zaait het bootpunt zelf na de eerste 2 halen ("auto-voetenbord", `analysis/AutoFoot.kt`, standaard sinds fase 3). Het selectiescherm toont "Voetenbord aanwijzen" om de automatische schatting te verbeteren; een tik is een extra bootreferentie en een noodschatting voor het voetanker. Overslaan mag. De overlay toont het getrackte punt klein (knop "Bootpunt: aan/uit"). Debug: `--es debug_foot 0.6615,0.5704` (genormaliseerd) en `--es debug_hull off` (romp-volgen uit, de situatie van voor 2c).
- **Meting fase 2c (emulator, standaardmodus live, handmethode; zie ook de docs):** zonder romp-volgen waren alle halen onzeker; met romp en voetenbord (J06) 6 van 11 betrouwbaar met de door de app gedetecteerde halen en 10 van 11 (drive-volgorde 11 van 11) met de coach-halen: de rest is haaldetectie, niet bootreferentie. J07: beenmodel-terugval 219 van 749 beelden naar 7. Pixelstap op de emulator: romp 10,8 ms per beeld (lab-standaard in de app: 29,5), voetenbord 7,7 ms.
- **Debug-run zonder picker** (alleen debuggable builds): `adb shell am start -n nl.roeicoach/.MainActivity --es debug_video <pad> --es debug_roi x,y,w,h --es debug_method cycle|hand --es debug_export <naam>` schrijft `export/<naam>.json` in de app-bestanden (`/sdcard/Android/data/nl.roeicoach/files/`), met ruwe landmarks en halen, om met het lab te vergelijken.
- **Roeierkeuze en identiteit:** de coach kiest een beeld met de schuifbalk (de analyse begint daar) en tikt op de roeier; dat is het startkader van de volgcamera. De app kiest alleen zelf als er precies één persoon te zien is die groot genoeg is (romp >= 5% van de beeldhoogte); bij meerdere personen, een kleine persoon of niets moet de coach tikken (`video/AutoPick.kt`). In de uitsnede telt bij meerdere personen de persoon het dichtst bij de vorige positie (`video/PersonPick.kt`), niet de grootste. Is de roeier 10 beelden kwijt, dan volgt elke 10 beelden een herdetectie rond de laatste positie (na 1 s op het volledige beeld) en geldt een kandidaat alleen binnen 2,5 romplengtes van de laatste positie. Na 2 s kwijt stopt de analyse met een melding (de positie zegt dan niets meer; een andere persoon volgen is erger dan stoppen); de coach kiest met "Andere roeier" een later beeld.
- **Hoofdbeeld en klein venster:** standaard is de ingezoomde roeier (volgcamera-venster, 16 x 9 romplengtes, tussen de analyseframes lineair geïnterpoleerd) het hoofdbeeld en het volle beeld een klein venster linksonder; één tik op het venster wisselt ze (blijft bij draaien behouden). Beide zijn een speler op een TextureView op volle bronresolutie (`video/FollowWindow.kt`: dekkende schaal, venstermidden in het midden); skelet en beenmodel gebruiken dezelfde afbeelding.
- **Snellere uitsnede:** `YuvCrop.cropToArgb` rekent met een per kolom en rij vooraf berekende tabel, 8-bit bilineaire gewichten, chroma met de dichtstbijzijnde sample en geen allocaties per pixel (de oude per-pixel-Double-versie bleef als `cropToArgbReference` voor de pariteitstest). Emulator: 248 → ~10 ms per beeld, de hele analyse van J06 224 → 77 s. De pose-delegate is op de startpagina te wisselen naar GPU (met automatische terugval op CPU, getoond in de analyse-info; standaard CPU omdat de GPU in float16 rekent).
- **Video delen:** knop "Video delen" onder de haallijst maakt een MP4 (720p of 1080p, H.264 + het originele geluid zonder hercodering) met de ingezoomde roeier, het volle beeld klein linksonder, skelet, HUD, flits en krachtbron, met voortgang en annuleren (de export leeft in de ViewModel en overleeft draaien), en opent daarna het deelmenu (`ACTION_SEND`, FileProvider). De beelden worden met dezelfde tekencode als de overlay getekend (`drawSkeleton`, `drawChart` via `CanvasDrawScope`), zie `export/VideoExporter.kt`. 720p = 5 Mbit/s, dus ~0,6 MB per seconde (30 s ≈ 19 MB).
- **Analyse-info:** inklapbaar blok onder de bediening (standaard open in debug-builds) met app/toestel, video, decoder, model, frames, tijdsverdeling, roeiergrootte en resultaat, plus een knop "Kopiëren" (platte tekst). Staat ook in de debug-export (`analysisInfo`). Tijdens de analyse toont het scherm beelden/s en de resterende tijd.
- **Offline-modus (opgenomen video, niet standaard) en live (standaard):** `core/.../Mode.kt` (lab: `mode.ts`). Offline schuift het heupgemiddelde-venster (de bootreferentie zonder romp-volgen) aan de clip-randen naar binnen (`slidingMean`, `edgeShift`), zodat ook de eerste en laatste ~1,2 s over een volledige haal middelen. Gemeten oorzaak van een slecht beenmodel in de eerste halen: de referentie is daar vertekend (J06 haal 1: swing 1,13 tegen 0,6–0,9 later, daarom "onzeker"). Zero-phase filteren (`smoothing.twoPass`) is gebouwd en getest maar staat uit, omdat het de SPM en de catch/finish-tijden niet eenduidig verbetert. Live (fase 3) blijft causaal.
- **Robuuste SPM (§3b):** per haal de catch-interval-SPM, maar alleen als die binnen 8% van de lokale autocorrelatieperiode van het cyclussignaal ligt; anders de periode-SPM en `tempoEstimated = true` ("tempo geschat" in de lijst). Lab: `lab/src/analysis/tempo.ts` (tests `lab/tests/tempo.test.ts`), Kotlin: `core/.../Tempo.kt`; velden `spmRobust`, `tempoEstimated`, `rollingSpmRobust` op `Stroke` (golden opnieuw gegenereerd). De HUD toont `rollingSpmRobust`. Catch- en finish-tijden zijn niet veranderd.
- **Benen:** standaard **hybride** (besluit coach, fase 3; in de galerij én live): de gemeten knie en enkel van MediaPipe, het model alleen waar knie of enkel ontbreekt of onmogelijk is. "Benen: gemeten / model / hybride" wisselt: alleen gemeten, of alleen het model (vast voetanker, constante beenlengtes). Het getekende been komt uit `displayLeg` (`core/.../LegDisplay.kt`): de voet op 0,25–1,0 x (dij + scheen) van de heup, de knie uit zuivere 2-link-IK (vaste dij en scheen, knie omhoog, niet achter de heup), en bij een onzekere haal of een onmogelijke stand de gemeten knie en enkel in de onzeker-kleur. `GoldenLegsInvariantTest` controleert dat over alle frames van J03, J06, J07 en 31; de knop "Benen: model/gemeten" schakelt naar de gemeten knie en enkel. **Volgcamera-inset** linksonder: tweede gelijklopende player in het `wideWindow` (16 x 9 romplengtes) uit :core met het skelet erin; de krachtbron staat rechtsonder (liggend) of onder de video (staand).
- **Haalmethode:** standaard de handmethode (zoals de lab-UI). De cyclusmethode (heup- en kniehoek) is per clip wisselend: beter op J07, veel slechter op J06 (SPM per haal springt 24 tot 31). Dat is gedrag van de rekenkern in het lab, niet van de Android-port.
- De debug-keystore staat in het Docker-volume `android-home`, zodat een nieuwe debug-APK over de vorige heen kan worden geïnstalleerd.

### Stand 3 "Analyse" (fase 4)

Startknop "Analyse": lijst van bewaarde sessies (galerij-analyses en live-opnames; miniatuur, datum, halen, gemiddelde SPM, aandeel betrouwbaar), openen, hernoemen en verwijderen (alleen uit de app, de video blijft). Per sessie een overzicht (staand en liggend): kerncijfers, tempo- en snelheidsverloop (tik op een stip kiest een haal), **O-diagram**, **web**, kentallen-tabel met vergelijking, haaloverzicht, volgorde in coachtaal (ms-verschillen tussen de pieken), hoeken in de tijd, "Haal afspelen" (speler op die haal met herhalen aan) en **Rapport delen (PDF)**. Optioneel de lengte van de roeier invullen voor meters in plaats van T (romplengte). Alles staat in [`docs/fase-4-notities.md`](docs/fase-4-notities.md) (keuzes, betrouwbaarheid per kental, metingen); de definities in [`docs/analyse-algoritmes.md`](docs/analyse-algoritmes.md) hoofdstuk 16.

- **Opslag:** Room (`data/`): `sessions` en `strokes`, schema versie 1 (`app/schemas/`, in git; migraties in `Migrations.ALL`). Naast de database per sessie een map in `files/sessions/<uuid>/` met `raw.json.gz` (de ruwe per-frame-invoer van de rekenkern, gecomprimeerd) en `thumb.jpg`. Heropenen leest het bestand en draait alleen de rekenkern; de beeldverwerking is niet nodig.
- **Rekenkern:** `core/Segments.kt` (`sequenceTiming`) en `core/StrokeMetrics.kt` (kentallen, O-diagram, web, vergelijking, hoeken in de tijd), in het lab `lab/src/analysis/segments.ts` en `strokeMetrics.ts`; golden-test en unit-tests aan beide kanten.
- **Tests:** `docker compose run --rm gradle :app:testDebugUnitTest` draait ook de Room/Robolectric-tests (`SessionStoreTest`: in-memory database, ruw bestand, heropenen, hernoemen/verwijderen met cascade).
- **Debug-intents** (alleen debuggable builds): `adb shell am start -n nl.roeicoach/.MainActivity --es debug_sessions list|<id> [--es debug_session_stroke 4] [--es debug_session_od mean|selected|all] [--es debug_session_ref <id>] [--es debug_session_extra 2,3] [--es debug_session_report 1]`. Analyseren via `debug_video` bewaart de sessie (`SESSION_SAVED id=...` in logcat); de video moet dan in `/sdcard/Android/data/nl.roeicoach/files/` staan (toegang tot `/sdcard/Movies/...` heeft de app niet; `adb push`).

### Stand 1 "Live" (fase 3)

Knop Live op het startscherm. Details, metingen en open punten: [`docs/fase-3-notities.md`](docs/fase-3-notities.md).

- **Camera:** CameraX 1.7: Preview + ImageAnalysis (YUV_420_888, 1080p, `STRATEGY_KEEP_ONLY_LATEST`, de uitsnede voor de analyse komt uit dit volle beeld) + VideoCapture (H.264, met geluid; 1080p, 4K in de instellingen als het toestel het kan). Alles 16:9 en liggend (sensor-liggend, tijdens de opname vergrendeld; de activity herstart niet bij draaien). Zoomknoppen, pinch en lens-keuze (de tele zit op veel toestellen in het zoombereik van de logische hoofdcamera). Beeldstabilisatie (preview-stabilisatie, anders video-stabilisatie) staat in de instellingen en werkt waar het toestel het ondersteunt. Scherm blijft aan; de camera wordt bij pauze losgelaten (lifecycle).
- **Bediening:** tik op de roeier (één tik, geen voetenbord-stap). Het bootpunt zaait de app zelf ("auto-voetenbord", zie hieronder). Optioneel: knop "Bevries beeld" en tik op het voetenbord van het stilstaande beeld. HUD: SPM (voortschrijdend, laatste haal), aantal halen, bron van de bootreferentie, split /500 m en km/u (GPS), flits bij catch (groen) en finish (oranje), skelet één kant met hybride benen, kleine krachtbron-grafiek van de laatste haal. Is de snelheid ~0 (ergometer): "—" in plaats van een split.
- **Pijplijn** (`app/.../live/LiveEngine.kt`): dezelfde onderdelen als de galerij (`PersonFollower` = de volgcamera uit `VideoAnalyzer`, nu gedeeld; `HullStep`; `AnalysisResult.compute`; `drawSkeleton`/`SegmentChart`). Drie draden: poze-draad (uitsnede + MediaPipe), romp-draad (romp-volgen en bootpunt van beeld n terwijl de poze-draad beeld n+1 doet) en een momentopname-draad (achtergrondprioriteit): haaldetectie en tempo elke 0,3 s (~5 ms) op de laatste 12 s, de volledige beoordeling met beenmodel en krachtbron (duur) op de laatste 8 s, hooguit elke 2,5 s of direct na een nieuwe haal. Het skelet van het nieuwste beeld wordt gladgestreken uit de laatste 2 s ruwe beelden, het voetpunt van het been loopt mee met de bootverplaatsing. Backpressure: één plek met alleen het laatste beeld naar de poze-draad, een wachtrij van 1 naar de romp-draad, een pool van 5 buffers (geen vrije buffer: de camera-bron laat het beeld vallen).
- **Adaptief:** romp-volgen elk 2e beeld zolang het bootpunt betrouwbaar is (>= 90% ok over 30 metingen; het overgeslagen beeld krijgt de interpolatie van zijn buren en telt als gemeten, `core/BoatFill.kt`); terugval naar 15 fps analyse als het gemiddelde > 30 ms per beeld is (terug na 10 s onder 24 ms; de opname blijft 30 fps); de HUD-debugregel toont analyse-fps, ms, ms per stap, gedropte en overgeslagen beelden, batterij en thermische status.
- **Auto-voetenbord** (`analysis/AutoFoot.kt`): op een fiets is een precieze voetenbord-tik niet te doen. Na de eerste 2 halen geeft het beenmodel (voetanker uit enkels en catch-geometrie) de plek van de voet; daar start `HullStep.seedTap` de puntvolger. Verliest de volger 1,5 s lang zijn vertrouwen, dan wordt opnieuw gezaaid (de bootverplaatsing loopt als keten door). In :core is het het gewone bootpunt-kader (`BoatKind.Tap`) met bronnaam "tap-auto" en confidence x 0,7 (een echte tik: x 1); per haal wordt het alleen gekozen als de romp de fysische controles niet haalt (§3b-terugval). Meting: zie de notities.
- **Roeiergrootte:** waarschuwing "Roeier te klein in beeld — zoom in of kom dichterbij" op de mediaan (1 s) van de romplengte in bronpixels van het analysebeeld: zacht < 60 px, hard < 45 px, hysterese 10% (`live/LiveParams.kt`). Automatisch zoomen (instelling, standaard uit): romp tussen 90 en 120 px, dode zone, stap hoogstens x1,2, minstens 4 s tussen stappen; na een zoomstap begint de analyse opnieuw (de bootverplaatsing is dan niet meer vergelijkbaar).
- **GPS:** Fused Location Provider (alleen voorgrond, `ACCESS_FINE_LOCATION`; zonder Play-services de GPS-provider), snelheid gemiddeld over 5 s, split /500 m (m:ss) en km/u, "GPS zwak" bij nauwkeurigheid > 20 m of een fix ouder dan 4 s. Geweigerd: geen split, de rest werkt.
- **Opname met meetdata:** MP4 in `Movies/Roei-coach` (MediaStore) en een zijspoor `<naam>.roei.json` in `Android/data/nl.roeicoach/files/sidecars/` (voor de galerij) met een kopie in `Documents/Roei-coach`. Inhoud: ruwe landmarks per beeld (`p`: x, y, zichtbaarheid; schema van de debug-export, zie `docs/keypoints-schema.md`), romp- en bootpunt-metingen (`b`, `tp`), volgkader, halen zoals live gezien, GPS-reeks, bootreferentie en zaaiingen, app-versie en de Analyse-info, plus een tijdreeks batterij en thermische status elke 10 s. **Galerij:** de analyse wordt altijd opnieuw berekend (stabilisatie en codec kunnen het videobeeld ten opzichte van het analysebeeld verschuiven); heeft de opname een zijspoor, dan komt de GPS (split en km/u) daaruit in de afspeel-HUD.
- **Analyse-info (live):** instellingen (tandwiel) > "Analyse-info (live)", kopieerbaar: camera, verwerking, tijd per stap, momentopnamen, roeiergrootte, bootpunt, GPS, opname, batterij en thermisch.
- **Debug zonder camera** (alleen debuggable builds): `adb shell am start -n nl.roeicoach/.MainActivity --es debug_live_replay <pad.mp4> --es debug_roi x,y,w,h [--es debug_live_mode parity|realtime] [--es debug_live_name J06] [--es debug_live_sidecar 1] [--es debug_live_rotation 90] [--es debug_live_noleg 1]` speelt een video frame voor frame als camerabron af langs dezelfde pijplijn (YUV-beelden in de `LiveEngine`) en schrijft `export/<naam>-live.json` (halen, SPM-verloop, tijd per stap). `parity` laat geen beelden vallen (vergelijking met de galerij), `realtime` biedt de beelden op de kloktijd aan (doorvoer, terugval naar 15 fps). `debug_live_rotation 90` biedt de beelden zijwaarts aan (zoals een camera met een verkeerde targetRotation), `debug_live_noleg 1` negeert het beenmodel voor het zaaien (test van de noodschatting). `debug_live_bench 1` (met `debug_roi`, optioneel `debug_live_bench_frames`/`debug_live_bench_record`) draait een benchmark met de echte camera op een vast kader en schrijft `export/bench-<tijd>.json` + logcat `RoeiBench` (zie de notities). `android/scripts/live-replay-check.sh` draait J06 en J07 en controleert dat het auto-voetenbord na 2 halen is gezaaid en het aantal halen klopt. Galerij-debug: `--es debug_foot off` (auto-voetenbord uit; standaard aan), `--es debug_stride 2|adaptive` (romp-volgen elk 2e beeld).

## Werkwijze in het lab

1. Laad een video (kiezen of slepen). Is de roeier klein in beeld: teken een kader (ROI) om hem op het beginframe; het model ziet dan alleen die uitsnede, opgeschaald, en het kader volgt de roeier. Eventueel een begin- en eindpunt kiezen. Klik *Analyse starten*; de video wordt op vaste framerate doorlopen (seeken).
2. Bekijk skelet, grafieken en gedetecteerde halen. Pas smoothing en drempels aan; dat rekent direct opnieuw, zonder model.
3. Markeer catch (`C`) en finish (`F`) als referentie en bekijk de vergelijking.
4. Exporteer de JSON (komt in `testdata/`); importeer hem later weer zonder het model te draaien.

Zie [`docs/keypoints-schema.md`](docs/keypoints-schema.md) en [`docs/analyse-algoritmes.md`](docs/analyse-algoritmes.md).
