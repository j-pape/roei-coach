# Ground-truthformaat (referentie voor scoring)

Eén klein JSON-bestand per video in `lab/eval/groundtruth/<clip>.json` (zonder video). Wordt gebruikt door `lab/eval/score.mjs` en kan in het lab (paneel "Referentie: gewrichten aanklikken") worden geladen en bewerkt. Type-definitie: `lab/src/analysis/groundtruth.ts`.

```json
{
  "formatVersion": 1,
  "clip": { "id": "31", "fileName": "WhatsApp Video ... .mp4", "width": 848, "height": 480, "durationSec": 10.8 },
  "source": "developer",            // "developer" of "coach"
  "annotator": "Claude (developer agent), handmatig aangeklikt op ingezoomde uitsneden",
  "date": "2026-11-28",
  "note": "Developer ground truth: nog te controleren door de coach. ...",
  "side": "left",                   // naar de camera gerichte zijde van de roeier
  "eventRange": { "startSec": 0, "endSec": 12 },   // optioneel: bereik waarin de events volledig zijn geannoteerd
  "events": [ { "type": "catch", "timeSec": 2.38, "confidence": "medium" }, { "type": "finish", "timeSec": 3.30, "confidence": "low" } ],
  "eventsConfidence": "vrije tekst: zekerheid en definitie",
  "jointFrames": [
    { "timeSec": 2.4021, "tag": "catch",
      "joints": { "shoulder": { "x": 0.53, "y": 0.41, "unsure": false }, "knee": { "x": 0.61, "y": 0.52, "unsure": true } } }
  ]
}
```

## Velden

- `source`: `developer` = aangeklikt door de ontwikkelaar (AI-agent); controle door de coach volgt. `coach` = door de coach gemarkeerd. De scoring behandelt beide gelijk.
- `eventsSource` / `eventsAnnotator` / `eventsNote` *(optioneel)*: wie de **events** markeerde, als dat een ander is dan `source` (dat dan alleen voor de joints geldt). Voorbeeld J07: events van de coach (`"coach"`), joints van de ontwikkelaar. Ontbreekt het veld, dan geldt `source` voor beide.
- `unannotatedRanges` *(optioneel)*: lijst `[start, einde]` in seconden waarin niet is geannoteerd. Detecties in zo'n bereik tellen niet als "extra" en worden niet gematcht; SPM-fouten over een haal die in zo'n bereik valt tellen niet mee. `seat` *(optioneel)*: de roeier waarop de annotatie slaat bij ploegen (bijv. `slag`, `boeg`). Waarden: `slag`, `2` .. `8`, `boeg`; ontbreekt = `slag`. Het lab exporteert `seat` altijd en voegt voor andere plaatsen `.<plaats>` aan de bestandsnaam toe (zie `docs/golden-data.md`).
- `events`: catch en finish in mediatijd (zelfde tijdas als `frames[].timeSec` in de `.roei.json`-exports). Definitie: **catch** = het blad komt in het water / de handen zijn aan de voorkant gestopt (omkeerpunt vooraan); **finish** = het blad verlaat het water / de handen zijn bij het lichaam (omkeerpunt achteraan). `confidence`: `high` (±1 frame), `medium` (±0,1 s), `low` (±0,2-0,3 s). `eventRange`: detecties buiten dit bereik tellen niet als "extra".
- `jointFrames[]`: per geannoteerd videoframe (`timeSec` = mediatijd van dat frame) de gewrichten en bootpunten. `tag`: `catch`, `finish`, `drive`, `recovery` of `other`. Ontbrekend punt = niet te zien (niet geannoteerd). Voor de meetlat van het schuiven staan bij J03, J06, J06-boeg en J07 elk 30 frames over 3 opeenvolgende halen: per haal 1 catch, 3 `drive`, 1 `finish` en 5 `recovery` (op 15, 35, 55, 75 en 90% van de recover), met schouder, heup, pols en dol.
- Gewrichten (7, in vaste klikvolgorde): `foot` (midden van de schoen), `ankle`, `knee`, `hip`, `shoulder`, `elbow`, `wrist` (pols/hand), allemaal op de naar de camera gerichte zijde (`side`: `left` of `right` van de persoon, MediaPipe-conventie). Coördinaten: volledig frame, genormaliseerd 0..1, x naar rechts en y naar beneden (zelfde als de landmarks in `keypoints-schema.md`).
- Bootpunten *(optioneel, sinds 5 december 2026)*: `oarlock` (de dol: het draaipunt van de riem aan de camerazijde) en `footboard` (een vast punt op het voetenbord, alleen als dat te zien is). Ze staan in dezelfde `joints` van het frame, na de 7 gewrichten, en hebben dezelfde vorm (`x`, `y`, `unsure`). Oudere bestanden hebben ze niet; lezers die ze niet kennen negeren ze (`score.mjs` kent alleen de 7 gewrichten, dus de PCK verandert niet). Ze dienen als vast bootpunt in de meting van het schuiven van de landmarks (`lab/eval/landmark-drift.mjs`).
- `unsure: true`: het punt is niet zeker (afgedekt, onscherp, gegokt). Zulke punten tellen niet mee in PCK.

