# Website roei-coach.nl

Promotiesite van de app: Nuxt 4, statisch gegenereerd (zelfde aanpak als `../jospape`), Nederlandstalig. Pagina's: home (`/`),
video analyseren in de browser (`/analyse/`), schermafbeeldingen (`/schermafbeeldingen/`), de roeihaal per boottype (`/roeihaal/`) met daaronder de start per boottype (`/roeihaal/start/`), hulp (`/hulp/`), privacyverklaring (`/privacy/`).
Geen cookies, geen analysediensten van anderen (wel eenvoudige bezoekcijfers uit het Nginx-accesslog met ingekort IP-adres, zie `DEPLOY.md`), geen externe lettertypen of scripts (Ubuntu Sans zelf gehost uit `public/fonts/`, WOFF2 Latin + Latin Extended, variabel 100-800, `font-display: swap`, licentie Ubuntu Font Licence 1.0 meegeleverd; Google Fonts Ubuntu Sans staat onder die licentie, niet OFL); de Nginx-CSP laat alleen eigen bronnen toe
(plus `blob:` voor de lokale video en `'wasm-unsafe-eval'` voor MediaPipe).

## Roeihaal-pagina (`/roeihaal/`)

Interactieve uitleg van de haal per boottype, overgezet van de eigen pagina van de coach. `lib/roeihaal/model.js` is de rekenkern, letterlijk overgenomen (alleen de teksten eruit): wijzig geen getallen of formules; `tests/browser/roeihaal.spec.ts` bewaakt de uitkomsten. Uitzondering op verzoek van de eigenaar: `hull()` en `at()` nemen een roeiersgewicht aan (standaard 80 kg, dan bit voor bit gelijk aan het origineel); de weerstand schaalt met de wortel uit het totale gewicht (aanname) en het bladmodel verandert niet.
`draw.js` tekent de canvassen, `tables.js` maakt de tabelrijen, teksten staan in `i18n/nl.ts` onder `roeihaal`. De drie literatuurlinks zijn de enige externe links van de pagina (vaste lijst in `scripts/check-links.mjs`).

## Startpagina (`/roeihaal/start/`)

