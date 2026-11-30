# Fase 3 — Stand 1 "Live": notities

Eerste bruikbare versie van de live-stand (app 0.3.0). Bouwen en testen: zie de README (Android-sectie "Stand 1 Live"). Alle metingen hieronder zijn op de **emulator** (Medium_Phone_API_37.0, x86-64, geen hardware-versnelling voor MediaPipe; trager en met meer contentie dan de Xiaomi): ze tonen de verhoudingen en de kwaliteit, niet de absolute telefoontijden.

## Keuzes en motivering

| Onderwerp | Keuze | Waarom |
|---|---|---|
| Camera | CameraX 1.7.0: Preview + ImageAnalysis (YUV 1080p, KEEP_ONLY_LATEST) + VideoCapture (H.264, 1080p of 4K) | Eén API, drie gebruikers van dezelfde sensor; de analyse knipt uit het volle 1080p-beeld, niet uit het voorbeeld. Past in de gegarandeerde stream-combinaties (PRIV + YUV + PRIV/RECORD). Lukt 4K + 1080p-analyse + voorbeeld niet, dan volgt een automatische terugval naar 1080p-opname. |
| Pijplijn | 3 draden: pose, romp-/bootpunt-stap (parallel aan de pose van het volgende beeld), momentopnamen (achtergrondprioriteit) | Het budget van 33 ms per beeld is precies de galerij-som (pose 16 + romp 9,7 + bootpunt 3,8 + ...). Pipelining haalt de romp-stap van het kritieke pad. |
| Rekenkern live | Glijdend venster over de causale kern (`AnalysisResult.compute` op de laatste 8-12 s) in plaats van een nieuwe incrementele kern | De kern is gevalideerd tegen de golden data; een herschreven incrementele versie zou die garantie kwijtraken. Kosten: haaldetectie ~5 ms (elke 0,3 s), beoordeling + beenmodel 0,2-1 s (kwadratisch in het venster, daarom 8 s en een interval dat meegroeit met de gemeten kosten). Nadeel: de SPM van een haal ziet alleen de halen in het venster (verschil met de galerij: zie replay-pariteit). |
| Galerij en live delen code | `PersonFollower` (volgcamera + identiteit) is uit `VideoAnalyzer` gehaald; `VideoAnalyzer` gebruikt hem nu ook. | Dezelfde code, dezelfde uitkomst. Gecontroleerd: de debug-export van J06 voor en na de verplaatsing is frame voor frame identiek (0 verschillende beelden van 799). |
| Bootpunt | Eén tik op de roeier; de app zaait het bootpunt zelf ("auto-voetenbord") | Op de fiets lukt een precieze voetenbord-tik niet (coach). Zie de meting hieronder. |
| Galerij-standaard auto-voetenbord | **Standaard aan** (besluit coach na de meting); de tik blijft optioneel om te corrigeren ("Optioneel: tik op het voetenbord om de automatische schatting te verbeteren"); uit via `--es debug_foot off` | Meting hieronder: auto ongeveer even goed als een tik. |
| Zijspoor in de galerij | De analyse wordt altijd opnieuw berekend; het zijspoor levert alleen de GPS | Beeldstabilisatie en codec kunnen het videobeeld ten opzichte van het analysebeeld verschuiven (EIS croppt en warpt); met een herberekening op het echte bestand klopt de overlay altijd. Het zijspoor bevat wel alles om de analyse direct te laden (`SidecarReader.read`, getest met 767 beelden), als dat later gewenst is. |
| Benen | Standaard hybride, in galerij, export en live | Besluit coach. |
| Auto-zoom | Instelling, standaard uit; na een zoomstap herstart de analyse (venster leeg) | De bootverplaatsing (romp- en bootpunt-keten) is niet vergelijkbaar over een schaalwijziging. Rustige regeling: dode zone 90-120 px, stap <= x1,2, >= 4 s tussen stappen. |
| Tele-lens | Lens-keuze uit de achtercamera's die CameraX ziet + zoomknoppen | Op veel toestellen (waaronder waarschijnlijk de Xiaomi) is de tele geen aparte camera voor apps maar zit hij in het zoombereik van de logische hoofdcamera; de zoomknoppen (1x, 2x, 3x, 5x binnen het bereik) gebruiken dat. |

## Parameters (alle in `live/LiveParams.kt`)

