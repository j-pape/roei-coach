# Wijzigingen

Alle noemenswaardige wijzigingen per versie, van de laatste commit (0.4.1) tot 1.0.0. De tussenversies 0.5.0 en 0.5.1 zijn niet apart
uitgebracht; ze staan hier samen onder 0.5.x, ingedeeld naar de fase-notities in `docs/`.

## 1.0.1

**Demo-ergometers staan standaard uit (iPhone en Android).**

- **Nieuw: Instellingen > Ergometer > "Demo-ergometers tonen".** De gesimuleerde PM5 en WaterRower verschijnen alleen nog bij het kiezen van een apparaat als deze instelling aan staat. Standaard is hij uit, zodat gewone gebruikers alleen hun echte ergometer zien. Een nieuwe installatie begint ook op "PM5" in plaats van op de demo. Dit is een bewuste gedragswijziging op Android en iPhone; wie de demo wil gebruiken (bijvoorbeeld de App Store-beoordelaar) zet de instelling aan.
- **Versie:** 1.0.1 (Android `versionCode` 1000100; de iPhone-app volgt `versionName`).
- **Getest op Android:** 1.0.1 is op 2026-12-13 door de eigenaar getest op zijn eigen Android-telefoon via de interne testtrack van Google Play, als update over 0.8.1.

## 1.0.0

**Eerste versie voor iPhone en Android samen. Voor Android grotendeels interne herstructurering: eerst testen op een echte telefoon voordat deze versie wordt uitgebracht.**

- **Gedeelde code:** de schermen Sessies, Rapport, Ergometer, Galerij, Speler en Ploeg, het live-scherm met de engine en de opnamefunctie (`LiveEngine`, `LiveRecorder`, `LiveViewModel`), de ergometer-weergave (`ErgOverlay`, met de geluidssignalen op Android ongewijzigd in `ErgBeeper`), de opslag (Room KMP, `SessionStore`), het rekenwerk en de analysepijplijn (`:core`) en de PDF-opmaak (`ReportPdf`, nu achter een tekeninterface) staan nu in gedeelde modules (`android/core`, `android/storage`, `android/shared`) die Android en iPhone samen gebruiken. Alle teksten staan in Compose Resources.
- **Geen bedoelde zichtbare wijzigingen op Android.** De uitkomsten zijn per stap gecontroleerd met de bestaande golden-, sidecar-, sessie- en pdf-tests (de pdf-tekenopdrachten zijn opdracht voor opdracht gelijk aan de oude), plus een nieuwe test die de ruwe ergometer-logs van de oude en nieuwe schrijver vergelijkt. Het databaseschema en de bestandsformaten (video, zijspoor, ergometer-log) zijn ongewijzigd; bestaande sessies blijven behouden.
- **Speler:** soepeler scrubben (de beeldpositie volgt je vinger met een beperkt aantal zoekopdrachten per seconde en zoekt bij loslaten exact).
- **Kleine tekstwijziging:** op de ploegkaart staat nu een spatie vóór "t.o.v. het ploeggemiddelde".
- **Nieuw:** de iPhone-app (Live met camera en gps, opname analyseren, rapport en delen, ergometer via Bluetooth). Voor Android verandert hierdoor niets, behalve de gedeelde code hierboven.
- **Voor het uitbrengen:** deze versie is voor Android nog niet op een echt toestel getest. Test eerst Live (camera, gps, opnemen), Ergometer (PM5 en WaterRower), analyse van een opname, het rapport (pdf), delen en het updaten vanaf 0.8.1 met behoud van sessies en instellingen. Er is geen Android-release gebouwd of gepubliceerd. (bijgewerkt: zie 1.0.1)

## 0.8.1

**Testrelease: interne herstructurering voor de aankomende iPhone-versie, geen bedoelde zichtbare wijzigingen.**

