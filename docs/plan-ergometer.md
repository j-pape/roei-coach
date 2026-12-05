# Plan: Ergometer-stand (Concept2 PM5 en WaterRower via Bluetooth)

Status: **gebouwd (stappen A tot G, versie 0.7.0, 2 december 2026); nog te valideren op een PM5 en op meer WaterRower-monitoren, zie onder.** Eerder: akkoord 2 december 2026: (1) analyse alleen in Kotlin, geen lab-tweeling; (2) roeier kiezen = tikken in beeld + naam, geen profielen; (3) geen apparaten beschikbaar tijdens de bouw: testen met de demo's, later verifiëren op een WaterRower (thuis) en een PM5 (vereniging). Opgesteld 2 december 2026 na onderzoek van de codebase, de officiële Concept2 PM5 Bluetooth Smart Interface Definition (rev. 1.30, 2022) en de Bluetooth SIG FTMS-definities (Assigned Numbers en GSS Rower Data). USB (WaterRower S4) valt buiten dit plan.

## Uitgangspunten

- **Platform:** Android (Kotlin, Jetpack Compose, minSdk 29). Bluetooth gaat via de standaard Android-BLE-API (`BluetoothLeScanner` en `BluetoothGatt`). Er komt **geen nieuwe bibliotheek** bij.
- **Privacy:** Bluetooth heeft geen internet nodig. De app houdt **geen INTERNET-machtiging**. Alle data (video, ruwe Bluetooth-data, analyse, rapport) blijft in de app-map op het toestel. "Verwijderen" en "Alles wissen" ruimen alles op.
- **De ergometerlaag staat vanaf dag 1 klaar** voor meerdere apparaten. Er is een interface `ErgometerSource` met `capabilities`. Concept2 PM5 en WaterRower/FTMS zijn de twee adapters, de demo's (mock) de derde en vierde. Er hoeft dus later niets omgebouwd te worden.
- **Alleen in de app, niet op de website.** De website heeft geen Bluetooth en analyseert alleen geüploade beelden.

## Wat de apparaten leveren

| | Concept2 PM5 | WaterRower / FTMS |
|---|---|---|
| Krachtcurve | ja, per haal, ná de haal (dus "live" = vorige haal) | **nee** |
| Per haal | haaltijd, recovery-tijd, haallengte, piek- en gemiddelde kracht, arbeid, haalvermogen | alleen tellerstand halen, tempo, afstand, split, vermogen, (hartslag) |
| Tijd op het apparaat | elapsed time in 0,01 s in elk bericht | alleen hele seconden, en soms onbetrouwbaar (bekende sprong terug in oude firmware) |
| Dragfactor | ja | nee |
| Hartslag | ja, als er een band aan de PM5 gekoppeld is | mogelijk (veld aanwezig, niet bevestigd) |
| Updatefrequentie | gebeurtenissen per haal; status tot 4x per seconde | ca. 1x per seconde (te meten) |
| **Synchronisatie** | **exact**: begin krachtcurve ↔ inpik in de video | **per haal**: haalnummer ↔ gedetecteerde haal |

Zeker uit de officiële bron: de UUID's en de klassieke krachtcurve (0x003D, little-endian, max. 288 bytes over meerdere berichten), de stroke data (0x0035, kracht in 0,1 lbf) en de FTMS Rower Data-velden en flags.

Onzeker en pas te bevestigen met een echt apparaat:
- **Het nieuwe krachtcurve-formaat.** Volgens Concept2 kwam het in **maart 2026** (firmware .062), niet in september 2025. De details (kracht per haalafstand, characteristic 0x0043) komen van één open-sourceproject. Ik bouw het in met automatische terugval op het oude formaat.
- **De eenheid van de krachtpunten** (lbf of 0,1 lbf). Ik controleer die per haal tegen de piekkracht.
- **De velden die de ComModule echt stuurt.**

## Synchronisatie