- Roeiergrootte (romplengte schouder-heup in pixels van het analysebeeld, mediaan over 1 s): **zacht < 60 px, hard < 45 px**, terug bij drempel x 1,1. De coach-clip werkte goed met 66-75 px; J06 (twee-zonder op afstand) zit op ~58 px en geeft terecht de zachte waarschuwing.
- Auto-zoom: romp 90-120 px; stap <= 1,2; >= 4 s tussen stappen.
- Analyse-fps: > 30 ms gemiddeld (60 beelden) naar 15 fps; terug na 10 s < 24 ms.
- Momentopnamen: haaldetectie elke 0,3 s (venster 12 s); volledig venster 8 s, elke max(2,5 s, 3 x gemeten kosten) of direct na een nieuwe haal (min max(1 s, 2 x kosten)).
- Romp-volgen elk 2e beeld als >= 90% van de laatste 30 bootpunt-metingen ok is.
- GPS: venster 5 s; zwak bij nauwkeurigheid > 20 m of fix ouder dan 4 s; geen split onder 0,5 m/s ("—").

## Meting 1: auto-voetenbord (galerij-debug, emulator, handmethode, live-modus van de kern)

Betrouwbare halen (van alle halen) en aandeel beelden waarin het been zijn voetpunt uit het heupgemiddelde haalt (de terugval; lager is beter). "tap-ok" = aandeel beelden met een geslaagde bootpunt-meting.

| Clip | zonder bootpunt | handmatige tik | auto-voetenbord |
|---|---|---|---|
| J06 (11 halen) | 6, heupgem. 43% | 6, heupgem. 17% (tap-ok 98%) | 6, heupgem. 9% (tap-ok 77%) |
| J07 (9 halen) | **1**, heupgem. 74% | **6**, heupgem. 0% (tap-ok 99%) | **5**, heupgem. 0% (tap-ok 72%) |
| J03 (2 halen, kort) | 0 | 0 | 0 (volger blijft laag: 20% ok; te weinig halen om te zaaien) |
| 17 (9 halen) | 2 | n.v.t. (geen tik) | 2 (tap-ok 56%, niet gekozen: de romp is goed) |
| 21 (4 halen) | 1 | n.v.t. | 1 (tap-ok 46%, niet gekozen) |

Conclusie: waar het bootpunt ertoe doet (J07: romp alleen 26% van de beelden bruikbaar) is auto ongeveer even goed als een tik (5 tegen 6 van 9, tegen 1 zonder) en de beenterugval naar het heupgemiddelde daalt even sterk; op J06 is het zelfs iets beter dan de tik voor de beenreferentie. Waar de romp goed werkt verandert er niets en is er geen schade. Besluit: auto-voetenbord is ook in de galerij de standaard (tik optioneel om te corrigeren). Op een ergometer (geen boot, stilstaand voetenbord): niet getest, er is geen ergometerbeeld; de volger zou daar juist makkelijk moeten werken (statische achtergrond), maar de bootreferentie-controles (`slideT` e.d.) zijn voor een bewegende boot geschreven. Dit moet de coach proberen.

## Meting 2: romp-volgen elk 2e beeld

Kern-niveau (JVM, `LiveWindowBenchTest`, golden J06/J07 met het overgeslagen beeld geïnterpoleerd): identiek aantal betrouwbare halen voor elke 1e, 2e en 3e beeld (J06 7 van 11; J07 6 van 9), zelfde SPM. Echte pixelvolger (emulator, auto-voetenbord):

| Clip | elk beeld | elk 2e beeld | adaptief (2e beeld zolang bootpunt betrouwbaar) |
|---|---|---|---|
| J06 | 6 betrouwbaar (hull 1, tap 2, heupgem. 3), beenterugval 9% | 6 (hull 2, heupgem. 4), 9% | 6 (hull 2, tap 1, heupgem. 3), 9% |
| J07 | 5 (hull 1, tap 4), 0% | 5 (hull 3, tap 2), 0% | 6 (hull 6), 0% |

Geen verlies aan betrouwbare halen of beenreferentie; het aantal metingen per haal daalt wel (zie wel dat de keuze romp/tap per haal verschuift). Het adaptieve schema slaat live ~38% van de romp-stappen over (J06 replay: 302 van 799; realtime 114 van 416). De tijdwinst per beeld is niet schoon te meten op de emulator (contentie), maar de romp-stap is na de pose de duurste (9,7 ms op de telefoon); elk 2e beeld besparen is ~5 ms per beeld gemiddeld, binnen het 30 fps-budget.