- Het thema, het startscherm, de uitleg (Help) en Instellingen staan nu in een gedeelde module (`android/shared`) die Android en iPhone samen gebruiken; 69 teksten zijn daarheen verhuisd. Alles hoort er hetzelfde uit te zien en te werken als in 0.8.0.
- De instellingen worden nog steeds in hetzelfde bestand ("settings", SharedPreferences) en onder dezelfde sleutels bewaard, dus je bestaande instellingen blijven na de update behouden.
- Doel van deze versie: op een echte telefoon controleren, als update van 0.8.0, dat de schermen gelijk zijn en de instellingen behouden blijven. Zie je een verschil, meld het dan.
- Geen nieuwe machtigingen, geen wijziging in database of analyse.

## 0.8.0

**Live en Ergometer eenvoudiger: tijdens het roeien alleen wat je nodig hebt, de analyse volgt achteraf.**

- **Live:** het scherm toont het camerabeeld om te richten, groot de SPM en de split per 500 m (gps, zoals voorheen), een REC-aanduiding en de stopknop. Geen skelet, sporen, benen, rug, armen of krachtbron meer tijdens het roeien. De analyse draait op 15 beelden per seconde met het huidige model (terugval 10 bij een trage telefoon); de opname blijft 30 fps. Dat is lichter voor batterij en warmte en even nauwkeurig voor tempo.
- **Ergometer:** split en SPM van de ergometer, groot in beeld. Vermogen, hartslag en de krachtcurve zijn van het scherm; de ergometer neemt ze wel op, ze staan in de analyse achteraf. Bij een PM5 verschijnt "Verhouding 1 : x (van de PM5)" uit de drive- en recovertijden van het apparaat; bij een WaterRower niet.
- **Na het stoppen:** "Opname bewaard", met **Nu analyseren** (het zware model op de opgeslagen video, met voortgang) of **Later**. Later staat de opname in de lijst Analyse als "Nog niet geanalyseerd" met een knop **Analyseer**; bij een Ergometer-opname blijft de koppeling met de ergometergegevens behouden. Is de video verwijderd, dan meldt de app dat en blijft de opname staan. Terug tijdens de analyse vraagt eerst om bevestiging.
- **Verhouding haal : recover:** de berekening (som over de laatste 4 halen, "1 : 2,1") zit erin, maar in Live op het water zie je haar alleen als je de nieuwe experimentele instelling **Inpik en uitpik op het blad (test)** aanzet (Instellingen > Experimenteel). Met de handpositie wijken catch en finish op sommige opnames af van wat de coach aanwijst; de bladmethode is nauwkeuriger maar nog in test. De instelling geldt ook voor analyses en de heranalyse; elke sessie onthoudt welke methode is gebruikt (zichtbaar in de Analyse-info en de bronnen van het rapport), oude sessies blijven op de handpositie.
- **Weg:** de benen-instelling, "bevries beeld" en voetenbord aanwijzen, de bootreferentie-regel en de debugopdracht `debug_live_bench`; de romp- en bootpuntmetingen staan niet meer in het zijspoor (oudere bestanden blijven leesbaar).
- Techniek: databaseschema 7 (`sessions.analysisState`, migratie 6 naar 7; bestaande sessies zijn "geanalyseerd"); `core/LiveRatio.kt` met tests; meetscripts `lab/eval/live-signal-*.mjs` en `live-hull-score.mjs`; de golden-uitkomsten van de galerij zijn ongewijzigd. Geen nieuwe machtigingen; gps-gebruik ongewijzigd (alleen voorgrond, alleen op het toestel).

## 0.7.2

**Nauwkeuriger model voor de analyse.** De analyse van opgenomen video gebruikt nu het zwaardere model `pose_landmarker_heavy`. Het bepaalt de houding preciezer; vooral de bijdrage van de rug aan de slag (rug-bijdrage) wordt een stuk betrouwbaarder (gemiddelde fout ca. 7 tot 9 % in plaats van ca. 15 %, gemeten op door de coach goedgekeurde opnames).