De start vanuit stilstand, haal voor haal. `lib/roeihaal/start.js` is de rekenkern (bovenop `model.js`, dat er alleen een paar exports voor kreeg): de kracht op het blad versnelt de boot, met romp en roeiers als één massa. Kracht per haal is een array (`forces`), zodat die per haal kan verschillen. De weerstand schaalt hier met de wortel uit het totale gewicht (aanname; bij 80 kg gelijk aan `model.js`).
`components/RoeihaalWeight.vue` is "Lichte of zware roeier" (`weightRows`): dezelfde start voor 60 tot 100 kg, met drie keuzes voor hoe het vermogen met het gewicht meegroeit.
`components/RoeihaalSprint.vue` is "De eerste 20 seconden" met het startplan (`startPlan`): een schatting, met de aannames in de bronnen op de pagina.
De vermogensbalken zijn verdeeld naar energiebron (`energySplit` in `start.js`, een schatting; legenda en tabel in `components/RoeihaalEnergy.vue`).
`components/RoeihaalTraining.vue` bevat "Zo voelt het in je benen" (kracht aan de handle als squatkilo's, `squatKg`) en het trainingsvoorstel; de veiligheidstekst daar is letterlijk voorgeschreven en staat altijd zichtbaar. `tests/browser/roeistart.spec.ts` bewaakt de referentiewaarden.
`start-draw.js` tekent de twee canvassen, `components/RoeihaalStart.vue` is de pagina, teksten staan in `i18n/nl.ts` onder `roeistart`.
De krachtvormen met de minste slip worden niet in de browser geoptimaliseerd: `node scripts/roeihaal-start-shapes.mjs` schrijft ze naar `lib/roeihaal/start-shapes.js` (ongeveer 40 s; `--check` vergelijkt met vormen berekend bij andere krachten). Draai het opnieuw als `model.js` of de startberekening verandert.

In het menu staat de pagina onder "Roeihaal" (`components/NavSubmenu.vue`): in de statische HTML een `<details>` dat ook zonder JavaScript werkt, na hydratie een knop met `aria-expanded`, Escape en klik-erbuiten (`tests/browser/submenu.spec.ts`).

## `/privacy/` moet kaal blijven

De Android- en iPhone-app openen `https://roei-coach.nl/privacy` (scherm Hulp). Google Play verbiedt app-links naar pagina's die uiteindelijk naar een donatie- of betaalmethode leiden. Daarom is `/privacy/` een doodlopende pagina: geen menu, geen voettekst, geen skip-link en geen enkele link naar de homepage, een andere pagina of een andere site. De enige link is het `mailto:`-contactadres. Dat regelt `definePageMeta({ bare: true })` in `pages/privacy.vue` (zie `app.vue`); `tests/browser/site.spec.ts` bewaakt het. Andere pagina's mogen wel naar `/privacy/` linken. Opent een nieuwe app-versie nog een andere pagina, maak die dan ook kaal.

## Draaien (Docker, alleen 127.0.0.1)

```sh
cd website
docker compose up -d --build --wait site      # http://127.0.0.1:5175
docker compose down                           # stoppen
BASE_URL=http://site docker compose --profile qa run --build --rm qa                        # Playwright desktop + mobiel (analyse-test met J06 uit ../testdata, zie hieronder)
BASE_URL=http://site docker compose --profile qa run --rm qa node scripts/check-links.mjs   # linkcheck
```

Poort 5175 (5173/5174 zijn het lab); een tweede exemplaar ernaast: `SITE_PORT=5176 docker compose -p roei-web-b up -d --build --wait site`.
De buildcontext is de repo-root (`context: ..`, met `Dockerfile.dockerignore` die alleen `website/` en `lab/src` doorlaat), want `/analyse/` gebruikt de analysecode van het lab. Schermafbeeldingen van de tests opslaan: `SHOT_DIR=<map> docker compose --profile qa run ...`.
Lighthouse zit in de qa-image (zie `Dockerfile.browser`; `npx lighthouse http://site/ --chrome-flags="--headless=new --no-sandbox"`).

## Structuur

```
i18n/nl.ts          ALLE teksten (centraal; Engels later: i18n/en.ts met dezelfde vorm, registreren in i18n/index.ts)
i18n/site.ts        instellingen: contactnaam en -adres, Play Store-URL, datum privacyverklaring
data/screenshots.ts lijst met schermafbeeldingen (bestand, maat, mensen ja/nee, verbergen)
public/screenshots  de webp-afbeeldingen; scripts/make-screenshots.sh maakt ze uit ruwe app-opnames
pages/ components/  Vue-pagina's en componenten (geen vaste tekst)
deploy/ DEPLOY.md   Nginx-configs, deploy-hook, deploy.sh (standaard droogloop) en het runbook
lib/analyse/        engine.ts (MediaPipe + analyse, alleen dynamisch geladen vanuit de client) en frames.ts (lichte hulpfuncties)
components/Analyse*.vue   de interactieve analyse (AnalyseApp), speler met skelet, resultaten en O-diagram
scripts/fetch-mediapipe.mjs  zet WASM en het pose-model klaar in public/analyse/mediapipe/ (niet in git)
```

## Analyse-pagina (`/analyse/`)

Een bezoeker kiest een lokaal videobestand, tikt op de roeier, start de analyse en krijgt tempo, per haal een oordeel (betrouwbaar of onzeker),
kerncijfers, de bijdrage van benen, rug en armen, het O-diagram en plaatsings- en uitdraaitijd (handvat). Alles gebeurt in de browser van de bezoeker:
de video gaat via een object-URL naar een `<video>`, er is geen upload, geen backend, geen analytics en geen CDN. Alleen één roeier in zijaanzicht.

**Code delen met het lab (geen kopie).** De website importeert de analyse uit `../lab/src` via de alias `@lab` (`nuxt.config.ts`): `@lab/analysis`
(pure analysekern, inclusief `session.ts` = de keten van de app: halen, beoordeling, kentallen, keuze van de beste halen, gemiddelde), `@lab/pose`
(MediaPipe-landmarker en het beeld voor beeld doorlopen van de video) en `@lab/ui/overlay` (skelet tekenen). Wijzigt de analyse in het lab, dan geldt dat
direct ook hier, en de lab-tests en `npm run plausibility` dekken daarmee de cijfers op de website. `@mediapipe/tasks-vision` komt uit `website/node_modules`
(versie vastgepind op 1.2.3, gelijk aan het lab). De enige lab-aanpassingen voor de website zijn additief: `createLandmarker` kreeg de optionele velden
`wasmDir` en `modelUrl` en de sessie-samenvatting `summariseSession` is uit `eval/plausibility.mjs` als pure functie beschikbaar gekomen.
`lab/src/analysis/crew.ts` wordt niet gebruikt voor deze pagina.

**Statisch genereren.** De pagina rendert de uitleg (privacyverklaring, tips, licentie) op de server; de interactieve delen staan in `<ClientOnly>` en `lib/analyse/engine.ts`
(die MediaPipe binnenhaalt) wordt pas in de browser dynamisch geladen. Bij `nuxt generate` wordt MediaPipe dus nooit geladen.

**Bestanden en grootte (niet in git).** `npm run generate` en `npm run dev` roepen eerst `scripts/fetch-mediapipe.mjs` aan (`pregenerate`/`predev`):
`vision_wasm_internal.js` (0,3 MB) en `vision_wasm_internal.wasm` (14,7 MB) worden uit het npm-pakket gekopieerd, `pose_landmarker_heavy.task` (30,7 MB, Apache 2.0; de bezoeker bevestigt de download eerst in de analysepagina)
wordt van de officiële Google-opslag gedownload (of uit `lab/public/models/` genomen als die er is), alles met SHA-256-controle (zelfde hashes als `lab/scripts/fetch-models.mjs`).
Ze komen in `public/analyse/mediapipe/` (gitignored) en dus in `.output/public/analyse/mediapipe/`: samen 45,7 MB per release (de `.wasm` gaat gegzipt over de lijn, ca. 4 MB;
het model niet). De "module"-variant van de WASM (`vision_wasm_module_internal.*`, 14,7 MB) en het zware model (30 MB) worden niet meegeleverd. De analysecode zelf is ca. 0,4 MB (gzip ca. 0,13 MB) in een eigen paginachunk.
De Docker-build downloadt het model één keer in een eigen laag (netwerk nodig).

**Nginx.** `.wasm` is `application/wasm` (staat in `mime.types`), `.task` is `application/octet-stream`. Beide krijgen `Cache-Control: public, max-age=86400` (vaste bestandsnamen, dus niet `immutable`;
de ETag zorgt voor goedkope hervalidatie). De CSP kreeg `script-src ... 'wasm-unsafe-eval'` (WASM compileren), `media-src 'self' blob:` (de lokale video) en `worker-src 'self' blob:`; `connect-src` blijft `'self'`.
Zie `nginx.conf` (lokaal) en `deploy/nginx-https.conf` (productie; moet opnieuw geïnstalleerd worden, zie `DEPLOY.md`).

**Videogrootte.** De pagina loopt de video af met seeken op 30 beelden/s (zoals het lab) en blijft bruikbaar omdat elk beeld een asynchrone seek is. Boven 2 minuten waarschuwt ze en stelt een stuk van 30 of 60 s vanaf het gekozen beeld voor.
GPU eerst (MediaPipe GPU-delegate), bij een fout automatisch terug op de CPU; "Alleen de processor gebruiken" staat onder Instellingen. De CPU-route is wat de tests gebruiken.

**Tests.** `tests/browser/analyse.spec.ts`: paginatests (privacytekst, geen externe verzoeken, degradatie zonder WebGL, geweigerd niet-videobestand) en een end-to-end analyse van J06
(`testdata/coaches/Jos/VID_20220525_182749.mp4`, gemount op `/testdata`; ontbreekt het bestand, dan slaat de test over). De J06-test duurt enkele minuten (CPU, 800 beelden) en schrijft
`test-results/analyse-j06-web.json`. Vergelijking met het lab: draai het lab met dezelfde instellingen (`window.__roeiLab.setup({... footTap})` + `sessionSummary()`) en vergelijk haal- en SPM-aantallen.

## Schermafbeeldingen wisselen

Vervang een bestand in `public/screenshots/` (zelfde naam, webp) of pas `scripts/make-screenshots.sh` aan en draai het opnieuw.
Teksten (alt en bijschrift) staan in `i18n/nl.ts` onder `shots.items`. Een afbeelding verbergen: `hidden: true` in `data/screenshots.ts`.
De ruwe opnames komen niet van het externe voorbeeld-PDF-rapport; er is niets daaruit gebruikt.

## TODO voor de coach (voor publicatie)

- Gedaan: hoofden onherkenbaar gemaakt in alle schermafbeeldingen met mensen (`live`, `kiezen`, `speler`, `ploeg`); contactnaam en -adres
  (Jos Pape) staan in `i18n/site.ts` en alleen op de privacyverklaring. Vervang je een afbeelding met mensen, blur dan eerst alle hoofden.
- **TODO: Play Store-URL** in `i18n/site.ts` (`playStoreUrl`); leeg = knop "binnenkort".
- **TODO: privacyverklaring** nalopen tegen de definitieve app (machtigingen, versie, datum).
- **TODO: app-icoon.** De Android-app heeft nog geen eigen launcher-icoon; `public/icon.svg` is een tijdelijk eigen merkje. Vervangen zodra het app-icoon er is.
- Uitrol: niet uitgevoerd; zie `DEPLOY.md`. Pas na go-ahead van de coach.