## Meting 3: replay-pariteit (live-pijplijn op J06 en J07 tegenover de galerij)

Dezelfde YUV-beelden langs dezelfde code als de camera (`debug_live_replay`), zonder beelden te laten vallen (`parity`).

| Clip | halen live | halen galerij | SPM voortschrijdend, verschil per haal |
|---|---|---|---|
| J06 | 11 | 11 (alle catch-tijden gelijk binnen 0,25 s) | gemiddeld 0,55, max 1,6 |
| J07 | 9 | 9 | gemiddeld ~0,4, max 1,1 |

Het aantal halen is gelijk; de SPM binnen +-0,5 is **niet** overal gehaald (max 1,1-1,6): de live SPM van een haal ziet alleen het glijdende venster van 12 s (de galerij ziet de hele clip), en de eerste haal(en) hebben minder voorgeschiedenis. Met `realtime` op 15 fps analyse (beelden vervallen) blijft het aantal halen gelijk (J06 11, J07 9) en is het SPM-verschil max 0,9 (J06) en 2,1 (J07, alleen de laatste haal aan de rand van de clip: catch 0,55 s later gedetecteerd, 21,61 tegen 21,06).

## Meting 4: tijd per stap (emulator)

Replay `realtime` (beelden op de kloktijd, alleen-het-laatste-beeld), versie met volledig venster van 8 s, ms per verwerkt beeld (exponentieel gemiddelde):

| Clip | uitsnede | pose | pose-draad totaal | romp | bootpunt | romp-draad totaal | haaldetectie | volledige momentopname | vertraging camera-scherm | beelden vervangen | romp overgeslagen | analyse |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| J06 | 4,8 | 61,6 | 66,7 | 42,7 | 25,8 | 45,7 | 17,8 | 698 (18 keer) | 139 | 77 van 418 | 111 | 15 fps (1 terugval-wissel) |
| J07 | 6,2 | 71,4 | 77,9 | 51,9 | 30,6 | 56,8 | 25,2 | 615 (20 keer) | 171 | 56 van 404 | 104 | 15 fps (1 terugval-wissel) |

(Gallery-run op dezelfde emulator, zonder andere draden: ~44 ms per beeld voor alles samen; de live-pijplijn deelt dezelfde paar emulatorkernen tussen 3 draden, de software-decoder en de UI, vandaar de veel hogere ms per stap en de terugval naar 15 fps. In `parity` (alle beelden): pose 47 ms, romp 31, volledige momentopname 1750 ms.) De emulator draait de pose zelf 2-3 x trager dan de Xiaomi en de drie draden delen een paar kernen met de decoder en de UI; de governor valt daarom terug naar 15 fps. Op de telefoon: de galerij-som is 33 ms/beeld zonder pipelining en zonder 2e-beeld-romp; pipelining + adaptief zouden de kritieke paden op ~17 ms (pose) en ~10 ms (romp + bootpunt, gem. over de beelden) brengen. **Dit is niet op de telefoon gemeten.**

## Zijspoor-formaat (`<naam>.roei.json`, schemaVersion 1)

`format: "roei-coach-live-sidecar"`, `app{name,version,build}`, `device`, `android`, `video{fileName,width,height,rotation,analysisFps,cameraView:"side"}`, `model`, `delegate`, `rowerTap{x,y,atSec}`, `frames[]` {`i`, `t` (s vanaf het eerste videobeeld), `p` (x,y,zichtbaarheid plat, 33 punten, genormaliseerd in het getoonde beeld, 4 decimalen), `b` en `tp` ([tx,ty,ok,inliers]), `roi`}, `durationSec`, `strokes[]` {catch, finish, next, spm, rollingSpm, tempoEstimated} (zoals live gezien), `gps[]` {t,lat,lon,speed,acc}, `boatReference{source,footTap:"none"|"auto"|"late",footSeed,footReseeds}`, `stats`, `device[]` (elke ~10 s: batterij %, lading in uAh, stroom mA, thermische status, headroom), `analysisInfo`. Grootte: ~0,7 KB per beeld (30 min bij 30 fps ~ 37 MB). Het schrijven gebeurt streamend tijdens de opname. Verschil met `keypoints-schema.md`: geen `raw`/`smoothed` (alleen ruw, plat), geen `tracks` (die worden bij het laden herberekend).

## Wat is getest op de emulator