## Definitie van de punten (vaste anatomische plek)

Voor de meetlat van het schuiven van de landmarks (rug = schouder t.o.v. heup) moet elk punt in elk frame op **dezelfde plek van het lichaam** liggen, wat de houding ook is. Daarom:

- **Schouder** (`shoulder`) = het midden van de schouderkop (acromion-gebied, waar de bovenarm in de romp aansluit), gezien van opzij. Niet de voorkant van de arm, niet de rand van de rug of de hals. Bij een romp die voorover hangt of een gestrekte arm blijft het punt op de schouderkop; hij ligt ongeveer midden in de dikte van de romp, op het hoogste punt van de arm-aanzet.
- **Heup** (`hip`) = de heupkop (trochanter) ter hoogte van de zitting: het draaipunt tussen romp en bovenbeen, ongeveer halverwege de achterkant van de bil en de voorkant van het bovenbeen. Niet de achterrand van de broek of het bovenbeen.
- **Hand** (`wrist`, de sleutelnaam blijft `wrist` voor compatibiliteit) = het midden van de **vuist op het handvat** van de hand aan de camerazijde, niet de pols zelf (MediaPipe-`wrist` ligt systematisch iets achter de hand, richting de onderarm). Liggen de twee handen over elkaar of boven elkaar, dan is het de hand van de naar de camera gerichte arm; bij twijfel `unsure`. Alleen voor J03 vel 2 (frames #13 t/m #24, 4,82 tot 7,55 s) is dit al zo nagelopen; de andere frames en clips volgen per vel na controle door de coach en hebben nog het punt op of vlak voor de pols.
- **Dol** (`oarlock`) = de **dolpen**: de verticale as waar de draaidol om draait, vast aan de uitlegger en dus een vast bootpunt. In het beeld: de bovenkant van de pen, of het zichtbare draaipunt boven op de draaidol (het kleine zwarte of teal blokje tussen de gele delen van de kraag, of het zwart-witte blokje op de pen bij de 1x). **Niet** de gele kraag/mouw zelf: die zit om de riem en beweegt met de riem mee langs de pen (een eerdere versie klikte op de kraag; dat gaf een schijnbaar fasepatroon in de bootreferentie). Op frames waar de riem over de dol heen staat, volgt het punt het zichtbare blokje of de bovenkant van de pen.
- **Voetenbord** (`footboard`) = een vast punt op het voetenbord of de schoenplaat, alleen als het zichtbaar is (meestal verborgen achter de schoen en de roeier); anders weglaten.

Een punt dat achter iets verdwijnt (struiken, de riem, de andere arm) wordt weggelaten of als `unsure` gemarkeerd, niet gegokt.

## Koppeling aan de landmarks (scoring)

`foot` = gemiddelde van hiel (29/30) en voorvoet (31/32); de andere zes gewrichten zijn de landmarks van dezelfde zijde (schouder 11/12, elleboog 13/14, pols 15/16, heup 23/24, knie 25/26, enkel 27/28). Een export-frame hoort bij een ground-truth-frame als de mediatijd binnen 1,5 analyseframe ligt.

## Metrieken (`lab/eval/score.mjs`)

- **PCK@0.2·torso** (strikt) en @0.5·torso (ruim): aandeel punten dat binnen die afstand van het referentiepunt ligt; torso = afstand geannoteerde schouder-heup in dat frame (pixels). Een frame zonder persoon of zonder geanalyseerd frame telt als mis. Ook apart voor frames met `tag: catch`.
- **Haalmetrieken**: koppel elke referentie-catch/-finish aan de dichtstbijzijnde nog vrije detectie binnen 0,4 s. Recall = gekoppeld / referentie. Extra = niet-gekoppelde detecties binnen `eventRange` (per referentie-catch). SPM-fout = mediaan |SPM gedetecteerd − SPM referentie| per haal. Tijdfouten (ms): mediaan en p90 van |gedetecteerd − referentie|, plus de mediaan met teken (systematische offset).

## Kalibratie met de coach (J03-1, J03-2 en J03-3)

De coach heeft de vellen 1 en 2 van J03 (frames #1 t/m #30, 3 opeenvolgende halen) in meerdere rondes beoordeeld en goedgekeurd (stippen, keuzevel A t/m E, kleine bijstellingen van 4 tot 7 px). Hieronder staat per fase de **gemiddelde correctie van mijn allereerste annotatie naar de goedgekeurde versie**, in romplengtes (T = 66 px), in een assenstelsel ten opzichte van de kijkrichting: "achter" = naar de rug van de roeier (bij J03 naar rechts in beeld), "omhoog" = omhoog in beeld. Negatief = de andere kant op. n = aantal frames (J03-1, J03-2 en J03-3 samen, 30 frames).

| punt | fase | n | achter (T) | omhoog (T) |
|---|---|---|---|---|
| schouder | catch | 3 | +0,04 | +0,02 |
| schouder | drive | 9 | +0,08 | +0,05 |
| schouder | finish | 3 | +0,07 | +0,05 |
| schouder | recover | 15 | +0,05 | +0,02 |
| heup | catch | 3 | −0,03 | −0,02 |
| heup | drive | 9 | −0,04 | +0,04 |
| heup | finish | 3 | −0,08 | +0,06 |
| heup | recover | 15 | −0,05 | +0,03 |
| hand | catch | 3 | −0,07 | 0,00 |
| hand | drive | 9 | −0,08 | +0,08 |
| hand | finish | 3 | −0,13 | +0,10 |
| hand | recover | 15 | −0,06 | +0,03 |

Per frame varieert het sterk (drive-schouder in J03-2: #13, #22 en #23 onveranderd, #14 +0,27 T achter en +0,13 omhoog, #24 +0,15 en +0,10); de gemiddelden zijn dus een startwaarde, geen regel. Wat dit zegt:

- **Schouder:** mijn eerste inschatting lag gemiddeld iets te ver naar voren en te laag: ongeveer 0,08 T bij de drive, 0,07 bij de finish, 0,03 tot 0,05 bij catch en recover. Het midden van de schouderkop ligt in de dikte van de romp, niet bij de armaanzet aan de voorkant. Bij gestrekte arm en voorovergebogen romp maakte ik die fout het vaakst. Bij J03-1 zijn de fasecorrecties de eerste stap geweest; de coach stelde daarna nog 4 tot 7 px bij per frame (#1 en #11 hoger, #5 hoger en iets naar voren, #6 iets naar achteren, #12 iets naar voren).
- **Heup:** de voorgaande tekst zei "de heup 0,05 tot 0,1 T naar voren". Dat was te veel voor de drive van J03-1: daar vond de coach de heup te ver naar voren (#2 en #3, 6 px terug). De goedgekeurde heup ligt in de drive gemiddeld nog maar 0,04 T voor mijn eerste punt (J03-1 alleen 0,01 T), bij de finish 0,10 T en bij de recover 0,05 T. Gebruik voor de drive dus geen heupcorrectie, bij finish en recover hooguit 0,05 T naar voren, en kijk per frame.
- **Hand:** het punt ligt op de vuist op het handvat, niet op de pols (zie de definitie hierboven): gemiddeld 0,04 tot 0,14 T verder naar voren en 0,0 tot 0,14 T hoger dan mijn eerste punt. Bij overlappende handen is de camerahand soms de bovenste vuist (J03 #7).
- Een oordeel van de coach over "de cirkel" gaat over het model (MediaPipe), niet over de referentie; dat is geen correctie op de GT.
- Bij nieuwe vellen pas ik deze fasecorrecties eerst toe op mijn eigen annotatie (schouder en hand, heup alleen bij finish en recover), bekijk daarna elk frame op de ingezoomde uitsnede en stel bij waar een punt duidelijk naast de schouderkop of heup ligt; de coach controleert daarna.
- **Les J03-3 (hand bij finish en recover):** de coach vond mijn voorwaartse handcorrectie bij finish en recover te groot (#25: het model zat er goed, #26: te ver naar voren, #29: 5 px te ver naar voren, #28: de bovenste vuist). In de tabel hierboven zit het eindresultaat van die ronde: finish −0,13 T en recover −0,06 T zijn dus nog een bovengrens. Voor nieuwe clips: begin bij finish en recover op de MediaPipe-handpositie (die ligt daar vaak goed), neem hooguit de helft van de tabelwaarde (finish ca. −0,06 T, recover ca. −0,03 T, omhoog ca. +0,03 T) en kies bij twee over elkaar liggende vuisten de bovenste als die op het handvat ligt.

### Kalibratie verschilt per roeier (J06)

De tabel hierboven komt uit J03 (lange mouwen, schouderkop onder het shirt) en is **geen vaste regel**. Bij J06 (slag, kort shirt met zichtbare mouwafsluiting) bleek:

- De MediaPipe-schouder ligt daar in de recover vaak al op de schouderkop; de GT-schouder in de recover is op de MediaPipe-positie gezet (de coach keurde dat goed, met een bijstelling van enkele px per frame).
- De "omhoog"-correctie van de schouder in drive en catch was voor J06 te groot: bij vel 2 moest de schouder in vrijwel alle drive- en catchframes 6 px omlaag. Voor deze roeier hoort daar geen omhoog-correctie, eerder 0 tot 0,1 T omlaag.
- De heupverschuiving naar achteren (12 px bij catch, 6 px bij drive) was bij catch en een deel van de drive te veel: de coach zette de heup bij #21 en #24 voor de helft terug (6 px naar voren). In de recover klopte de kleine correctie naar achteren (6 px) beter dan de eerdere naar voren.
- De hand bleef bij J06 op de originele positie op de vuist (de MediaPipe-hand ligt daar 8 tot 12 px achter de vuist).

Begin bij een nieuwe roeier dus op de eigen blik op de uitsnede en gebruik de tabel hooguit als richting.

