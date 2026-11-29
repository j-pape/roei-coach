# Fase 1d — Blad-volgcamera: haalbaarheid (28-11)

*Rapport van developer 2, vastgelegd door de lead. Methode en details: `docs/blade-tracking.md`. Video's: `lab/eval/out/py/blade/` (`J07-blade.mp4`, `J06-blade.mp4`, `31-blade.mp4`, `hybrid/31-blade.mp4`).*

## Methode
1. **Geometrische schatting:**
   - Blad = dol + r·(dol − hand), r ≈ 2,3.
   - De dol is een vaste afstand vanaf de voet, in torso-lengtes, per clip gekalibreerd.
2. **Visueel:** de steel wordt gezocht als rechte lijn vanaf de pols (16–164°, lokaal contrast). Het einde van de lijn is het blad.
3. **Stabiele inzet:**
   - de uitsnede is constant 6 T breed;
   - One Euro-afvlakking;
   - bij gaten 0,3 s vasthouden, daarna terugvallen op de geometrische schatting.

## Resultaten
Blad in de inzet; oordeel op het oog, door één beoordelaar.

| clip | variant | gelijk verdeeld (30) | catch ±0,2 s (15) | finish ±0,2 s (15) |
|---|---|---|---|---|
| J07 (1x) | steel-visie | 60% | 87% | 60% |
| J07 | alleen geometrie (gekalibreerd op visie) | 63% | – | – |
| J07 | visie binnen 3 T van geometrie | 50% | – | – |
| J06 (2x) | steel-visie | 77% | 100% | 53% |
| J06 | alleen geometrie | 63% | – | – |
| 31 (848x480) | steel-visie | 40% | – | – |
| 31 | alleen geometrie | 60% | – | – |
| 31 | hybride | ~53% | – | – |

## Conclusies
- **Haalbaar en goed bij de catch op 1080p:** het blad zit in 28 van de 30 frames in de inzet.
- **De finish en de recover zijn zwak:** het blad zit in 17 van de 30 frames in de inzet. De steel ligt dan bijna horizontaal en loopt op in de romp en de rigger.
- **Geometrie alleen volstaat niet.** Een fout in de dolpositie wordt ×3,3 vergroot.
- **Visie is nodig maar ook niet genoeg:** de richting klopt, de lengte is zwak.
- **Faalwijzen:**
  - finish en recover;
  - spetters en blad onder water;
  - riet op de voorgrond;
  - het tweede blad in een 2x;
  - de verre riem;
  - een steile steel van dichtbij (clip 31).
- **Kosten:** ~50 ms per frame in Python op 1080p, volledig beeld. Op een uitsnede is dat naar schatting < 5 ms in TS/Kotlin; dat is niet gemeten. Geen OpenCV nodig.
- **Aanbeveling:**
  - de steel-lijn vanaf de pols als hoofdbron gebruiken;
  - de dol kalibreren met één klik;
  - een hybride lengte gebruiken;
  - de inzet vasthouden bij lage zekerheid;
  - nog niet aangetoond op WhatsApp-kwaliteit en kleine roeiers.
- **Observatie (niet gemeten):** de intrede van het blad en de spetter zijn rond de catch-markeringen van de coach zichtbaar te volgen. Dat is mogelijk een extra catch-signaal.