- **De analyse duurt langer:** ongeveer drie keer zo lang per beeld als voorheen, vooral merkbaar op oudere telefoons.
- **De app is groter:** het model is 31 MB; de app bevat daarnaast nog het lichte model voor de Live-stand (9 MB). Er wordt nog steeds niets gedownload.
- **Live-stand ongewijzigd:** blijft op het lichte model.
- **Website (Analyseer een video):** gebruikt ook het nauwkeurige model, met eerst een melding over de downloadgrootte (ca. 31 MB) en een knop om te starten of te annuleren; de download toont de voortgang. Er wordt niets opgehaald voordat je bevestigt.
- Techniek: de golden-uitkomsten (J03, J06, J07) zijn gelijk; die gebruiken opgeslagen ruwe landmarks. Het lab gebruikt standaard heavy voor evaluatie en app-pariteit.

## 0.7.1

Kleine weergavewijziging: **knie en elleboog zijn niet meer zichtbaar**. Voor de coach tellen hand/pols, schouder, heup en voeten.

- **Skelet** (speler, Live, export, rapportbeelden, ploegweergave en de analysepagina op de website): alleen de punten pols, schouder, heup en voet; lijnen schouder-pols (de arm rechtstreeks), schouder-heup (romp) en heup-voet (het been rechtstreeks). Geen knie- en geen elleboogpunt, geen knik. Sporen (Normaal, Hand, Rug) en de zichtbaarheidsregels zijn gelijk gebleven.
- **Analyse-overzicht:** de grafiek "Elleboog (°)" is weggehaald; slide heup-voetenbord en heup/romp blijven.
- **Teksten:** ongebruikte teksten over kniehoek en elleboog zijn weg. De rapportverantwoording blijft de interne methode (die de kniehoek nog gebruikt) beschrijven.
- Techniek: de analyse is ongewijzigd. Knie en elleboog blijven intern in gebruik (haaldetectie en benen, uitpik, pols-plausibiliteit en de terugval via de onderarm); de golden-uitkomsten (J03, J06, J07) zijn gelijk. De website-versie (`appVersion`) is niet aangepast.

## 0.7.0

Nieuwe stand **Ergometer**: video en de gegevens van een Concept2 PM5 of een WaterRower (S4/ComModule) samen, zonder internet.

- **Bluetooth-laag:** `ErgometerSource` met adapters voor de PM5 (krachtcurve per haal, klassiek en nieuw formaat) en FTMS-roeiers (WaterRower), plus demo's. Alle ruwe berichten worden met de telefoonklok bewaard (gz-JSONL) zodat alles opnieuw te berekenen is. Machtigingen: BLUETOOTH_SCAN (neverForLocation), BLUETOOTH_CONNECT en voor Android 9 tot 11 de oude Bluetooth-machtigingen; nog steeds geen INTERNET. De app schrijft één opdracht naar de PM5 (0x0034, de meldfrequentie van de stroke-gegevens op 250 ms); naar een FTMS-roeier wordt niets geschreven.
- **Opnemen:** stand Ergometer met automatische roeierkeuze, start bij de eerste haal (handen vrij), stop na 15 s zonder halen of bij het einde van de PM5-workout, grote cijfers, geluidssignalen (uit te zetten), zijspoor v2 met klokgegevens, "Ruwe data delen".
- **Synchronisatie:** PM5 exact (klokfit en inpik-koppeling), FTMS per haal; kwaliteit (goed/matig/onbetrouwbaar) en handmatige schuif per sessie (±1000 ms in stappen van 10 ms).
- **Opslag:** Room-schema 6 (tabel `erg_strokes`, migratie 5 naar 6), ergometerlog in de sessiemap, opnieuw te berekenen; verwijderen ruimt alles op.
- **Analyse:** gemiddelde krachtcurve met band; bevindingen (late piek, deuk/dubbele piek met het segment dat vertraagt en dat versnelt, rug te vroeg, wisselende curve, piekkracht en piekpositie; bij FTMS vermogen, tempo en drive/recover-verhouding en het verband tussen houding en vermogen, ≥ 15 gekoppelde halen). Kaart in het analyse-overzicht met "Toon moment".
- **Rapport:** eigen ergometer-sectie in de PDF (apparaat, synchronisatie, curve met band en overlay, tabel per haal met alleen de kolommen van het apparaat, bevindingen met uitgesneden stilstaande beelden van de roeier met skelet). De beelden zijn niet vervaagd.
- **Hulp:** uitleg over de Ergometer-stand en de nominatieve disclaimer (niet verbonden aan Concept2 of WaterRower).
- **Privacyverklaring** (website): Bluetooth, ruwe ergometerdata en rapportbeelden toegevoegd (nog niet uitgerold).
- Techniek: de technische analyse (golden J03/J06/J07) is ongewijzigd.