- Camera (virtuele scène): voorbeeld, analyse, opname 100 s naar `Movies/Roei-coach` met zijspoor in de app-map en `Documents/Roei-coach`; zoomknop, instellingen, Analyse-info; GPS met `geo fix lon lat alt sats velocity` (velocity in **knopen**): 7,776 kn geeft 2:05 /500 m en 14,4 km/u; 0 m/s geeft "—".
- Replay J06/J07: skelet, SPM, halen, krachtbron-grafiek, bootbron, debugregel (screenshots in `scratchpad/live/`).
- Zijspoor schrijven + terugleggen met 767 beelden.
- Niet getest (kan niet op de emulator of geen materiaal): echte tele-lens, 4K-opname, OIS/EIS, auto-zoom in de praktijk, "bevries beeld"-voetenbord, geluid in de opname (emulator zonder audio), ergometer, accu-/warmteverloop, 30-60 min duur, een echt gestabiliseerd beeld.

## Open punten en wat de coach moet testen

1. De doorvoer op de Xiaomi: HUD-debugregel (analyse-fps, ms per stap, gedropte beelden). Verwacht 30 fps; zo niet, de Analyse-info kopiëren.
2. Duurtest 30-60 min: batterij % en mAh, thermische status in de HUD en in het zijspoor (`device[]`). De volledige momentopname draait elke 2,5 s op een achtergrond-thread en kan op een oud toestel de accu belasten.
3. Op de ergometer: werkt het auto-voetenbord en komt er een bruikbare SPM; GPS-snelheid ~0 geeft "—".
4. Telefoon op een pc-scherm met J06/J07: de roeiers zijn dan klein: de "te klein"-waarschuwing is bedoeld (J06 ~58 px).
5. Op het water: zaait het auto-voetenbord goed (HUD: "Bootref.: voetenbord (auto)"); zo niet, "Bevries beeld" en tik op het voetenbord.
6. Zoomen: een zoomstap (knoppen, pinch, auto) wist het analysevenster; de SPM duurt dan ~4 s om terug te komen.
7. Het zijspoor in de galerij is nu alleen voor de GPS in de HUD; direct laden van de analyse uit het zijspoor kan later.

## Telefoonmeting 1 (Xiaomi, 0.3.0, 7 min, telefoon op een pc-scherm met J06) en de fixes (0.3.1)

Gemeten: analyse 15 fps (terugval), 68,8 ms per beeld; pose-draad uitsnede **45,8 ms** (galerij 1,1-2,0), pose 21,6 (galerij 12-16); romp 17,2; bootpunt nooit gezaaid ("nog niet gezaaid" bij 13 halen); romp-volgen overgeslagen 0 van 1636; 83 mAh in 7 min (1557 mA); thermisch geen. De volledige momentopname kostte 108 ms (48 keer), de haaldetectie 3,7 ms.

**Oorzaak van de trage uitsnede (vrijwel zeker): de verkeerde rotatie.** `LiveCamera` zette `targetRotation` van de drie gebruiksgevallen op de stand van de View op het moment van binden. De activity wisselt pas daarna naar liggend (`SCREEN_ORIENTATION_SENSOR_LANDSCAPE`, geen herstart door `configChanges`), dus bleef de targetRotation op "staand" staan: de analysebeelden kwamen met `rotationDegrees` 90 binnen (zijwaarts) en de uitsnede belandde in het trage algemene pad (`cropToArgbGeneral`) in plaats van het snelle pad voor rotatie 0/180. Dat past ook bij de te hoge pose-tijd (grotere en zijwaartse uitsnede) en bij een opname met de verkeerde rotatie in de metadata. (De 16:9-uitsnede van het voorbeeld in de emulator-screenshots zag er ook zijwaarts uit.)
- Fix: de rotatie komt nu van de `DisplayManager` (standaarddisplay) en een `DisplayListener` zet de `targetRotation` van Preview, ImageAnalysis en VideoCapture bij elke draaiing. Verandert de beeldrichting of resolutie tijdens het volgen, dan stopt het volgen met de melding om opnieuw te tikken (`LiveEvent.ViewChanged`): de tik en alle posities horen bij het oude beeld.
- Fix: het snelle crop-pad (`YuvCrop.cropToArgb`) dekt nu ook rotatie 90 en 270 (de uitsnede wordt in bronrichting gemaakt en getransponeerd): JVM 1,3 ms tegen 4,8 ms in het algemene pad (512 x 340 uit 1080p; rotatie 0: 1,9 ms). Eerder bleek bovendien dat de schaaltoets voor 90/270 de assen van bron en uitvoer verwisselde (bestaand gedrag van het algemene pad en de referentie, ongewijzigd gelaten omdat het alleen een lichte supersampling geeft). Unit-test `YuvCropTest.cameraXLayoutMatchesReferenceAndIsFast`: CameraX-achtige indeling (Y met rij-padding, U/V pixelStride 2 geinterleaved, V-plane 1 byte verschoven) voor alle rotaties tegen de referentie.
- De kopie van het camerabeeld (ByteBuffers -> ByteArrays, ~4 MB per 1080p-beeld) staat niet in de "uitsnede"-tijd maar op de camera-draad; hij wordt nu gemeten (`copyMs` in de Analyse-info) in plaats van geraden. Een volledige kopie voorkomen kan later als die meting daar aanleiding toe geeft.

