# Catch en finish tegen de events van de coach: conclusies

Alleen lab. Invoer: ruwe landmarks per beeld uit `live-signal-run.mjs` (volgend kader, heavy-30, full-30, full-15, lite-30, heavy-15), vier clips met coach-events (J03 4x, J06 2x slag, J06-boeg 2x boeg, J07 1x).
Daaronder de volledige tabellen (gegenereerd door `npm run catch-finish`).

## Annotatie
- J03: 11 catches / 10 finishes, 9 volledige halen (9,7 tot 17,2 s niet geannoteerd, ca. 3 halen). Events "op basis van de slagpositie" (niet het blad).
- J06 en J06-boeg: 12 / 12, 11 halen. **Dezelfde coach-events** (crew-niveau, bladen goed te zien); J06-boeg is dus geen onafhankelijke meting van de coach, wel van een andere roeier.
- J07: 10 / 10, 9 halen (soms achter struiken lastig; zekerheid van de events overal `medium`, dus +-0,1 s).
- Samen 37 tot 39 gematchte halen, effectief 3 onafhankelijke coach-annotaties. Dat is te weinig om constanten af te stellen, en de coach zelf is op +-100 ms nauwkeurig: een mediane fout van 30 tot 80 ms is al op de ruisbodem.

## Resultaat
Winnaar (kandidaat C1d + F1d, in de analyse `strokes.eventDefinition = 'blade'`): **catch = tijdstip van de grootste stijgsnelheid, finish = tijdstip van de grootste daalsnelheid van de pols t.o.v. de heup (romplengtes)**, gezocht in een venster rond de app-extrema (catch -0,6/+0,45 s, finish -0,6/+0,2 s), Gauss 0,08 s. Geen afgestelde constante; fysiek: de handen gaan omhoog als het blad erin gaat en omlaag ("tap down") als het eruit gaat.

| causaal, mediaan abs fout (p90) ms | catch app | catch nieuw | finish app | finish nieuw |
|---|---|---|---|---|
| heavy-30 | 242 (350) | 44 (112) | 275 (327) | 62 (132) |
| full-30 | 215 (334) | 31 (116) | 273 (319) | 85 (164) |
| full-15 | 248 (342) | 46 (180) | 279 (386) | 76 (159) |

Per clip (mediaan met teken, J03 / J06 / J06-boeg / J07): catch app 205 / 284 / 141 / -164 (full-30) tegen nieuw -4 / 33 / 10 / 43; finish app 309 / 282 / 248 / 239 tegen nieuw 84 / 4 / 124 / 13.
De spreiding tussen clips van de catch-offset gaat van 447 naar 47 ms (full-30); bij de finish blijft het ongeveer 120 ms (J03 +84 en J06-boeg +124 liggen hoger; J03 is door de coach op slagpositie gemarkeerd).

Haal : recover (som recover / som haal over de gematchte halen, "1 : x"), full-30, coach tussen haakjes:

| clip | coach | app nu | nieuw |
|---|---|---|---|
| J03 | 2.48 | 1.94 | 2.12 |
| J06 | 1.95 | 1.93 | 2.09 |
| J06-boeg | 2.02 | 1.76 | 1.83 |
| J07 | 1.63 | 0.94 | 1.70 |

heavy-30: app 2.10 / 2.01 / 1.76 / 0.93, nieuw 2.19 / 2.00 / 2.24 / 2.16; full-15: app 1.21 (6 van 9 halen) / 2.09 / 1.81 / 0.99, nieuw 1.42 (idem) / 2.09 / 1.87 / 1.74.
Gem. fout in aandeel haal van de cyclus: 5.7 / 6.1 / 6.3 %-punt (bias +4.5 / +5.2 / +5.3) naar 3.6 / 4.0 / 4.2 (bias -1.8 / +0.7 / +1.0). SPM-fout per haal 1.5 naar 0.6 tot 0.9 (catch-tot-catch wordt stabieler).