1. **Klokken.** Elk Bluetooth-bericht krijgt bij ontvangst de telefoonklok (`elapsedRealtimeNanos`). De camera-opname slaat voortaan ook zijn absolute klok op. Die tijd is nu relatief, met een paar honderd ms onzekerheid (zoals bij gps). Zo komen video en Bluetooth op dezelfde tijdas.
2. **PM5 (exact).**
   - De PM5-klok (0,01 s) wordt met een lineaire fit (offset + drift) op de telefoonklok gelegd. Bluetooth-vertraging is altijd positief, dus de fit gebruikt de onderrand.
   - Daarna wordt per haal het begin van de krachtcurve (eind drive − drivetijd) gekoppeld aan de inpik uit de videodetectie.
   - De mediaan van de verschillen is de offset. Een robuuste lijn door de verschillen corrigeert de drift doorlopend.
   - Er zit een bekende vertraging tussen de video-inpik en het begin van de kracht. Die laat ik zien, en de schuif corrigeert hem.
3. **WaterRower (per haal).**
   - Het moment waarop het aantal halen omhooggaat, wordt grof gekoppeld aan de video-halen. Ik zoek de beste verschuiving in haalnummers, met het tempo als controle.
   - In de UI en het rapport staat "synchronisatie per haal (± ca. 1 s)".
4. **Handmatige schuif (± ms).** Deze wordt per sessie opgeslagen.
5. **Ruwe data.** Alle ruwe Bluetooth-berichten met beide tijdstempels gaan apart in de sessiemap (`erg-raw.jsonl.gz`). Synchronisatie en analyse kunnen later opnieuw worden berekend. Er wordt tijdens de opname direct naar bestand geschreven, zodat er bij een crash niets verloren gaat.

## Stappen (elk afzonderlijk te bekijken)

### Stap A: kern zonder apparaat (core, alleen Kotlin, tests)
- `core/erg/`:
  - `Pm5Parser`: status, stroke data en krachtcurve, oud en nieuw formaat, plus de samenvoeging van de curve uit losse berichten.
  - `FtmsRowerParser`: flags, alle optionele velden en samenvoegen bij "More Data".
  - `ErgSample` en `ErgStroke` en `Capabilities`.
  - `ErgSync`: klokfit, koppeling per haal, offset, drift en de schuif.
- Tests met voorbeeldbytes uit de specificatie. Bij FTMS meerdere flag-combinaties, waaronder de echte ComModule-flags 0x0B2C. Ook een afgebroken curve, ontbrekende velden en synthetische synchronisatie met bekende offset en drift.
- **Te zien:** groene tests en een korte uitleg per parser.

### Stap B: ergometerlaag en demo's (app)
- `erg/ErgometerSource` (interface):
  - `connect`, `disconnect` en `state`;
  - een stroom van `ErgEvent` met tijdstempels;
  - `capabilities` = { forceCurve, strokeEvents, power, strokeRate, heartRate, splitPace, dragFactor, updateRateHz, syncMode = EXACT | PER_STROKE }.
- `Pm5Source` en `FtmsRowerSource`. Beide lezen alleen. Bij FTMS schrijven we nooit naar het Control Point.
- `DemoPm5Source` en `DemoWaterRowerSource`. Die spelen realistische bytes af, die door dezelfde parsers gaan als echte data.
- Afhandeling van:
  - Bluetooth uit;
  - geen toestemming;
  - een apparaat dat niet gevonden wordt;
  - een verbroken verbinding (automatisch opnieuw verbinden en markeren in de data);
  - een PM5 zonder krachtcurve (wit logo of oude firmware);
  - een WaterRower die in slaap valt of een lege batterij heeft.
- Nieuwe machtigingen:
  - `BLUETOOTH_SCAN` ("neverForLocation") en `BLUETOOTH_CONNECT`;
  - op Android 10/11 de oude `BLUETOOTH` en `BLUETOOTH_ADMIN`. Daar is ook de al aanwezige locatietoestemming nodig om te zoeken.
- **Te zien:** in een eenvoudig testscherm een apparaat kiezen (PM5, WaterRower/FTMS of demo), verbinden, en de getallen en de curve van de demo zien binnenkomen.

### Stap C: Ergometer-stand opnemen
- Op het beginscherm een nieuwe knop **"Ergometer"**.
- De flow:
  1. apparaat zoeken en koppelen;
  2. roeier kiezen (tikken in beeld zoals in Live, plus naam);
  3. opnemen (video en Bluetooth tegelijk);
  4. stoppen;
  5. analyse.
