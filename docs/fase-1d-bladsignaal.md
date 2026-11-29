# Fase 1d: blad-in/uit-water-signaal als catch/finish-detector (prototype)

Aanleiding: de coach wil catch (blad het water in) en finish (blad uit het water) zien; het lichaamsgebaseerde signaal komt gemiddeld 150-200 ms te vroeg (catch, met vaste offset te corrigeren) en 200-300 ms te laat en onregelmatig (finish) uit.
Opdracht na de koerswijziging: de blad-inset (v2-framing) is gestopt; het riemmodel is behouden als basis voor een automatisch blad-in/uit-signaal.

Code: `lab/eval/py/roeipy/blade.py` (`depth_signal`, `detect_events`, `angle_events`, `refine_with_depth`, `score_events`), `blade2.py` (riemmodel, `run_v3`), `blade3cli.py` (rekenstap), `bladeevents.py` (signaal, events, scoring).
Uitvoer (gitignored, `lab/eval/out/py/blade/`): `<clip>-bladesignal.json` (`events: [{type, timeSec, confidence}]`, signaalnormalisatie en scores), `<clip>-signal.npz` (diepte `depth` en kans-proxy `s` per frame), `<clip>-oar.npz` (dol, hoek, schachteinde per frame).

## Het riemmodel (van "zoek vrij vanaf de pols" naar "starre lijn")

1. **Dol (pin) als vast draaipunt.** Per frame ligt de riem op een lijn door hand en dol. De dol is vast ten opzichte van de boot; als boot-ankerpunt gebruik ik de enkel/voet (mediaan over ca. 1 s en daarna One Euro). De bootrelatieve dolpositie `p` volgt uit een robuuste kleinste-kwadratensnijding (IRLS, Cauchy) van de riemlijnen van een eerste visuele ronde. Eén klik op de dol in één frame (`--pin-click X,Y,T`) kan dit vervangen. Restfout: mediane loodrechte afstand dol-tot-lijn 12-15 px (J07 12 px, J06 15 px, J03 13 px), p80 20-34 px.
2. **De schacht is zwart.** Per frame wordt in een uitsnede rond de dol een "zwartheid"-kaart berekend uit HSV (relatief donker t.o.v. de omgeving, laag verzadigd, absoluut donker). Riet (groen/bruin), de lichte romp en water scoren daar laag.
3. **Hoek door dynamisch programmeren.** Voor elke hoek (10-170 graden naar beneden, 1,5 graad) wordt de zwartheid langs de lijn door de dol gemeten (+-6 px loodrecht). Een Viterbi-pad over alle frames minimaliseert `-score + lam*(hoekverandering/6 graden)^2 + mu*(hoek - richting hand->dol)^2`. De hoek is daardoor glad **per constructie** (geen hoeksprongen), en de hand-dol-richting werkt als milde prior.
4. **Zichtbare schachtlengte** `e`: de lengte van de aaneengesloten zwarte band vanaf de dol (gaten tot 14 px), mediaan over 5 frames. Het schachteinde = `dol + e * richting`.
5. Kosten: 13-25 ms per frame inclusief decoderen van 1080p (alleen een uitsnede van ca. 10 x 5,8 romplengtes wordt beoordeeld). Geen OpenCV nodig om te porteren (grijs/HSV, boxfilter, bilineair bemonsteren langs lijnen, een maximum).

Eerder (v2-framing, gestopt) gemeten op J07: de blad-inset sprong 9,4 px/frame mediaan en 91 px/frame p95 (v1); een bootvast venster rond de dol beweegt 1,0 px/frame mediaan en 3,6 px/frame p95 en de bladmarker 1,9 / 8,9 px/frame (v1: 13,3 / 94,7). Dat is niet verder herijkt of beoordeeld ("blad in venster"); de aanpak is vervangen door een bredere roeier-inset.

## Signalen en events

- **Blad-diepte-proxy** `d` = (schachteinde-y - dol-y) / romplengte, mediaan over 5 frames; genormaliseerd naar `s` in 0..1 met het 10e en 90e percentiel per clip (s ~ "blad in het water", geen absolute waterlijn nodig). Verwacht gedrag (J07, 5 events gemiddeld): `d` is het laagst (blad boven water) ca. 0,2 s voor de catch en ca. 0,1 s na de finish.
- **Events uit alleen `s`** (hysterese 0,35/0,65, kruising bij 0,5): zwak (zie tabel "depth").
- **Hoekmethode** (referentie): extremen van de gladde riemhoek; piek = catch, dal = finish (teken afhankelijk van de kijkrichting).
- **Hybride** (uitvoer in `events`): type en grove tijd uit de hoekextremen, precieze tijd uit het diepte-signaal (catch = steilste stijging van `s` in [-0,3; +0,5] s rond de piek, finish = steilste daling in [-0,6; +0,2] s rond het dal). Vertrouwen = hoogte van de sprong van `s` over +-0,2 s.

## Scoring (zelfde definities als `lab/eval/score.mjs`: tolerantie 0,4 s; extra = niet-gekoppelde detecties in het geannoteerde bereik per referentie-catch; J03: gat 9,7-17,2 s uitgesloten)

Offset = mediaan (gedetecteerd min coach) in ms; med/p90 = |fout|. Alle cijfers ruw, zonder constante offset, tenzij vermeld. Lichaamsgebaseerd = de bestaande "cycle"-methode in modus `roi` (`lab/eval/out/scoring-J07/J06/J03.md`).

