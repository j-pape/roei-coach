// Schermafbeeldingen van de app. Eenvoudig te wisselen: vervang het webp-bestand in public/screenshots/
// (of maak het opnieuw met scripts/make-screenshots.sh) en pas hier zo nodig de maten aan.
// Teksten (alt, bijschrift) staan in i18n/nl.ts onder shots.items.
//
// TODO(coach): de beelden met mensen (`people: true`) komen uit de testvideo's van de coach en tonen echte roeiers.
// Voor publicatie moet de coach bevestigen dat die mensen toestemming hebben gegeven. Zonder toestemming:
// vervang de bestanden of zet `people` op true en `hidden: true` om ze van de site te halen.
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
