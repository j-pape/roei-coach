# Fase 4 — Stand 3 "Analyse" (nagesprek met de roeier): notities

App 0.4.1 (fase 4, tweede ronde na feedback van de coach op het O-diagram en de leesbaarheid; zie het eind van dit document). Eerder 0.4.0. Bouwen en testen: zie de README. Alle metingen op de **emulator** (Medium_Phone_API_37.0); de telefoon is niet gebruikt. Definities en formules: [`analyse-algoritmes.md`](analyse-algoritmes.md) hoofdstuk 16.

Aanleiding voor de tweede helft: de coach liet een voorbeeld-rapport zien van een andere aanbieder (handmatige motion tracking op een ergometer). Daaruit komen het **O-diagram** en het **web** (ploegweb), de **kentallen** met vergelijking en het **PDF-rapport**. Het voorbeeld is alleen als inspiratie gebruikt; er staat niets van overgenomen in de repo (de teksten zijn eigen woorden, de definities zijn in docs/analyse-algoritmes.md beschreven).

## Keuzes en motivering

| Onderwerp | Keuze | Waarom |
|---|---|---|
| Opslag | **Room** (SQLite): `sessions` + `strokes`, versie 2 (v0.4.1: kolom `selectionJson`), schema's in `app/schemas/` (in git), `Migrations.ALL` = [1 -> 2] | PLAN §2.1. Een sessie = rij met video-URI, datum, roeier-ROI/voetenbord, instellingen, app-/analyseversie en samenvatting; per haal de kerngegevens (tijden, SPM, betrouwbaar/onzeker + redenen, bootbron, volgorde, 101-punts segmentprofiel, kniehoek en romphoek bij catch/finish, slide in T, GPS-snelheid/split, kentallen als JSON). |
| Per-frame-bestand | **De ruwe invoer van de rekenkern** (`raw.json.gz`, per beeld 33 landmarks + romp-/bootpunt-meting + volgkader, plus GPS), niet de afgeleide uitkomst | Heropenen leest dit bestand en draait alleen de rekenkern (3-20 s op de emulator, een paar seconden verwacht op de Xiaomi, niet gemeten); de beeldverwerking (50-60 s) hoeft niet opnieuw. Voordelen: klein (~0,3 MB per 800 beelden), geen tweede serialisatie van tientallen afgeleide klassen die uit de pas kan lopen met de kern, en verbeteringen in de kern werken automatisch door in oude sessies. Nadeel: de rekenkern draait bij elk openen (zie open punten). `analysisVersion` in de rij markeert sessies waarvan de opgeslagen samenvatting met oudere regels is berekend. |
| Migraties | Versie 2 nu (1 -> 2: `ALTER TABLE sessions ADD COLUMN selectionJson TEXT`, test `MigrationTest`: bouwt een v1-database uit `schemas/.../1.json`, opent hem met de migraties en controleert rij en schema); een migratie = versie ophogen + `Migration(n, n+1)` in `Migrations.ALL`; het nieuwe schemabestand komt automatisch bij de build | Eerdere analyses (van voor fase 4) zijn niet gemigreerd (staan alleen in het geheugen). |
| Live-opnames | Na het stoppen van de opname wordt het zijspoor gelezen, door de rekenkern gehaald (opgenomen video, dus zonder het venster van de live-weergave) en als sessie bewaard (bron "live") | Dezelfde route als de galerij, geen tweede opslagpad. Niet op de emulator-camera getest (zie open punten); wel de bouwstenen (zijspoor lezen, `SessionRecorder.rawFromSidecar`). |
| Overzichtsscherm | Eén scrollend scherm met kaarten; liggend twee kolommen | Staand en liggend bruikbaar, geen navigatiestapel. |
| Gemiddelde haal vs. individuele haal | Vervangen door het **O-diagram** (gemiddeld / gekozen haal / alle halen / met referentie) | Het O-diagram laat dezelfde informatie (wie levert wanneer snelheid) preciezer zien: per plek in de haal in plaats van per tijdsfractie, met recover en gemiddelde/individu in één figuur. De tijdgebaseerde gestapelde krachtbron-grafiek (benen/rug/armen met catch/finish-lijnen) blijft per haal in de speler. |
| Hoeken in de tijd | Wel gebouwd, compact: knie, heup/romp en elleboog als band (p25-p75 + mediaan) met de gekozen haal in oranje | Wens uit de eerste opdracht. |
| Referentie voor web/tabel | Het gemiddelde van deze sessie, of het gemiddelde van een andere sessie (uit de database), met extra sessies in eigen kleur | Wens coach (C); ploeg-referentie komt in fase 5. |
| Lengte van de roeier | Optioneel veld per sessie (cm); T = 0,29 x lengte | Zie "Eenheden". Zonder lengte T en T/s. |
| Rapport | **PDF** (`PdfDocument`, 5 pagina's A4) via het deelmenu; geen PNG | Meerdere pagina's (samenvatting, O-diagram, web, kentallen, haaloverzicht) passen niet op één afbeelding; vector-tekst blijft scherp; dezelfde tekenfuncties als op het scherm. |
| Zero-phase | De segmentsnelheden komen uit een symmetrische Gauss (sigma 0,06 s) + centrale differentie: geen fasevertraging | Dit is analyse achteraf; geen aparte filterstap nodig. Nadeel: snelle keerpunten worden iets afgevlakt. |

## Kentallen: wat is betrouwbaar?

Alle kentallen komen uit de x-component langs de bootas (zijaanzicht, 30 fps, MediaPipe, romp-volgen voor de bootreferentie). Ze zijn **een benadering uit video**, geen meting aan de boot.

| Kental | Oordeel | Reden |
|---|---|---|
| Haallengte, gemiddelde snelheid | redelijk | Integraal van de handvatsnelheid; schaalfout door T (ca. 7% in m), en een drift van de bootreferentie wordt gecorrigeerd/afgekeurd (>25%). |
| Maximale snelheid | redelijk, **iets te laag** | Gauss van 0,06 s vlakt pieken af. |
| Tempo, stuwtijd, recovertijd, ritme | goed, **zolang catch/finish kloppen** | Direct de haalmarkeringen. De finish is bij MediaPipe structureel 200-300 ms te laat (docs, stand na coach-referentie); op J07 geeft de handmethode bovendien onrustige finishes (stuwtijd 1,3-1,7 s tegen 0,96 s volgens de coach-markeringen). Ritme is dus alleen zo goed als de finish-detectie. |
| Positie van het maximum (handvat en segmenten), drukopbouw, drukafbouw, keersnelheid inpik/uitpik | **indicatief (≈)** | Gevoelig voor de catch/finish-tijden (catch-fout -150 tot +250 ms per clip) en voor de piekkeuze op een afgevlakte curve; keersnelheid over 10 cm (= 0,2 T) is op 30 fps een paar beelden. |
| Aandeel benen/rug/armen, segmentlengtes | redelijk, **armen onderschat bij kleine/verre roeiers** | De pols-poort laat de armen vaak wegvallen (J06: armen ca. 11% tegen 27% in het voorbeeld). Bij meer dan 50% afgeleide armsamples doet de volgorde-uitspraak niets over de armen. |
| Massaverplaatsing in de recover | **niet gebouwd** | Het massamiddelpunt vraagt segmentmassa's en posities van hoofd, romp, armen en benen; onze punten (heup, schouder, pols, knie/voet uit het beenmodel) en de aangenomen verdeling maken er een schatting op een schatting van. Als open punt gemeld. |
| Splittijd 500 m | alleen met GPS (live-opname) | Niet uit video. |

Alleen betrouwbare halen met een geldige handvatbaan tellen mee in gemiddelden, spreiding, O-diagram-gemiddelde en web. Onzekere halen kun je kiezen (gestippeld, met de reden); ze tellen niet mee.

## Eenheden

T = schouder-heup in het beeld. `T = 0,29 x lichaamslengte` (Drillis & Contini: schouder 0,818 en heup 0,530 van de lengte; 0,288), spreiding tussen personen ca. ±7%; een schuin standpunt of gedraaide romp maakt T in het beeld korter. Dus: m en m/s hebben ca. 7% systematische onzekerheid bovenop de meetruis; verhoudingen (%, aandelen, posities, tijden) hebben dat niet. **Vergelijken van sessies van verschillende roeiers** gebeurt in T (lichaamsgrootte-onafhankelijk in de zin van "romplengtes"), niet in m. Kwaliteitsindicatie per sessie: romp in pixels (J06 58 px), beelden/s en een geschatte foutmarge (aangenomen 2 px ruis per punt; **niet** gemeten tegen een referentie).

## Metingen op de emulator

Debug-analyse via intents (`debug_video`), daarna `--es debug_sessions list|<id>`. Beide analyses zijn als sessie bewaard (`SESSION_SAVED`), de lijst toont ze met miniatuur, datum, aantal halen, SPM en aandeel betrouwbaar, en heropenen draait alleen de rekenkern.

| Sessie | halen | betrouwbaar | analyse | bewaren | heropenen (lezen + kern, emulator) |
|---|---|---|---|---|---|
| J06 | 11 | 6 | 54 s (extractie 48 s, kern 5,7 s) | direct na afloop | 22 s (kern 20 s: de emulator was druk); eerder 5,7 s |
| J07 | 9 | 5 | 61 s (extractie 58 s, kern 3,5 s) | direct na afloop | n.v.t. |

### O-diagram: waarom de vorm eerst niet klopte, en de oplossing

Eerste versie (J06, handmethode): benen vlak ~2 T/s over 0-90%, armen vanaf 5%, rug piek ~40%. Onderzocht (a-e uit de vraag):
- (a) **Wat werd getekend:** gemiddelde + haal 4 + referentie J07 door elkaar. Nu staat er een expliciete legenda (kleuren per segment) en een regel met wat dik/dun is.
- (b) **Resampling op handvatpositie:** de positie is `p = integraal van de handvatsnelheid`; in de drive is ze monotoon (lopend maximum voor de zekerheid), de recover wordt lineair teruggesloten. Geen smeer-effect: op de coach-halen is de uitkomst identiek met die op tijd (lab en Kotlin).
- (c) **Smoothing:** Gauss van 0,06 s (zero-phase); afvlakking van pieken is klein, de volgorde van de pieken verandert er niet door.
- (d) **Segmentdefinities en tekens:** benen = d/dt(heup - voetanker), rug = d/dt(schouder - heup), armen = d/dt(pols - schouder), langs de bootas; de som is het handvat. Getest: de som is exact het handvat (1e-9) in elk punt van het O-diagram.
- (e) **Armen/pols-poort:** armaandeel op J06 ~11%, maar de armsnelheid in de drive is niet door poort-gaten vervormd (afgeleide arm-samples worden apart geteld; bij >50% doet de volgorde-uitspraak niets over de armen).
- **Oorzaak:** de gedetecteerde catch/finish liggen ~0,3 s later dan de coach-markeringen (zie `analyse-algoritmes.md` 16.1b): het venster van de haal begon op J06 40% te laat. Op coach-venster en op gedetecteerd-min-0,29 s: benen < rug < armen in 10 van 10 halen (testen `OdiagramPhaseTest`, `strokeMetrics.test.ts`, J06); op het gedetecteerde venster 5 van 11.
- **Fix:** het analysevenster voor het O-diagram, de kentallen, de volgorde en de tijdgrafiek wordt met `PhaseCalibration` (hand: catch en finish 0,29 s; cyclus: 0,06 en 0,26 s) vroeger gelegd. De haalmarkeringen in de speler, de SPM en de betrouwbaarheidscontroles blijven zoals ze waren (de controles zijn op de gedetecteerde markeringen afgesteld; het verschuiven verslechterde ze: slideShort 4 -> 8 op J06).
- **Wat de data wél en niet laat zien:** met de coach-halen piekt de beenbijdrage vroeg (10-20% van de haal) maar blijft daarna hoog (1,3-1,9 T/s tot de finish); in het lab is dat ook zo (tijdprofiel: benen 1,5-1,9 T/s over de hele drive, piek op 21-47% van de drive). De "benen doen de laatste 40% niets meer" van het voorbeeld-rapport zien we niet: de heup beweegt tot de finish mee door de zwaai van de romp, en de bootreferentie overschat de slide (docs hoofdstuk 13). De volgorde (benen eerst, rug in het midden, armen laatst) klopt wel. Dit is geen fout in het O-diagram maar een eigenschap van "benen = heup t.o.v. voetpunt".
- **Beperking:** de calibratie is in-sample (J03, J06, J07) en de catch verschilt per clip tot 0,4 s (J07 handmethode: -0,12 s; J07 geeft ook zonder calibratie geen goede volgorde: 2 van 5 met coach-halen).

### Volgorde-uitspraken: marge, stelligheid en de J06-controle

Besluit (coach/lead): bij onzekere haal of onzekere catch/finish afzwakken of verbergen; stellige taal alleen bij betrouwbare halen met een verschil groter dan de geschatte timingfout. Gebouwd:
- Verschil < 50 ms: telt niet; 50-100 ms: "Mogelijk ... (ca. N ms; dicht bij de meetmarge)"; >= 100 ms (en betrouwbare haal, armen gemeten, **gemeten bootreferentie**): stellig. Onzekere haal of heupgemiddelde als bron: "Onzekere haal: geen uitspraak over de volgorde" (de ms blijven alleen in de database). Onderbouwing van de 50/100 ms: `analyse-algoritmes.md` 16.1 (venster 0,15 s te laat: tot 45 ms verschil p90; spreiding van de gedetecteerde catch 0,06-0,19 s binnen een clip).
- **Optie 3 (piekmeting onafhankelijk van het venster) niet gebouwd:** de calibratie haalt de systematische fout eruit; een venster dat te vroeg begint is veilig. Een venster-onafhankelijke piek (bijv. piektijd t.o.v. de nuldoorgang van de handvatsnelheid) is niet eenvoudig te valideren: de nuldoorgang ligt zelf 0,27 s na de coach-finish (gemeten, sd 0,04) en is bij de catch ruisig (sd 0,22 s).
- **Zelfde invoer, zelfde uitkomst:** op de golden-invoer geven lab en Kotlin identieke ms-pieken, onsets, afwijkingen (ook `firm`), oordeel en zekerheid (`GoldenTest`). Met de 11 coach-halen van J06 is de drive-volgorde **11 van 11** correct (en de recover), met of zonder de marge.
- **App, J06 (gedetecteerde halen + calibratie, emulator):** van de 11 halen zijn er 3 stellig te beoordelen (gemeten bootreferentie): haal 3, 9 en 11, alle drie "klopt" in drive en recover; de andere 8 zijn onzeker of steunen op het heupgemiddelde en krijgen geen uitspraak. Zonder de nieuwe regels meldde de app "rug opent te vroeg" in 4 halen (70-170 ms); die zaten op het ongecalibreerde venster en op het heupgemiddelde.
- **App, J07:** 5 stellig te beoordelen halen (bron voetenbord/romp): 1 van 5 klopt, in de andere meldt de app "rug opent te vroeg" (120-220 ms) of "mogelijk" (90 ms). J07 heeft een onbetrouwbare bootreferentie (het lab vond ook met coach-halen maar 2 van 5), dus deze uitspraken moeten met de coach getoetst worden voordat ze als waar gelden.

### J06/J07: plausibiliteit van de kentallen

| | coach-markeringen (lab) | gedetecteerd (app, hand) | opmerking |
|---|---|---|---|
| J06 stuwtijd / recover / ritme | 0,75 s / 1,47 s / 195% | 0,75 s / 1,46 s / ~195% | ritme op het water ligt hoger dan op de ergometer uit het voorbeeld (136%): normaal, de recover is op het water langer |
| J07 stuwtijd / recover / ritme | 0,96 s / 1,56 s / 163% | 1,1-1,7 s / 0,8-1,5 s / 84% gemiddeld | de handmethode legt de finish op J07 te laat; ritme en stuwtijd daar niet vertrouwen |
| J06 haallengte (T) | 2,16 (kern, coach-halen) | 2,75 (live-modus, 6 betrouwbare halen) | 2,2-2,75 T = 1,1-1,4 m bij T = 0,5 m: past bij een handvatbaan van een skiff/2- |
| J06 slide (heup, T) | n.v.t. | 0,93 +- 0,11 | 0,47 m bij T = 0,5 m, beenlengte ca. 1,0-1,2 T: past |

## Wat de coach moet testen

1. Eerst een bekende video analyseren en in "Analyse" openen: klopt de lijst (miniatuur, halen, SPM, % betrouwbaar), hernoemen en verwijderen (de video blijft staan)?
2. Staat de **photo-picker-toestemming** nog geldig na een herstart van de telefoon? De app vraagt een persistente toestemming; lukt dat niet, dan staat er "video niet meer beschikbaar" en kan de haal niet afgespeeld worden (het overzicht werkt wel).
3. Lengte van de roeier invullen: kloppen de meters (haal 1,1-1,5 m)?
4. O-diagram: lijken de vormen op wat je verwacht (benen blauw eerst, rug oranje, armen rood laatst, handvat zwart gelijkmatig)? Is "alle halen" rustig of rommelig?
5. Web en tabel met een andere sessie als referentie (bijv. dezelfde roeier eerder).
6. Rapport delen: leesbaar op papier/telefoon?
7. Live-opname: wordt hij na het stoppen als sessie bewaard (`SESSION_SAVED id=... live=...` in logcat) en staat hij in de lijst?

## Open punten

- **Heropenen kost de rekenkern** (seconden). Als dat op de Xiaomi niet snel genoeg voelt: het resultaat per sessie cachen (de afgeleide kentallen staan al in Room) of de kern incrementeel maken.
- **De calibratie van de haalmarkeringen is in-sample** (3 clips) en de catch verschilt per clip tot 0,4 s. Met meer coach-markeringen (ook van andere camerastanden) opnieuw bepalen; overweeg de calibratie ook op de speler-grafiek (krachtbron per haal) toe te passen: die staat nu nog op de gedetecteerde markeringen.
- **Massaverplaatsing in de recover** niet gebouwd (zie boven).
- Live-opname als sessie is niet op een echte camera getest.
- De tijdgebaseerde krachtbron-grafiek per haal staat niet in het overzicht (vervangen door het O-diagram); wil de coach hem daar toch, dan is `SegmentChart` hergebruikbaar.
- Vergelijken van sessies gebeurt in T; bij zeer verschillende roeiers (lengte) is een vergelijking in m eerlijker maar onzekerder (+-7% per roeier).
- Het lab (webpagina) toont de nieuwe kentallen nog niet; alleen de rekenfuncties zijn er (en getest).
- Uit fase 3, bewust uitgesteld: algemene bediening-opknapbeurt en de duurtest (30-60 min).

## v0.4.1: O-diagram strak, gemiddelde van 5 halen, nieuwe layout, bijlagen en plausibiliteitstoets

Feedback coach: het O-diagram was niet strak genoeg (benen bleven 1,8 T/s, lus sloot niet bij 100%, ruizig gemiddelde), hij wil het gemiddelde van 5 goede halen; later: leesbaarheid ("gekaderde blokken met ronde hoeken, meer kerngetallen, bronnen in de bijlage") en betrouwbaarheid van de getallen. Onderbouwing en getallen: [`analyse-algoritmes.md`](analyse-algoritmes.md) 16.4, 16.4b en 16.5. Samengevat:

- **Venster van keerpunt tot keerpunt** voor het O-diagram en alle handvat- en segmentkentallen (handvat start en eindigt op ~0 T/s: J06 0,00 / -0,00 T/s tegen 0,74 / 4,52 voorheen; haallengte J06 ca. 3,0 T); tijdkentallen en volgorde blijven op de gecalibreerde markeringen.
- **Benen blijven heupgebaseerd.** Benen uit de kniehoek (en een hybride met kniehoek-slot) zijn gemeten en verworpen: ze gaven de benen 10-30% en de rug 40-60% van de haal, ver buiten de literatuur (benen 45-60%, rug 25-35%, armen 15-25%) en met benen die in de recover minder bewegen dan de rug. Heupbenen op het keerpuntvenster: aandelen J06 (5 beste halen) 53 / 29 / 18%, benen 60-100% van de haal 0,97 T/s tegen 1,49 voorheen. De wens "benen naar nul na het strekken" is daarmee niet volledig gehaald (zie open punten).
- **Gemiddelde van de 5 beste halen** (`selectStrokes`, handmatig aan te passen per haal, bewaard in Room); dezelfde halen voor O-diagram, kentallen en web. Waarschuwing bij < 3 halen.
- **Eén beoordeling overal:** de controles op de bootreferentie draaien op het gecalibreerde venster, ook in de speler. J06: 10 van 11 betrouwbaar (was 6), identiek aan de beoordeling met coach-markeringen; J07 en J03 blijven onzeker (cijfers in 16.4b). "Betrouwbaar" = controles gehaald én geldige handvatbaan.
- **Layout:** kaarten met afgeronde hoeken, kerngetallen-blok (9 tegels, verschil t.o.v. gekozen referentie), conclusies in gewone taal met nummer (B.n), halenlijst met schakelaar per haal, uitklapbare "Bron" per kaart; PDF met dezelfde blokken en achteraan de bijlagen A-E.
- **Plausibiliteitstoets** (`npm run plausibility`, `PlausibilityTest`, `ReportConsistencyTest`): 46 pass, 8 warn, 0 fail.

### Open punten v0.4.1
- De wens van de coach dat de benen na het strekken naar ~0 T/s gaan, is met de gemeten heupbeweging niet te combineren met realistische aandelen; de coach moet kiezen (aandelen volgens de literatuur, of strakkere benen met een groter aandeel voor de rug).
- J07 en J03 hebben te weinig goede halen voor een gemiddelde van 5 (J07: 1-3, J03: 0).
- PDF is alleen staand (A4); het scherm heeft staand en liggend.
- De arm-aandelen (J06 18%, J07 28-35%) zijn gevoelig voor de pols-poort.