| clip | methode | catch recall % | catch extra % | catch med / p90 | catch offset | finish recall % | finish extra % | finish med / p90 | finish offset |
|---|---|---|---|---|---|---|---|---|---|
| J07 (1x) | lichaam (cycle) | 100 | 0 | 161 / 245 | -161 | 100 | 0 | 218 / 289 | +218 |
| J07 | alleen diepte-signaal | 40 | 90 | 138 / 224 | +138 | 80 | 70 | 281 / 385 | -281 |
| J07 | hoekextremen | 100 | 0 | 100 / 240 | -50 | 80 | 20 | 233 / 287 | +233 |
| J07 | **hybride** | 80 | 20 | 100 / 307 | +67 | 70 | 30 | **33** / 313 | **-33** |
| J06 (2x) | lichaam (cycle) | 92 | 0 | 118 / 309 | +88 | 92 | 0 | 227 / 248 | +227 |
| J06 | alleen diepte-signaal | 50 | 33 | 95 / 132 | -44 | 75 | 58 | 132 / 220 | -127 |
| J06 | hoekextremen | 83 | 8 | 316 / 367 | +316 | 17 | 75 | 250 / 264 | +250 |
| J06 | hybride | 67 | 25 | 150 / 217 | +150 | 25 | 75 | 100 / 127 | -100 |
| J03 (quad) | lichaam (cycle) | 82 | 9 | 165 / 248 | -37 | 82 | 9 | 279 / 332 | +279 |
| J03 | alleen diepte-signaal | 36 | 27 | 207 / 325 | +163 | 40 | 40 | 251 / 325 | +58 |
| J03 | hoekextremen | 91 | 9 | 117 / 243 | -83 | 80 | 20 | 333 / 376 | +333 |
| J03 | **hybride** | 82 | 9 | 100 / 345 | +100 | 90 | 10 | **67** / 253 | **0** |

(Lichaam-cycle: recall/extra staan in de scoringbestanden bij de eerste kolommen; finish-recall is daar gelijk aan de catch-recall aangenomen, ik heb alleen de tijdkolommen overgenomen.)

Met een **constante offset, bepaald op de andere twee clips** (leave-one-out; geen in-sample kalibratie):

| clip | hoek-extremen + offset | hybride + offset |
|---|---|---|
| J07 | catch 150 / 290 (off -150), recall 90; finish **58 / 242** (off -58), recall 90 | catch 191 / 315, finish 250 / 350 (off -250) |
| J06 | catch 366 / 399, recall 67; finish 50 / 103, maar recall 25% | catch 83 / 156 (recall 67); finish 83 / 110, recall 25% |
| J03 | catch 200 / 340 (off -200), recall 82; finish **141 / 330**, recall 100% | catch 124 / 237, recall 82; finish 133 / 293, recall 90 |

## Eerlijke conclusie

1. **De finish is het enige echte winstpunt, en dat is bescheiden.** Met de hybride (diepte-tijd rond de hoek-extremen) is de finishfout op J07 en J03 mediaan 33-67 ms zonder offset (lichaam: 218-279 ms, +218/+279 ms vertekend), maar met p90 250-310 ms en een recall van 70-90%. Dat zijn twee clips met een kleine steekproef (10 finishes elk); op J06 (2x) mislukt het (finish-recall 25%): de riemhoek van de eerste roeier is daar niet goed vast te stellen (twee bladen/roeiers in beeld, de dol-schatting is minder zuiver).
2. **De catch wordt er niet beter van**: hybride 100-150 ms mediaan tegen 118-165 ms voor het lichaam; hoek-extremen alleen geven 100-117 ms (J07, J03) maar 316 ms (J06). De ruwe fouten zijn per clip verschillend (-83 ... +316 ms), dus een enkele constante offset helpt niet betrouwbaar.
3. **Het blad-diepte-signaal alleen** (verticale positie van het schachteinde t.o.v. de dol) volstaat niet: 36-50% recall op de catch en veel extra detecties. Het is wel zichtbaar gerelateerd aan de slag (dieptepiek rond de catch, dal rond de finish), maar de ruis van `e` (zichtbare schachtlengte bij spetter, riet en het blad zelf) is te groot voor een zuivere drempeldetectie.
4. **Wat nog ontbreekt voor een echte "blad raakt het water"-detectie:** een waterlijn per frame (nu alleen een per-clip normalisatie), en een spetter-/bladmeting rond het schachteinde. Een eerste eenvoudige spetter-proxy (aandeel lichte pixels en frame-verschil rond het schachteinde) liet in de vijf J07-events geen scherpe overgang rond de coachmarks zien; het is dus niet voldoende zonder een betere spettermeting.
5. **Aanbeveling:** de riemhoek en de gladde dol-gebaseerde schachtschatting zijn betrouwbaar genoeg als **extra** signaal om de finish te corrigeren (tijd uit de diepte, type uit het lichaam/hoek), maar niet als zelfstandige detector. Eerst de J06-faal (2x) en het vertrouwen (`confidence`) ontwikkelen voordat het in de TS-kern komt; en een grotere ground truth (meer clips met finish-marks) is nodig om een constante finish-offset (hier -250 tot -330 ms voor de hoekextremen) vast te stellen.

## Beperkingen en open punten

- Alleen J07, J06 en J03 (J03: slag-positie van de coach, niet bladmarkering; "alles op basis van de slag positie") zijn gescoord; kleine steekproef (10-12 events per type), cijfers zijn dus indicatief.
- De dol wordt uit eerste-ronde-lijnen geschat (zelf-kalibratie); een klik in één frame zou dat onafhankelijk maken. Niet vergeleken.
- Een optionele debug-video met het signaal onder het beeld is niet gemaakt.
- Het `confidence`-veld is een eenvoudige sprong-grootte; niet gekalibreerd tegen de fout.