## 0.6.2

Kleine testversie bovenop 0.6.1: een duidelijker voetenbord-symbool in Live en een groter app-icoon.

- **Live, voetenbord aanwijzen:** de knop die het beeld bevriest (om daarna het voetenbord aan te tikken) toont een schoen in plaats van een sneeuwvlok en heet "Voetenbord aanwijzen".
  Het aangewezen voetenbord krijgt kort (3 s) een richtkruis op het live-beeld.
- **Richtkruis als markering:** cirkel, vier korte streepjes en een middenpunt, in dezelfde kleur als eerst. Het is nu één symbool in Live, de speler, het ploegscherm en bij het aanwijzen in de galerij (`ui/FootIcons.kt`).
- **App-icoon:** de roeier is groter uitgesneden (schaal 0,92 in plaats van 0,684, binnen de veilige zone) op de marine achtergrond; ook in de monochrome laag (thema-icoon), het Play-icoon (`icon-512.png`) en, iets minder groot (0,86), het merkteken op het startscherm en in de pdf's.
- **Website:** nieuwe transparante favicon (`favicon.svg` met lichte en donkere variant, `favicon.ico` 16/32/48).
- Debug: bij `debug_live_replay` werkt "Voetenbord aanwijzen" nu ook (het bevroren beeld is dan het afgespeelde beeld).

## 0.6.1

Testversie voor de coach, bovenop 0.6.0: boordroeien per kant van de riem, benen alleen tot ze gestrekt zijn, een spoor dat meebeweegt met de camera, de huisstijl,
en een website die de analyse in de browser draait.

### Boordroeien: twee groepen per kant van de riem
- Bij een boordboot (2-, 4-, 4+, 8+) worden de roeiers verdeeld naar de kant van de riem (standaard de even en de oneven plaatsen). De gelijkheid van catch en finish
  (en de consistentie) wordt alleen **binnen** een groep bepaald, t.o.v. de achterste plaats van die groep; er is geen vergelijking tussen de groepen.
  Bij een 8+ is dat plaats 8 (de slag) en plaats 7, bij een 4- plaats 4 en 3, bij een 2- plaats 2 en 1.
- Het ploeggemiddelde (mediaan) bestaat per groep en alleen vanaf drie roeiers in de groep; anders staat er waarom niet. Een groep van één roeier krijgt
  "geen vergelijking: enige roeier aan deze kant".
- De groep aan de van de camera afgekeerde kant krijgt alleen **heup en romp** in de timing (de pols telt niet mee) en een uitspraak is hoogstens "mogelijk"; ook "binnen de
  meetmarge" krijgt daar de aanvulling "(minder zeker: alleen heup en romp)", in scherm en PDF. Segmenten, O-diagram, web, handvat- en armgetallen en plaatsings- en uitdraaitijd staan voor
  die groep als "niet te beoordelen vanaf deze kant", in plaats van met ≈.
- Plaatsnummers volgen overal de nummering van de coach: de boeg is 1, de slag is het hoogste nummer, met "(slag)" en "(boeg)", ook bij skullen (keuzescherm, ploegscherm en PDF). Alleen
  weergave; de indices, Room en de golden zijn niet veranderd.
- Ploegscherm: twee herkenbare blokken ("Bakboord: slag = plaats 8", "Stuurboord: slag = plaats 7", het afgekeerde blok met "alleen heup en romp"), elk met eigen
  tijdlijn, uitspraken, referentiekeuze, segmenttabel, O-diagram, web en curven; de kant van de riem per plaats staat in één kaart bovenaan en verdeelt bij een wissel
  opnieuw (alleen de kern rekent opnieuw). De PDF volgt dezelfde indeling.