**Auto-voetenbord zaait nooit: nog niet met zekerheid verklaard.** In de replay (J06, J07, zowel `parity` als `realtime` op 15 fps, en zelfs met de beelden als zijwaarts aangeboden) zaait het na 2 halen (J06 op 5,6 s, J07 op 7,1 s), dus de zaailogica zelf werkt. Mogelijke oorzaken op de telefoon, die de replay niet nabootst: (a) het beenmodel geeft geen voetpunt omdat knie en enkel op een gefilmd scherm onder de zichtbaarheidsdrempel blijven (geen enkels en geen catch-geometrie); (b) de pijplijn herstart steeds (zoom/rotatie/tik wist het analysevenster, waarna weer ~8 s nodig is voor 2 halen), terwijl de sessie-halen (13) wel doortellen: het aantal volledige momentopnamen (48 in 7 min i.p.v. ~170) wijst daarop. Daarom: (1) de Analyse-info toont nu "Bootpunt: niet gezaaid: <reden>" (te weinig halen, geen beenmodel, beenlengtes onbekend, voetanker onbekend, voetpunt te oud, geen roeier, ...) en "Herstarts van de pijplijn: n, laatste reden"; (2) er is een noodschatting zonder beenmodel: de voet op 1,2 romplengte van de heup in de looprichting (`AutoFoot.fallbackFromHip`); de puntvolger dient als bootreferentie, een slecht punt valt in de haalbeoordeling af; (3) de replay controleert het zaaien (`seedCheck` in het export-JSON, `android/scripts/live-replay-check.sh`).

**Opname-meetdata (447 beelden bij 1636 verwerkt):** klopt. Het zijspoor schrijft alleen beelden vanaf het eerste videobeeld van de opname (`VideoRecordEvent.Start`) tot het einde; 447 beelden bij 15 fps analyse is 30 s opname. De Analyse-info toont nu het aantal meetdata-beelden per seconde (verwacht: de analyse-fps, 15 of 30, lager bij gemiste beelden of verloren roeier).

**Pose 21,6 ms:** waarschijnlijk deels de grotere zijwaartse uitsnede en contentie. Prioriteiten nu: pose-draad boven normaal (`THREAD_PRIORITY_DISPLAY`), romp-draad normaal, momentopname-draad achtergrond. Opnieuw meten op de telefoon na deze fixes.

**Stroom 1557 mA:** genoteerd; na de crop- en rotatie-fix wordt minder verwacht (de uitsnede was ~45 ms van elke 69 ms). Duurtest opnieuw doen.

## Telefoonmeting 2 (0.3.1, Xiaomi, 3 min, scherm met J06) en de fixes (0.3.2)

Gemeten: auto-voetenbord gezaaid (goed), 2 herstarts (tikken), analyse nog 15 fps (44,4 ms per beeld); pose-draad uitsnede **29,7 ms** (galerij 1,1-2,0), pose 16,3, totaal 62,8 (dus ~17 ms niet toegewezen); romp-draad: romp 12,8, bootpunt 9,2, totaal 26,6; kopie camerabeeld 0,4 ms; schermdraaiing 90, beeldrotatie 0; romp 69 px; momentopname 127 ms (62 keer). De stroom (1857 mA) is onbetrouwbaar (USB).

**De ByteBuffer-hypothese klopt niet:** de planes worden bij binnenkomst in een keer (bulk) naar ByteArrays gekopieerd (0,4 ms gemeten) en de crop leest alleen uit die arrays; dezelfde `YuvCrop.cropToArgb` als de galerij, dezelfde Bitmap-aanmaak (`Cropper`), dezelfde MPImage-bouw.