## Wat het niet is
- Een vaste verschuiving werkt voor de catch niet (LOCO: mediane fout 109 tot 117 ms, J07 -314 tot -453 ms) en voor de finish wel (-0,25 tot -0,3 s: 29 tot 52 ms), maar dat is een constante afgesteld op drie roeiers; als alleen-finish-correctie met C1d als catch (CI+F9) geeft het een iets te lange recover (bias -1.6 tot -3.6 %-punt). Niet gekozen.
- Handpositie-snelheid die onder een fractie van de piek zakt (C2/F2), zitting vooraan, kniehoek, ellebooghoek, absolute polshoogte: allemaal slechter of niet stabiel over de clips (zie tabellen). Zitting (heup t.o.v. enkel) en kniehoek geven bij de catch 130 tot 160 ms mediane fout en ontbreken in J03 vaak (enkel niet zichtbaar).
- Boot/hull-beweging is niet gebruikt (zit niet in de landmark-runs).

## Risico's en kanttekeningen
- Selectie: 4 clips, 3 onafhankelijke coach-annotaties; varianten (sigma, referentie schouder/heup, vensters) zijn op dezelfde clips vergeleken. De gekozen variant heeft geen afgestelde constante, maar de keuze heup i.p.v. schouder (p90 lager, ratiofout lager in 4 van 5 configs) is niet onafhankelijk getoetst.
- J07 catch hangt van het zoekvenster af (+43 ms met -0,6/+0,45, +31 ms met -0,5/+0,3, maar ratio J07 1.38 met -0,8/+0,6): de catch ligt daar tegen de rand van het venster doordat de app-catch 150 ms *vóór* de coach-catch ligt. Venster niet verder verruimen.
- De ratio blijft per haal onzeker: een fout van 100 ms in de drive (0,85 s) is al 0,25 in de verhouding. Gem. abs fout per haal 0.27 tot 0.38 (app 0.39 tot 0.41). Op J07 varieert de nieuwe ratio per model (1.26 tot 2.16 tegen 1.63).
- Het anker is nog de handpositie-detectie: bij slechte ankers (J03 op full-15, 6 van 9 halen gevonden) is ook de nieuwe ratio slecht (1.42 tegen 2.51).
- Live: de nieuwe events liggen eerder dan het anker; de detectie zelf (vertraging, venster van 12 s elke 300 ms) verandert niet, maar de getoonde catch/finish van de laatste haal kan verspringen als het anker verschuift.
- Geen blad-zicht gebruikt: voor een 2x/4x met blad niet in beeld is de definitie een proxy voor het blad.
- Meer annotatie (nodig om dit hard te maken): coach markeert catch (blad in) en finish (blad uit) in 3 tot 4 extra clips van verschillende roeiers (liefst 1x, 2x, 4x/8+, verschillende camerastanden) met minstens 10 opeenvolgende halen per clip, en bij voorkeur 2 clips opnieuw met hoge zekerheid (`high`, +-1 frame, bladen goed zichtbaar) en 30 fps. Dan is een echte hold-out mogelijk.

## Porten naar android/core (gedaan, standaard uit)
- `lab/src/analysis/strokeEvents.ts` (handHeightSeries, refineStrokeEvents; ca. 100 regels) naar `Strokes.kt`/`assembleStrokes`-omgeving, plus de optie `eventDefinition` in de params.
- De hook staat in `derive` direct na `detectStrokes` en vóór de robuuste tempo-stap.
- Golden: de optie staat standaard uit (`'hand'` of afwezig, niet in `DEFAULT_PARAMS`), dus bestaande golden-bestanden en exports blijven gelijk. Zet je de optie aan, dan veranderen catch/finish-tijden, drive/recovery, SPM-per-haal en alles dat daarvan afgeleid is (strokeMetrics, KPI's per fase, crew-timing) en moeten de golden-bestanden opnieuw worden gegenereerd en daarna door de Kotlin-golden-tests worden gedekt (zelfde Gauss/parabool, getal voor getal; let op de gaten-regel van 0,25 s en de volgorde-bewaking).
- Nodig in Kotlin: wrist/hip/shoulder-zichtbaarheid en de romplengte uit dezelfde gladgestreken landmarks als `frameSignals`; geen nieuwe invoer.
