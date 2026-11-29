# Roei-Coach

Een hulpmiddel waarmee een roeicoach een roeier analyseert aan de hand van video: skelet (pose), slagfrequentie (SPM) en de
bewegingsvolgorde benen → romp → armen. Het uiteindelijke product is een Android-app (Kotlin); het volledige plan staat in
[`PLAN.md`](PLAN.md). Dit is de eerste stap: het **web-analyselab** waarin de algoritmes worden ontwikkeld en getest op echte
roeibeelden, met hetzelfde model als de app (MediaPipe Pose Landmarker).

Alles draait lokaal in de browser: geen accounts, geen betalingen, geen analyse-tools en geen externe verzoeken tijdens gebruik.
Video's verlaten je computer niet.

## Structuur

```
PLAN.md          projectplan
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
docs/            golden-data.md, keypoints-schema.md (JSON-contract), analyse-algoritmes.md
testdata/        je eigen testvideo's en exports (niet in git), zie testdata/README.md
```

`android/` (Kotlin-app en analysekern, zie hieronder) en `website/` (later).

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
docker compose run --rm core-test     # JVM-unittests van :core, incl. vergelijking met de golden data uit het lab
docker compose run --rm app-build     # debug-APK: android/app/build/outputs/apk/debug/app-debug.apk
docker compose run --rm gradle :core:test --tests '*GoldenTest*'   # willekeurige Gradle-opdracht
```

De golden data maak je in het lab met `npm run golden` (zie [`docs/golden-data.md`](docs/golden-data.md)). Versies: Gradle 9.9.3, AGP 9.5.3, Kotlin 2.4.21, compileSdk 37.1 en targetSdk 37 (Android 17), minSdk 29.

## Werkwijze in het lab

1. Laad een video (kiezen of slepen). Is de roeier klein in beeld: teken een kader (ROI) om hem op het beginframe; het model ziet dan alleen die uitsnede, opgeschaald, en het kader volgt de roeier. Eventueel een begin- en eindpunt kiezen. Klik *Analyse starten*; de video wordt op vaste framerate doorlopen (seeken).
2. Bekijk skelet, grafieken en gedetecteerde halen. Pas smoothing en drempels aan; dat rekent direct opnieuw, zonder model.
3. Markeer catch (`C`) en finish (`F`) als referentie en bekijk de vergelijking.
4. Exporteer de JSON (komt in `testdata/`); importeer hem later weer zonder het model te draaien.

Zie [`docs/keypoints-schema.md`](docs/keypoints-schema.md) en [`docs/analyse-algoritmes.md`](docs/analyse-algoritmes.md).
