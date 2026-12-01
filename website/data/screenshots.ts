// Schermafbeeldingen van de app. Eenvoudig te wisselen: vervang het webp-bestand in public/screenshots/
// (of maak het opnieuw met scripts/make-screenshots.sh) en pas hier zo nodig de maten aan.
// Teksten (alt, bijschrift) staan in i18n/nl.ts onder shots.items.
//
// De beelden met mensen (`people: true`) komen uit testvideo's van de coach. Op die beelden zijn alle hoofden
// onherkenbaar gemaakt (geblurd) voordat ze in de repo kwamen. Vervang je zo'n bestand, maak dan ook de hoofden onherkenbaar.
export type Shot = { id: string; file: string; width: number; height: number; group: 'live' | 'analyse' | 'crew'; people: boolean; hidden?: boolean }

export const SHOTS: Shot[] = [
  { id: 'home', file: 'home.webp', width: 720, height: 1487, group: 'live', people: false },
  { id: 'live', file: 'live.webp', width: 1280, height: 486, group: 'live', people: true },
  { id: 'kiezen', file: 'kiezen.webp', width: 720, height: 1487, group: 'live', people: true },
  { id: 'speler', file: 'speler.webp', width: 720, height: 933, group: 'live', people: true },
  { id: 'kentallen', file: 'kentallen.webp', width: 720, height: 1487, group: 'analyse', people: false },
  { id: 'odiagram', file: 'odiagram.webp', width: 720, height: 1487, group: 'analyse', people: false },
  { id: 'odiagram-alle', file: 'odiagram-alle.webp', width: 720, height: 1487, group: 'analyse', people: false },
  { id: 'snelheden', file: 'snelheden.webp', width: 720, height: 1487, group: 'analyse', people: false },
  { id: 'web', file: 'web.webp', width: 720, height: 1487, group: 'analyse', people: false },
  { id: 'ploeg', file: 'ploeg.webp', width: 720, height: 1487, group: 'crew', people: true },
  { id: 'ploeg-curven', file: 'ploeg-curven.webp', width: 720, height: 1487, group: 'crew', people: false }
]

export const visibleShots = () => SHOTS.filter((s) => !s.hidden)