**Waarschijnlijke oorzaak: het trage algemene crop-pad (supersampling) door de kadergrootte.** `cropToArgb` heeft twee paden: een snel tabelpad (alleen als de bron-uitsnede <= de uitvoer van 512 px lange zijde) en een algemeen pad met 2x2 tot 4x4 deelpunten per pixel zodra de uitsnede groter is dan 512 px. Het volgkader is 6 romplengtes breed en groeit tot 2,5 x als de roeier niet gevonden wordt. Bij een romp van 69 px is het kader 414 px (snel), maar zodra de pose de roeier even mist (een gefilmd scherm flikkert, moire) of de romp > 85 px is (kader > 512 px), valt elke uitsnede in het trage pad. In de galerij staat een schone video met een kleine roeier (J06 romp ~58 px), dus daar komt dat bijna nooit voor. Meting (JVM, 1080p-frame, kader 800 x 530 bronpixels naar 512 x 340, dus 1,56 x verkleinen): algemeen pad **36,9 ms**, snel pad **4,7 ms** (de JVM is geen ART, maar de verhouding past bij de 29,7 ms op de telefoon). Niet op de telefoon bevestigd; de nieuwe Analyse-info toont "Trage uitsnede-pad op X van Y beelden", "roeier kwijt op N beelden" en de gemiddelde lange zijde van het kader.
- **Fix:** in de live-stand mag de snelle crop tot 3 x verkleinen zonder supersampling (`YuvCrop.cropToArgb(..., allowAlias = true)`, `PersonFollower(fastDownscale = true)`). Enige aliasing (MediaPipe schaalt toch naar 256 x 256), maar 8 x sneller (JVM-test `aliasFastPathForDownscaleIsMuchFasterThanGeneral`: snel pad < 1/3 van het algemene, gemiddeld verschil met het supersampled resultaat < 6 niveaus). Boven 3 x verkleinen (kader > 1536 px) blijft het algemene pad. De galerij gedraagt zich ongewijzigd (supersampling).
- **De ~17 ms in de pose-draad** was niet gemeten: de herdetectie (een tweede PoseRunner in IMAGE-modus met 5 personen op 768 px, elke 10 beelden zodra de roeier 10 beelden kwijt is) zat niet in de live-statistieken, net als het wachten op de romp-draad (`hullQueue.put`), de MPImage-bouw en het omzetten van het resultaat. Alles staat nu apart in de Analyse-info: wacht voor pose-draad, kopie, crop, bitmap, MPImage, model, resultaat, overig (identiteit en kader), herdetectie, wacht op romp-draad; plus aantallen (trage pad, roeier kwijt) en percentielen in de benchmark.

### Benchmark zonder roeier (`debug_live_bench`)
Met de echte camera (Preview + ImageAnalysis + optioneel opname), een vast kader en geen detectie-afhankelijkheid: elk beeld wordt op dat kader uitgesneden en door het model gehaald (pose mag niets vinden), de romp-stap draait op een vast hint (heup = midden van het kader). Standaard 300 beelden, liggend geforceerd; daarna schrijft de app `export/bench-<tijd>.json` (gemiddelde, p50 en p95 per substap: kopie, wachten, crop, bitmap, MPImage, model, resultaat, romp-draad, plus fps, gedropte beelden, aantal trage-pad-crops, batterij en thermisch) en logcat (tag `RoeiBench`), sluit zichzelf af en laat de camera los.

```
adb shell pm grant nl.roeicoach android.permission.CAMERA
adb shell am start -n nl.roeicoach/.MainActivity --es debug_live_bench 1 --es debug_roi 0.45,0.35,0.15,0.25 [--es debug_live_bench_frames 300] [--es debug_live_bench_record 1]
adb logcat -s RoeiBench
adb pull /sdcard/Android/data/nl.roeicoach/files/export/ <doelmap>      # bench-<tijd>.json
```
(`debug_live_bench_record 1` neemt tijdens de benchmark ook op naar Movies/Roei-coach, voor een realistische encoder-last; zonder die optie wordt niet opgenomen.) Alleen in debuggable builds.
8. Bewust uitgesteld (besluit coach): een algemene opknapbeurt van de bediening en de duurtest (punt 2) vóór verdere uitbreiding; zie ook PLAN.md fase 3.
