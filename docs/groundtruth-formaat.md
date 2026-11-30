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
- `jointFrames[]`: per geannoteerd videoframe (`timeSec` = mediatijd van dat frame) de gewrichten. `tag`: `catch`, `finish`, `drive`, `recovery` of `other`. Ontbrekend gewricht = niet te zien (niet geannoteerd).
- Gewrichten (7, in vaste klikvolgorde): `foot` (midden van de schoen), `ankle`, `knee`, `hip`, `shoulder`, `elbow`, `wrist` (pols/hand), allemaal op de naar de camera gerichte zijde (`side`: `left` of `right` van de persoon, MediaPipe-conventie). Coördinaten: volledig frame, genormaliseerd 0..1, x naar rechts en y naar beneden (zelfde als de landmarks in `keypoints-schema.md`).
- `unsure: true`: het punt is niet zeker (afgedekt, onscherp, gegokt). Zulke punten tellen niet mee in PCK.

## Koppeling aan de landmarks (scoring)

`foot` = gemiddelde van hiel (29/30) en voorvoet (31/32); de andere zes gewrichten zijn de landmarks van dezelfde zijde (schouder 11/12, elleboog 13/14, pols 15/16, heup 23/24, knie 25/26, enkel 27/28). Een export-frame hoort bij een ground-truth-frame als de mediatijd binnen 1,5 analyseframe ligt.

## Metrieken (`lab/eval/score.mjs`)

- **PCK@0.2·torso** (strikt) en @0.5·torso (ruim): aandeel punten dat binnen die afstand van het referentiepunt ligt; torso = afstand geannoteerde schouder-heup in dat frame (pixels). Een frame zonder persoon of zonder geanalyseerd frame telt als mis. Ook apart voor frames met `tag: catch`.
- **Haalmetrieken**: koppel elke referentie-catch/-finish aan de dichtstbijzijnde nog vrije detectie binnen 0,4 s. Recall = gekoppeld / referentie. Extra = niet-gekoppelde detecties binnen `eventRange` (per referentie-catch). SPM-fout = mediaan |SPM gedetecteerd − SPM referentie| per haal. Tijdfouten (ms): mediaan en p90 van |gedetecteerd − referentie|, plus de mediaan met teken (systematische offset).