- Een roeier alleen aan de zichtbare kant (groep van één) krijgt zijn eigen O-diagram met de melding "geen vergelijking: enige roeier aan deze kant", **zonder web** (zonder referentie zegt een web niets),
  op het scherm en in de PDF. Aan de afgekeerde kant blijft het "niet te beoordelen vanaf deze kant".
- Tijdlijn (scherm en PDF, skullen en boordroeien): punten buiten ±160 ms staan als driehoek aan de rand van het vlak en vallen niet meer over de haalnummers; bereiklabels en nummers hebben eigen stroken.
- Skullen (1x, 2x, 4x) is verder ongewijzigd. Nieuw: `expected.sweep` in `J06-crew.json` (een kunstmatige boordploeg uit J06) en tests in lab, kern en app.
  Methode en grenzen: `docs/analyse-algoritmes.md` 19.5. Nog niet gevalideerd op een echte boordopname; welke kant de camera ziet volgt uit de vaarrichting.

### Benen alleen tot ze gestrekt zijn (besluit coach, optie C, met B-toewijzing)
- Per haal wordt het moment bepaald waarop de benen gestrekt zijn: het eerste moment in de drive waarop de gladgestreken rechte afstand heup-enkel binnen 0,05 T van zijn maximum
  komt (zonder betrouwbare enkel blijft de beenmeting zoals ze was, met ≈). Daarna zijn de benen n.v.t.: beensnelheid 0 in de segmentgrafiek, het O-diagram, de aandelen, de pieken en de
  volgorde-uitspraken. De beweging die daarbij wegvalt gaat niet naar de rug maar staat als dun grijs vlak "niet toegewezen" in de grafieken (en als kental, in de bron A.12 van het rapport).
- Aandelen over benen (tot het strekmoment), rug en armen, samen 100%: J06 39 / 38 / 23% (was 53 / 29 / 18). Nieuwe kentallen "benen gestrekt op X% van de haal" (kerngetal, ≈) en "niet toegewezen".
- Marker "benen gestrekt" in de segmentgrafiek (app, lab en PDF); het overzicht en de PDF tonen de grijze band in O-diagram en tijdgrafiek.
- Plausibiliteit: "som = handvat" is nu benen + rug + armen + niet toegewezen; nieuwe toetsen "beensnelheid na gestrekt" (FAIL) en "niet toegewezen" (WARN > 30%). Lab en kern golden-gelijk
  (nieuwe velden `reach`, `rest`, `legsExtSec`). Opgeslagen sessies worden opnieuw berekend (analyseversie 4). Methode: `docs/analyse-algoritmes.md` 16.4b; uitleg: `docs/uitleg-benen-einde-haal.md`.
- Nieuw kerngetal "benen gestrekt op ≈X% van de haal"; het aandeel "niet toegewezen" staat als grijze band in de segmentgrafiek, het O-diagram en de tijdgrafiek (app, lab, website en PDF).

### Spoor aan het volgkader
- Het spoor (Hand en Rug) wordt vastgelegd in coördinaten van het volgkader (de bijgesneden, ingezoomde weergave) waarin het is gemaakt en bij het tekenen via het kader van het huidige
  beeld teruggerekend (`TrailMath.anchor`). Daardoor blijft het spoor staan ten opzichte van roeier en boot als de camera meedraait of zoomt. Geldt voor het afspeelscherm, de gedeelde analysevideo
  en het ploegscherm (daar met het kader van de slag).

