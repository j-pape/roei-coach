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
docs/            keypoints-schema.md (JSON-contract), analyse-algoritmes.md
testdata/        je eigen testvideo's en exports (niet in git), zie testdata/README.md
```

`android/` en `website/` komen in latere fases.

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
npm run test:e2e     # rooktest (eerst: npx playwright install chromium en sh scripts/make-test-clip.sh)
```

### Model en WASM

`lab/scripts/fetch-models.mjs` (draait automatisch voor `npm run dev` en `npm run build`) downloadt de modellen
`pose_landmarker_full` en `pose_landmarker_heavy` van de officiële Google-opslag naar `lab/public/models/` en kopieert de WASM-bestanden uit
het gepinde npm-pakket `@mediapipe/tasks-vision` naar `lab/public/wasm/`. Alle bestanden worden tegen een SHA-256 gecontroleerd. De
map staat in `.gitignore`. De pagina heeft een Content-Security-Policy die externe verzoeken blokkeert (MediaPipe probeert anders
gebruiksstatistieken naar Google te sturen).

## Werkwijze in het lab

1. Laad een video (kiezen of slepen) en klik *Analyse starten*. De hele video wordt op vaste framerate doorlopen (seeken).
2. Bekijk skelet, grafieken en gedetecteerde halen. Pas smoothing en drempels aan; dat rekent direct opnieuw, zonder model.
3. Markeer catch (`C`) en finish (`F`) als referentie en bekijk de vergelijking.
4. Exporteer de JSON (komt in `testdata/`); importeer hem later weer zonder het model te draaien.

Zie [`docs/keypoints-schema.md`](docs/keypoints-schema.md) en [`docs/analyse-algoritmes.md`](docs/analyse-algoritmes.md).