- Live: de krachtcurve van de laatste haal (alleen bij de PM5) en split, watt en tempo. **Vanaf 0.8.0 vereenvoudigd:** alleen split en SPM van het apparaat, bij een PM5 de verhouding haal : recover uit zijn drive- en recovertijden; vermogen, hartslag en krachtcurve zijn van het live-scherm, maar blijven in het erg-log en dus in de analyse achteraf. Na het stoppen: Nu analyseren (zware model, erg-synchronisatie opnieuw) of Later.
- Hergebruik van de bestaande Live-camera en opname. Gps staat uit in deze stand.
- Live krijgt hierbij een kleine aanpassing: de absolute klok van de camera wordt in de opnamegegevens opgeslagen. De rest van Live verandert niet.
- **Te zien:** een opname met de demo-ergometer op de emulator, en op je telefoon met een echt apparaat.

### Stap D: opslag en terugkijken
- Database versie 5 → 6 met migratie en test:
  - de sessie krijgt een ergometermarkering, apparaat, synchronisatiemethode en offset;
  - de data per haal komt in een eigen tabel.
- Ruwe data in de sessiemap. Verwijderen en "Alles wissen" nemen ook de ruwe data en de opnamegegevens mee. Dat laatste is een bestaand gat dat ik meteen dicht.
- In de speler loopt onder de video de krachtcurve mee, met een markering waar je in de haal bent. Bij de WaterRower zie je in plaats daarvan vermogen en tempo per haal.
- De synchronisatieschuif zit in de speler.
- **Te zien:** een opgenomen demosessie terugkijken, en met de schuif schuiven.

### Stap E: gecombineerde analyse (core)
- **PM5:**
  - de curve per haal, gekoppeld aan de knie-, heup-, rug- en armhoek;
  - signalen:
    - piekkracht te laat;
    - een deuk of dubbele piek, met het moment in de beweging;
    - de rug opent te vroeg ten opzichte van de benen (uit de bestaande segmentanalyse);
    - inconsistentie in de curvevorm en de piekkracht;
  - de gemiddelde curve met spreiding.
- **WaterRower:**
  - vermogen en split per haal naast de lichaamshoeken van die haal;
  - welke houdingskenmerken samengaan met meer of minder vermogen (haallengte, rugopening, timing benen-rug), alleen als er genoeg halen zijn, en altijd als verband en niet als oorzaak;
  - de spreiding in vermogen en tempo;
  - de verhouding haal/recovery uit de video.
- Drempels en onderbouwing komen in een nieuw hoofdstuk 20 van `analyse-algoritmes.md`.
- **Te zien:** de signalen op demosessies, met uitleg.

### Stap F: rapport
- Een nieuwe ergometersectie in de huidige opmaak:
  - apparaat en synchronisatiemethode ("exact" of "per haal");
  - de kernwaarden per haal;
  - de bevindingen;
  - bij de PM5 de gemiddelde curve met spreiding en de krachtcurves.
- **Stilstaande beelden uit de video bij de momenten in de haal.** Dat is nieuw voor het rapport. Is de video weg, dan staat er een nette melding.
- Bij de WaterRower geen krachtcurve-sectie.
- **Te zien:** het PDF-rapport van een demosessie, voor beide apparaten.

### Stap G: afronding
- Privacyverklaring op de website: Bluetooth erbij.
- Het formulier over gegevensbeveiliging blijft "geen gegevens verzameld", met de onderbouwing bijgewerkt.
- Help-tekst, testhandleiding en changelog.
- Een R8-releasetest.
- Een tekst dat de app niet verbonden is met Concept2 of WaterRower. De namen worden alleen gebruikt om aan te geven waarmee de app werkt, zonder logo's.

## Wat er aan bestaande functionaliteit verandert

- **Live-opname:** slaat ook de absolute cameraklok op (nieuwe versie van de opnamegegevens; oude opnames blijven werken).
- **Database:** versie 6 met migratie; bestaande sessies blijven ongewijzigd.
- **Verwijderen:** ruimt voortaan ook de opnamegegevens op (bestaand gat).
- **Speler en rapport:** krijgen alleen bij ergometersessies een extra paneel of sectie.
- **Machtigingen:** Bluetooth komt erbij.
- De analyse van gewone video's verandert niet: dezelfde uitkomsten op de vaste testclips.