### Huisstijl: "Verfijnd klassiek" met de roeier bij de vangst
- Nieuw merkteken (variatie A): een blauwe roeiersilhouet bij de vangst met wit skelet en helderblauwe gewrichten, plus een bootlijn, op een marine tegel (#0B2A4A).
  Bron en gebruiksregels: `docs/huisstijl.md` en `docs/huisstijl/` (merkteken, vierkante icoon-bron, woordmerk).
- Launcher-icoon: adaptief, voorgrond als vectortekening binnen de veilige zone (66%), achtergrond marine, plus een eenkleurige laag voor thema-icoontjes (Android 13+; alleen
  skelet en bootlijn). De oude roeiriem-tekening is vervangen; geen rasterbeelden in het icoon.
- Thema: palet van de huisstijl (primair #0B5CAD, accent #5CC8FF, achtergrond #F6F9FC, tekst #12202E; tekst op primair 6,7:1) en een afgeleid donker thema. De app volgt niet
  langer de dynamische kleuren (Material You) van het toestel, zodat het merk overal hetzelfde oogt. Grafiek- en overlaykleuren (benen, rug, armen) zijn ongewijzigd.
- Semantische kleuren: de vaste oude groen- en roodtinten in schermen, grafieken en PDF's zijn vervangen door `Semantic.*` uit `Theme.kt`. Het label "Haal N gekozen" is nu in de tekstkleur
  met een oranje bolletje (het oranje alleen was te licht als tekst).
- Startscherm: het merkteken boven de titel. PDF-rapporten (sessie en drone): klein merkteken rechtsboven op de eerste pagina en de titel in het primaire blauw.
- Play Store: nieuw `icon-512.png` (32-bit PNG met alfakanaal, 512 x 512), nieuwe feature graphic (merkteken plus woordmerk, geen personen) en de zes telefoonschermafbeeldingen opnieuw genomen in de nieuwe stijl (hoofden geblurd).

### Website
- Nieuw: `/analyse/`: een bezoeker kiest een lokale video, tikt op de roeier en krijgt in de browser tempo, haaloordeel, kerngetallen, aandelen, O-diagram en plaatsings- en uitdraaitijd, met een speler met skelet.
  Er is geen upload en geen server; de analyse is de code van het lab, gedeeld via `@lab` (`lab/src/analysis/session.ts` is dezelfde keten als de app). MediaPipe en het pose-model staan op de eigen server.
  De haaltabel past nu ook op 390 px breed.
- Huisstijl op de hele site, ingezoomde volgspeler, hoofden geblurd in de schermafbeeldingen, alle schermafbeeldingen opnieuw genomen uit de nieuwe app, en in de privacyverklaring Jos Pape als contact.
- Ubuntu Sans zelf gehost (`public/fonts/`, WOFF2 Latin en Latin Extended, variabel, `font-display: swap`; Ubuntu Font Licence 1.0 als `LICENCE-UbuntuFontLicence.txt` erbij); CSP met `font-src 'self'`;
  de linkcheck controleert nu ook de `url()`-bronnen in de stylesheets. Nginx (`nginx.conf`, `deploy/nginx-https.conf`) kreeg de nieuwe CSP en een regel voor `/fonts/`; de productieconfig moet opnieuw worden geïnstalleerd.

### Kleine verbeteringen en onderhoud
- Procenttekens in teksten: de teksten met een kaal `%` zijn als `formatted="false"` gemarkeerd (ze worden zonder opmaakargumenten opgehaald, dus `%%` zou dubbel op het scherm staan); de test `StringsPercentTest` bewaakt dat er één `%` getoond wordt.
- Eén analyseketen: `lab/eval/plausibility.mjs` gebruikt nu `summariseSession` (`lab/src/analysis/session.ts`, met de optionele `cycles` voor coach-markeringen) in plaats van een eigen kopie, zodat website, lab en plausibiliteitstoets dezelfde keten delen. Uitvoer voor en na is identiek.
- Plausibiliteit: 79 pass, 10 warn, 0 fail. Lab 305 tests, kern 213, app 81 (zie de stand in PLAN.md).

## 0.6.0 (testversie voor de coach)

### Bediening en uiterlijk (opknapbeurt)
- Startscherm met de drie standen **Live**, **Opname analyseren** en **Analyse**, met rechtsboven **Instellingen** en **Hulp en over**.
- Nieuw: **Instellingen** (GPU/CPU voor de pose-herkenning, standaardlengte van de roeier voor nieuwe analyses, standaard spoor-modus). Alleen
  bestaande instellingen zijn hierheen verhuisd; lens, 4K, stabilisatie en auto-zoom blijven bij Live omdat ze van de camera afhangen.
- Nieuw: **Hulp en over** met korte camera-tips, wat de banden, stippen en het teken ≈ betekenen, de versie en een link naar de
  privacyverklaring (het adres is voorlopig tot de site live staat).
- Eén kaartstijl overal (afgeronde hoeken, dunne rand), één typeschaal, vaste knopstijl (gevuld voor de hoofdactie, omrand voor de rest),
  terugpijl en titel boven elk scherm, chips die nooit afbreken, knoppen en pictogrammen van minstens 48 dp met inhoudsbeschrijving.
- Terug verliest geen werk: een lopende analyse vraagt eerst om bevestiging, een lopende live-opname wordt eerst gestopt en bewaard,
  een klaar resultaat staat al in de lijst Analyse.
- Het keuzescherm van een opname werkt ook liggend (beeld links, keuzes rechts) en houdt de startknop altijd in beeld.
- Alle teksten van de schermen staan in `strings.xml` (Nederlands).

### Kleine verbeteringen
- Ploegscherm: de kant van de riem (bakboord of stuurboord) van een plaats is te wisselen; de app rekent dan alleen de kern opnieuw uit de bewaarde
  gegevens, de video wordt niet opnieuw geanalyseerd.
- PDF: de eenheid op de y-as van de O-diagrammen overlapt niet meer met de aslabels (vooral zichtbaar op de kleine grafieken per plaats).
- Lijst Analyse: **Alles wissen** met bevestiging (de video's zelf blijven staan).

### Bovenaanzicht met een drone (experimenteel)
- Kijkhoekkeuze in het keuzescherm, voorcontrole (bij "onzeker" worden geen hoeken getoond), resultaatscherm met riemhoekgrafiek, catch,
  finish en boog per riem, koersvastheid en een PDF-rapport. Alleen een skiff recht van boven op ongeveer 19 px/m geeft bruikbare hoeken (zie `docs/fase-5b-drone.md`).

### Website en Play Store
- Website `website/` (Nuxt, statisch, Nederlands): home, schermafbeeldingen, hulp, privacyverklaring. Lokaal op http://127.0.0.1:5175, nog niet uitgerold.
- Play Store-voorbereiding: release-build met R8 en ondertekening, launcher-icoon, geen `INTERNET`-machtiging, Data safety-antwoorden, store-teksten en
  checklist voor de coach (`docs/play-store/`).

## 0.5.x

### Ploeganalyse (fase 5a en 5c)
- Boottype 1x, 2x, 4x en boordroeien (2-, 4-, 4+, 8+) met de kant van de riem per plaats; de app stelt de plaatsen voor, de coach bevestigt.
- Elke roeier los gevolgd en geanalyseerd; ploegscherm met de tijdlijn per haal (catch en finish t.o.v. de slag, banden van 50 en 100 ms) en een kaart per plaats.
- **Uitlichten** van één roeier (volle kleur, dikke lijn; de rest grijs), ook in de video.
- **Lichaam-timing per segment** (benen, rug, armen), **O-diagram per roeier** t.o.v. de slag en **web per roeier**.
- **Referentie**: de slag of het ploeggemiddelde.
- Uitspraken per haal zijn nooit stellig: "binnen de meetmarge" of "mogelijk".
- Ploegsessies in de database (Room-schema 3 en 4 met migraties); heropenen rekent alleen de kern.
- PDF-rapport voor de ploeg. Alles heet "lichaam/handvat-timing (geen bladmeting)".

### Weergave en kentallen
- **Spoor-modi** (Normaal, Hand, Rug) in het afspeelscherm, het ploegscherm en de gedeelde analysevideo.
- **Beenmodel**: de benen worden gemeten als heup t.o.v. het voetenbord (vast voetanker); het aandeel benen aan het eind van de slag is nog een bekende beperking.
- **Plaatsingstijd en uitdraaitijd** van het handvat als kental (altijd indicatief, ≈).
- Plausibiliteitstoets (lab en kern) en de app-test `ReportConsistencyTest` als kwaliteitspoort.

## 0.4.1
Laatste gecommitte versie: live, opname analyseren en analyse (O-diagram, web, kentallen, PDF) voor één roeier.
