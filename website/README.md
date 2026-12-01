# Website roei-coach.nl

Promotiesite van de app: Nuxt 4, statisch gegenereerd (zelfde aanpak als `../jospape`), Nederlandstalig. Pagina's: home (`/`),
schermafbeeldingen (`/schermafbeeldingen/`), hulp (`/hulp/`), privacyverklaring (`/privacy/`). Geen cookies, geen analyse,
geen externe lettertypen of scripts (systeemlettertypen); de Nginx-CSP laat alleen eigen bronnen toe.

## Draaien (Docker, alleen 127.0.0.1)

```sh
cd website
docker compose up -d --build --wait site      # http://127.0.0.1:5175
docker compose down                           # stoppen
BASE_URL=http://site docker compose --profile qa run --build --rm qa                        # Playwright desktop + mobiel
BASE_URL=http://site docker compose --profile qa run --rm qa node scripts/check-links.mjs   # linkcheck
```

Poort 5175 (5173/5174 zijn het lab). Schermafbeeldingen van de tests opslaan: `SHOT_DIR=<map> docker compose --profile qa run ...`.
Lighthouse zit in de qa-image (zie `Dockerfile.browser`; `npx lighthouse http://site/ --chrome-flags="--headless=new --no-sandbox"`).

## Structuur

```
i18n/nl.ts          ALLE teksten (centraal; Engels later: i18n/en.ts met dezelfde vorm, registreren in i18n/index.ts)
i18n/site.ts        in te vullen instellingen: contactadres, Play Store-URL, datum privacyverklaring
data/screenshots.ts lijst met schermafbeeldingen (bestand, maat, mensen ja/nee, verbergen)
public/screenshots  de webp-afbeeldingen; scripts/make-screenshots.sh maakt ze uit ruwe app-opnames
pages/ components/  Vue-pagina's en componenten (geen vaste tekst)
deploy/ DEPLOY.md   Nginx-configs, deploy-hook, deploy.sh (standaard droogloop) en het runbook
```

## Schermafbeeldingen wisselen

Vervang een bestand in `public/screenshots/` (zelfde naam, webp) of pas `scripts/make-screenshots.sh` aan en draai het opnieuw.
Teksten (alt en bijschrift) staan in `i18n/nl.ts` onder `shots.items`. Een afbeelding verbergen: `hidden: true` in `data/screenshots.ts`.
De ruwe opnames komen niet van het externe voorbeeld-PDF-rapport; er is niets daaruit gebruikt.

## TODO voor de coach (voor publicatie)

- **TODO: toestemming van de getoonde personen.** `live`, `kiezen`, `speler` en `ploeg` in `data/screenshots.ts` (`people: true`) tonen
  echte roeiers uit de testvideo's van de coach (klein in beeld, wel herkenbaar). De coach moet bevestigen dat zij toestemming hebben
  gegeven voor publicatie op de site, anders de beelden vervangen of verbergen.
- **TODO: contactadres** in `i18n/site.ts` (`contactEmail`). Tot die tijd toont de privacyverklaring een zichtbare invulplek.
  Het adres staat niet in de repo.
- **TODO: Play Store-URL** in `i18n/site.ts` (`playStoreUrl`); leeg = knop "binnenkort".
- **TODO: privacyverklaring** nalopen tegen de definitieve app (machtigingen, versie, datum).
- **TODO: app-icoon.** De Android-app heeft nog geen eigen launcher-icoon; `public/icon.svg` is een tijdelijk eigen merkje. Vervangen zodra het app-icoon er is.
- Uitrol: niet uitgevoerd; zie `DEPLOY.md`. Pas na go-ahead van de coach.