## Bestanden

Nieuw:
- `android/core/src/commonMain/kotlin/nl/roeicoach/core/erg/`: `Pm5Parser.kt`, `FtmsRowerParser.kt`, `ErgTypes.kt`, `ErgSync.kt`, `ErgAnalysis.kt`.
- `android/core/src/commonTest/.../erg/`: parser-, synchronisatie- en analysetests met voorbeeldbytes.
- `android/app/src/main/kotlin/nl/roeicoach/erg/`:
  - `ErgometerSource.kt`, `Pm5Source.kt`, `FtmsRowerSource.kt`;
  - `DemoPm5Source.kt`, `DemoWaterRowerSource.kt`;
  - `BleScanner.kt`, `ErgRecorder.kt`;
  - `ErgViewModel.kt`, `ErgScreen.kt`, `ForceCurveChart.kt`.
- `docs/plan-ergometer.md` (dit plan), hoofdstuk 20 in `docs/analyse-algoritmes.md`.

Aangepast:
- **Navigatie en beginscherm:** `MainActivity.kt` en `ui/HomeScreen.kt`.
- **Live-opname:** `live/LiveCamera.kt`, `live/Sidecar.kt` (absolute klok).
- **Opslag:**
  - `data/AppDatabase.kt`, `Entities.kt`, `Migrations`, `SessionStore.kt` (opslaan, openen, verwijderen);
  - `analysis/AnalysisResult.kt` (`withErg`, net als `withGps`).
- **Speler:** `gallery/PlayerScreen.kt`.
- **Rapport:** `sessions/ReportPdf.kt`, `Charts.kt`, `ReportModel.kt`, `SessionsScreen.kt`.
- **Machtigingen:** `AndroidManifest.xml`.
- **Teksten:** `res/values/strings.xml`.
- **Documenten:**
  - `docs/play-store/data-safety.md` en `release-bouwen.md`;
  - `website/i18n/nl.ts` (privacyverklaring).

## Graag jouw keuze

1. **Is de ergometer-analyse alleen Kotlin, zonder tweeling in het lab?** Normaal is het lab de referentie. Maar de website heeft geen Bluetooth, en de hoekmetingen waarop de analyse rust, lopen al gelijk.
   - Mijn advies: ja, alleen Kotlin, met eigen vaste testdata.
2. **Roeier kiezen.** Er bestaan geen roeierprofielen; nu is het tikken in beeld plus een vrije naam per sessie.
   - Mijn advies: zo laten.
   - Profielen (met bijvoorbeeld gewicht voor watt/kg) zijn een aparte uitbreiding.
3. **Echte apparaten.** Heb je toegang tot een PM5 (met groen logo, en welke firmware?) en een WaterRower met ComModule?
   - Zonder echt apparaat test ik met de demo's.
   - De onzekere punten (nieuw curveformaat, eenheid van de krachtpunten, velden van de ComModule) kan ik pas definitief maken met een opname van een echt apparaat. Daarvoor komt in de app een knop "ruwe data delen" in de testbuild.


## Status na de bouw (0.7.0)

Gebouwd en getest met de demo's, met de spec en met één echte S4-opname (ComModule): parsers, klokfit en synchronisatie (core), BLE-lagen met GATT-wachtrij, opnemen (handen vrij, geluidssignalen), opslag (Room 6), speler, combinatie-analyse, PDF-sectie en hulptekst. Geen nieuwe bibliotheek, geen INTERNET-machtiging; de app schrijft alleen 0x0034 naar een PM5.

Nog te valideren met echte apparaten:
- **PM5:** klokfit en inpik-koppeling (aanname: `pmTimeSec` is het einde van de drive), de eenheid van de krachtpunten, de vertraging tussen video-inpik en krachtbegin, het nieuwe curve-formaat (0x0043, onzeker), de firmware 2026.
- **WaterRower:** meer dan één monitor/ComModule-versie; de precisie van de koppeling per haal; autoConnect (TODO).
- Drempels van de bevindingen (docs/analyse-algoritmes.md 20.16) op echte opnames.
- Duur van een lange sessie (accu, warmte).
