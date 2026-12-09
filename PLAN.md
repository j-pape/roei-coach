# Roei-Coach — Projectplan

*Versie 1 — 28 november 2026*

## 1. Doel

Een Android-app waarmee een roeicoach met de camera van zijn telefoon de roeier analyseert:

- **Skelet-overlay** op de scharnierpunten: voeten, knieën, heupen, schouders, ellebogen en handen.
- **Bewegingsvolgorde** zichtbaar maken (benen → rug → armen in de haal, armen → rug → benen in de recover).
- **Tempo (SPM)** live tonen, berekend uit de beweging.
- **Snelheid en splittijd (/500 m)** via GPS.
- **Haal-markers**: blad in het water (catch) en blad uit het water (finish). Later eventueel ook het moment van druk zetten (buiging van de steel).

Drie standen:

| Stand | Wat | Input |
|---|---|---|
| 1. Live | Skelet, SPM, snelheid en split live in beeld, met opnameknop | Camera + GPS |
| 2. Opname analyseren | Video uit de galerij achteraf analyseren | Galerij |
| 3. Analyse | Grafieken per haal, bewegingsvolgorde, catch/finish, vergelijken tussen halen. Skiff of ploeg (meermans) | Resultaat van stand 1 of 2 |

Daarnaast een promotiewebsite op **roei-coach.nl**, gehost op de bestaande VPS.

---

## 2. Technische keuzes

### 2.1 App: native Android met Kotlin

| Onderdeel | Keuze | Waarom |
|---|---|---|
| Taal / UI | **Kotlin + Jetpack Compose** | Standaard voor Android en de beste prestaties voor live videoverwerking |
| Camera | **CameraX** (Preview + ImageAnalysis + VideoCapture) | Live beeld analyseren en tegelijk opnemen |
| Pose-herkenning | **MediaPipe Pose Landmarker** (Apache 2.0) | Draait op het toestel, ook offline op het water. 33 punten, waaronder hiel en voorvoet, enkel, knie, heup, schouder, elleboog en pols. Ondersteunt meerdere personen |
| GPS | **Fused Location Provider** (alleen voorgrond) | Snelheid en split. Alleen voorgrondlocatie maakt de Play Store-keuring veel eenvoudiger |
| Opslag | **Room** (SQLite) + videobestanden in MediaStore | Sessies, halen en meetreeksen lokaal bewaren |
| Grafieken | **Vico** (Compose-charts) | Lichtgewicht en native |

**Waarom geen Flutter of React Native?** Live pose-herkenning op 30–60 fps met overlay en een gelijktijdige opname is precies het soort werk waar een cross-platform-laag extra werk en vertraging oplevert. We bouwen alleen voor Android, dus een cross-platform-framework levert hier niets op.

**Pas op met licenties:** populaire alternatieven zoals Ultralytics YOLO-pose zijn **AGPL-3.0**. Dat is niet geschikt voor een gesloten app in de Play Store. Als MediaPipe bij meermansboten tekortschiet, kijken we naar **RTMPose** of **MoveNet MultiPose** (beide Apache 2.0).

### 2.2 Web-analyselab eerst (aanbevolen)

Je opperde een webversie die alleen opnames verwerkt. **Dat raad ik aan als eerste stap**, met een duidelijk doel: het ontwikkelen en valideren van de analyse-algoritmes. Of de herkenning en de haaldetectie op echt roeibeeld werken, is het grootste risico van het hele project. In de browser kunnen we dat het snelst testen.

- **TypeScript + Vite + MediaPipe Tasks Vision (JS/WASM)**, hetzelfde model als op Android.
- Video uploaden → skelet-overlay → hoeken en posities → haaldetectie → SPM → grafieken.
- Exporteert **keypoint-reeksen als JSON**. Die worden onze vaste testset ("golden data"), waarmee later ook de Kotlin-versie wordt getest. Zo weten we zeker dat beide versies hetzelfde rekenen.
- De rekenkern is klein (filteren, piek- en omkeerpunten zoeken, hoeken en timing), dus het overzetten naar Kotlin is overzichtelijk.
- Bijkomend voordeel: dit kan later een demo of een gratis "probeer het"-functie op roei-coach.nl worden.

### 2.3 Website roei-coach.nl

Dezelfde aanpak als `../jospape`: **Nuxt, statisch gegenereerd**, uitgerold naar de VPS (Ubuntu + Nginx + Certbot) met release-mappen en een `current`-symlink, zodat terugdraaien met één handeling kan. De website host ook de **privacyverklaring**, die de Play Store verplicht stelt.

---

## 3. Hoe de analyse werkt (aanpak per meting)

| Meting | Aanpak | Betrouwbaarheid |
|---|---|---|
| **Skelet** | MediaPipe-punten per frame, licht gefilterd (One-Euro-filter) tegen trillen | Goed bij **zijaanzicht**. Voeten zitten in de boot vaak verborgen, dus daar gebruiken we de enkel of hiel als het lukt |
| **Halen detecteren** | Periodieke beweging van de handen en de heup langs de bootas. Catch = handen het verst naar voren (omkeerpunt), finish = handen bij het lichaam | Goed, ook met ruisende punten |
| **SPM** | 60 / tijd tussen opeenvolgende catches, gemiddeld over 2–3 halen | Goed |
| **Bewegingsvolgorde** | Per haal de curves van kniehoek (benen), heuphoek of romphelling (rug) en ellebooghoek (armen), plus het moment waarop elk segment begint en stopt. Grafiek: wanneer opent elk segment ten opzichte van de catch | Dit is de kern. Goed bij een skiff in zijaanzicht |
| **Blad in/uit het water** | Fase 1: afgeleid uit de handbeweging (omkeerpunt horizontaal + daling/stijging verticaal). Later eventueel echte detectie van blad en water in beeld | Benadering is redelijk. Echte detectie is lastig (zie fase 7) |
| **Druk zetten (buiging steel)** | Nice-to-have: lijndetectie op de riem/steel. Pas na de rest | Onzeker, onderzoeksfase |
| **Snelheid / split** | GPS-dopplersnelheid op 1 Hz, gladgestreken, getoond als m/s, km/u en /500 m | Goed. De coach beweegt mee met de roeier (coachboot of fiets langs de kant), dus de snelheid van de telefoon is ongeveer de bootsnelheid. Het blijft een benadering: als de coach inhaalt of achterblijft, wijkt de waarde af. In de app staat daarom het label "snelheid coach ≈ boot" |
| **Meermans** | Meerdere personen per frame, volgen per zitplaats, synchronisatie tussen roeiers | **Grootste risico**: in zijaanzicht overlappen roeiers elkaar. Aparte fase met eigen haalbaarheidstoets |

---

## 3b. Ontwerpprincipe: meerdere technieken per meting, met terugval

Beelden verschillen sterk: licht, riet, afstand, bootkleur, camerabeweging. Daarom heeft elke kernmeting **meerdere onafhankelijke technieken**. Elke techniek geeft per haal een **betrouwbaarheid** mee. De software combineert ze, of kiest de beste, en valt terug als er één faalt. In de app is altijd zichtbaar **welke techniek gebruikt is** en of het resultaat onzeker is.

| Meting | Technieken (in volgorde van voorkeur) |
|---|---|
| **Bootreferentie** | romp volgen (KLT) · dol/rigger volgen · voetenbord via één tik · gemiddelde heup (noodoptie) |
| **Voetpunt** | enkel in bootframe · catch-regel (knie recht boven voeten) · één tik |
| **Catch / finish** | lichaamshoeken (heup/knie) · handpositie · riemhoek · blad in/uit water · markering coach |
| **SPM** | periode van het haalsignaal · catch-tot-catch · (live) GPS-snelheidsschommeling |
| **Roeier volgen** | volgkader · persoonsdetector + tracker · zitplaatsvolgorde in de boot |

Regels:
- **Kruiscontrole:** technieken die het oneens zijn verlagen de betrouwbaarheid.
- **Terugvallen:** valt de beste techniek weg, dan neemt de volgende het over.
- **Eerlijk tonen:** is geen enkele techniek betrouwbaar, dan staat er "onzeker" en geen schijnzekerheid.

## 4. Fases

Elke fase eindigt met iets wat jij kunt testen.

### Stand per fase (2 december 2026, versie 0.7.0, testversie voor de coach)

| 7 Ergometer | Gebouwd (stappen A tot G, zie `docs/plan-ergometer.md`): Bluetooth (PM5, WaterRower/FTMS, demo's), opnemen met opslag van de ruwe data, synchronisatie, speler met krachtcurve, combinatie-analyse, rapport. **Nog niet gevalideerd** op een PM5 en op meer WaterRower-monitoren; zie de testhandleiding. |


| Fase | Stand |
|---|---|
| 0 Fundament en testmateriaal | Klaar: repo, structuur, testvideo's van de coach (niet in git). |
| 1, 1c Web-analyselab en betere herkenning | Klaar: lab met tests (305 Vitest), plausibiliteitstoets (79 pass, 10 warn, 0 fail), golden data. Het beslismoment is gehaald (MediaPipe werkt op roeibeeld met volgkader). |
| 1d Blad-volgcamera | Alleen als haalbaarheidsprototype in het lab (zie `docs/blade-tracking.md`, `docs/fase-1d-*.md`); niet in de app. Bladdetectie blijft fase 7. |
| 1e Krachtbron benen/rug/armen | Klaar en in de app (area-grafiek, O-diagram, beenmodel heup t.o.v. voetenbord). 0.6.1: de benen tellen tot ze gestrekt zijn ("benen gestrekt op ≈X%"), de rest staat als grijze band "niet toegewezen"; J06 benen 39%, net onder het literatuurbereik. |
| 2 Android-basis, opname analyseren | Klaar: dezelfde uitkomst als het lab (golden-test), bediening opgeknapt in 0.6.0. |
| 3 Live | Gebouwd en op de emulator getest (virtuele camera, mock-gps, opname). **Nog niet gedaan:** duurtest van 30 tot 60 minuten op een telefoon (accu, warmte) en gebruik op het water. De bediening is opgeknapt in 0.6.0. |
| 4 Analyse | Klaar: lijst, overzicht, O-diagram, web, kentallen, PDF-rapport, bronnenbijlage; plaatsings- en uitdraaitijd. |
| 5 Meermansboten | Gebouwd (5a, 5c): 1x, 2x, 4x en boordroeien, uitlichten, segmenten, O-diagram en web per roeier, referentie slag of ploeggemiddelde, riemkant wisselen zonder opnieuw analyseren. 0.6.1: boordroeien in twee groepen per kant van de riem (afgekeerde kant alleen heup en romp, hoogstens "mogelijk"; een roeier alleen aan een kant krijgt alleen zijn O-diagram) en plaatsnummers volgens de coach (boeg = 1). Nog niet gevalideerd op een echte boordopname. Beperkt op J03 en J08, zie open punten. |
| 5b Drone-modus | Gebouwd, **experimenteel**: alleen een skiff recht van boven; "onzeker" bij een slechte opname. |
| 6 Website | Lokaal klaar, **niet uitgerold**; 0.6.1: huisstijl, zelf gehost lettertype, nieuwe schermafbeeldingen en `/analyse/` (analyse in de browser met de code van het lab). Wacht op de coach (SSH-toegang voor de uitrol, `nginx-https.conf` opnieuw installeren, toestemming beelden, Play Store-URL). |
| 7 Nice-to-haves | Niet begonnen (bladdetectie, steelbuiging). |
| 8 Play Store-release | Voorbereiding klaar (release met R8, nieuwe huisstijl-icoon en -schermafbeeldingen, geen INTERNET, Data safety, store-teksten); **niets geüpload**. De coach heeft nog een account, uploadsleutel, 12 testers en de toestemmingen nodig (`docs/play-store/checklist-coach.md`). |
| 9 iOS-versie (App Store) | Besloten (KMP-kern, Compose Multiplatform, macOS-builds via GitHub Actions). **9a gedaan:** `:core` is een KMP-module met iOS-targets en een CI-workflow; de iOS-kant is nog niet op een macOS-runner gedraaid. 9b tot en met 9e nog niet begonnen. |

**Open punten (eerlijk, 0.6.2):**
- *Niet op een echt toestel getest in deze ronde:* alles is op de emulator getest (debug en release). Camera, gps, GPU-delegate, warmte en accu op de telefoon van de coach en op het water zijn nog open. R8 en 16 KB-pagina's zijn alleen op de emulator gecontroleerd.
- *Live:* de duurtest en een toestel met vier zoomknoppen (de knoppenkolom is dan hoger dan op de emulator; nog niet gezien op een telefoon).
- *Boordroeien:* welke kant de camera ziet volgt uit de vaarrichting en is niet op een echte boordopname gevalideerd (alleen op J06-kunstploegen en op J03 als 4-).
- *Website:* `/analyse/` draait op de processor van de bezoeker en is traag; MediaPipe probeert statistieken naar Google te sturen, wat de CSP blokkeert (geen netwerkverkeer, wel een melding in de console).
- *Ploegen:* J03 verliest rond 9 tot 10 s plaatsen (plaats 3 komt niet altijd terug), J08 (8+) weigert plaats 4 vaak; het automatische plaatsvoorstel is niet altijd goed (de coach moet corrigeren); de arm-vertekening bij boordroeien is een hypothese; de segmentverschillen zijn ruw (alleen "binnen de meetmarge" of "mogelijk").
- *Drone:* ≈ (mediaan 3 tot 7 graden), alleen een skiff recht van boven op ongeveer 19 px/m, rigkalibratie gevoelig voor een andere skiff, geen ploegen.
- *Meetgrenzen:* "lichaam/handvat-timing" is geen bladmeting; de beenbijdrage aan het eind van de drive is indicatief.
- *Teksten:* alle schermteksten staan in `strings.xml`, maar de teksten van de PDF-rapporten (`ReportPdf`, `DroneReportPdf`), de ploegkaarten (`CrewTexts`), de overlay in de gedeelde video en de drone-voorcontrole (`:core`, `DronePrecheck`) staan nog in code. Een tweede taal (Engels) vraagt dat eerst te verhuizen.
- *Instellingen:* de analysemodus (Live of Offline) heeft geen scherm; alleen de standaard (Live) wordt gebruikt voor galerij-analyses. Camera-instellingen staan bij Live.
- *Website en Play Store:* zie fase 6 en 8 (alles bij de coach).
- *Tests:* twee Vitest-tests in het lab (`legs`, `strokeAssess`) lopen tegen hun time-out van 5 s aan als de machine druk is; ze slagen bij een tweede run.

### Fase 0 — Fundament en testmateriaal *(kort)*
- Git-repo, projectstructuur (`lab/`, `android/`, `website/`, `docs/`).
- **Testvideo's verzamelen** (belangrijkste afhankelijkheid). Graag: skiff in zijaanzicht vanaf de coachboot en vanaf de kant, verschillende tempo's, ook slecht licht of tegenlicht, plus een 2x en een 4x/4+. Bij voorkeur op 60 fps.
- **Klaar als:** repo staat en er zijn minimaal 5 representatieve opnames.

### Fase 1 — Web-analyselab
- Video laden → skelet-overlay → haaldetectie → SPM → eerste grafiek van de bewegingsvolgorde.
- Keypoint-export als JSON, plus handmatig gemarkeerde catch- en finish-momenten als referentie.
- Lokaal draaien in Docker, net als je andere projecten.
- **Klaar als:** op je testvideo's van een skiff wordt de SPM binnen ±1 nauwkeurig bepaald en zijn catch en finish per haal herkenbaar.
- **Beslismoment:** werkt de herkenning goed genoeg op roeibeeld? Zo niet, dan stellen we hier bij (ander model, camerapositie, instructies voor de coach) voordat we in Android investeren.

### Fase 1c — Betere herkenning en betrouwbaar haalsignaal *(n.a.v. fase 1b)*
Uitkomst van fase 1b: MediaPipe vindt kleine roeiers (< ~60 px) slecht, en het polspunt is onbetrouwbaar bij de catch. Advies (advisor):
- **Eerst een referentie ("ground truth"):**
  - Op ~8 clips catch/finish handmatig markeren, door de coach.
  - Op ~120 frames de gewrichten aanklikken.
  - Nieuwe kwaliteitsmaat: PCK (raakt het punt het echte gewricht?), in plaats van alleen "% frames met persoon", want die overschat de kwaliteit.
- **Groottetest:** clip 31 kunstmatig verkleinen (60, 50, 40, 30 en 20 px) om per model de grens te meten.
- **Modelvergelijking:** MediaPipe vs. **persoonsdetector + RTMPose** (Apache 2.0; per roeier een uitsnede op volle resolutie). ViTPose als bovengrens in het lab. Dit geeft ook automatisch één kader per roeier, wat nodig is voor ploegen.
- **Nieuw haalsignaal:** heup- en kniehoek in plaats van de polspositie.
  - SPM via periodedetectie.
  - Catch = minimale kniehoek.
  - Finish = minimale ellebooghoek / maximale achteroverlig.
- **Beslisregel:** alleen overstappen van MediaPipe als het alternatief ≥ 10 procentpunt beter is op de kleine roeiers of op de pols bij de catch.
- **Let op:** de licentie van de RTMPose-gewichten (trainingsdata) controleren vóór release.
- **Uitkomst modelvergelijking (28-11):**
  - Op originele 1080p-beelden werken zowel MediaPipe als RTMPose goed: ~90% bruikbare frames. **De beeldkwaliteit is de echte oplossing**, wat de aanpak van de app (volle sensorresolutie + uitsnede) bevestigt.
  - Bij kleine roeiers is RTMPose niet duidelijk beter dan MediaPipe met volgkader. De grens ligt rond 40 px tegen ~60 px.
  - De detector + tracker geeft wél **automatisch één spoor per roeier in ploegen**, wat MediaPipe niet kan.
  - **De RTMPose-gewichten zijn niet vrijgegeven voor commercieel gebruik.** Bij de Halpe-dataset gaat het mogelijk om alleen niet-commercieel gebruik.
- **Besluit:**
  - **MediaPipe blijft het model voor de app (skiff).**
  - RTMPose en ViTPose zijn alleen voor het lab.
  - Voor ploegen (fase 5) zoeken we een licentie-schone route: een eigen getraind model op eigen roeibeelden, of de licenties laten uitzoeken. Zie `docs/modelkeuze.md`.

### Stand na coach-referentie (28-11)
J07 (1x), J06 (2x) en J03 (vier, slag) zijn gescoord tegen de markeringen van de coach.
- **Skiff en 2x (met volgkader):**
  - alle halen gevonden (recall 92–100%, 0 extra);
  - SPM-fout 0,3–1,0.
- **Catch:**
  - de systematische fout verschilt per clip, van −150 tot +250 ms;
  - één vaste correctie is dus nog niet betrouwbaar.
- **Finish:**
  - structureel 200–300 ms te laat bij MediaPipe;
  - ~100 ms bij RTMPose/ViTPose.
- **Ploeg (J03):** geen enkel model houdt de slag vast; de identiteit springt naar andere roeiers. Dit is een kernpunt voor fase 5.
- **Benen en pols:** nog niet hard te meten (te weinig zekere referentiepunten).

### Fase 1d — Blad-volgcamera (wens van de coach)
- Een **tweede ingezoomd beeld van het blad** naast de roeier, om het bladwerk bij de inpik (catch) en uitpik (finish) groot te zien.
- Aanpak:
  - **Geometrie:** het blad ligt op het verlengde van de lijn hand → dol, met de verhouding binnen/buitenboord.
  - **Visuele tracking:** verfijning in die uitsnede.
  - **Stabiele zoom:** dezelfde principes als de roeier-volgcamera.
- Eerst een haalbaarheidsprototype in het lab (J07, J06, clip 31), daarna in de app.
- Feedback coach op v1 ("rommelig"). v2 gebruikt:
  - de riem als één rechte lijn hand → dol → steel → blad;
  - de **zwarte steel** als kleurkenmerk;
  - de dol als vast draaipunt;
  - een **rustig bladvenster dat aan de boot vastzit** (alleen het blad beweegt erin).
- Later (fase 7): het blad in/uit het water automatisch herkennen als beter catch/finish-signaal.

### Fase 1e — Krachtbron: benen / rug / armen (wens van de coach)
- **Area-grafiek (gestapeld) per haal** over de haal (catch → finish = 0–100%): bijdrage van **benen, rug en armen** aan de handvatsnelheid langs de boot.
  - benen = heup t.o.v. voetenbord;
  - rug = schouder t.o.v. heup;
  - armen = hand t.o.v. schouder.
- **Eerlijk benoemd:** het is een benadering via snelheid (het gangbare model in roei-biomechanica), geen gemeten kracht.
- **Weergave:**
  - rechtsonder in de video;
  - als paneel in het lab;
  - absoluut of in %;
  - de huidige haal plus het gemiddelde van de laatste halen.
- **Volgorde:** piekmoment per segment, zodat je ziet of benen → rug → armen klopt (bijv. "armen buigen te vroeg").
- Dit wordt de kern van stand 3 (analyse) in de app.
- **Volledige haalcyclus (coach):** de grafiek loopt van catch → finish → volgende catch.
  - Duidelijke **lijnen bij catch en finish**.
  - In de recover de volgorde **armen → rug → benen**, met een controle (bijv. "slide voor de rug klaar is").
- **Beenmodel (coach):** de voeten zitten vast op het voetenbord en de details van de voet doen er niet toe.
  - één vast voetpunt per boot;
  - een constante lengte van boven- en onderbeen;
  - de knie volgt uit heup + vast voetpunt (inverse kinematica).
  - Dit maakt de kniehoek en de beenbijdrage stabiel, ook als het onderbeen uit beeld raakt.

### Fase 2 — Android-basis + stand 2 (opname analyseren)
- Kotlin-project, MediaPipe op het toestel, de analysekern overgezet en getest tegen de golden data uit fase 1.
- Video uit de galerij kiezen → analyseren → afspelen met skelet-overlay en SPM.
- **Klaar als:** dezelfde video geeft op de telefoon dezelfde resultaten als in het lab.

### Fase 3 — Stand 1 (live)
- CameraX live met overlay, live SPM, GPS-snelheid en split, opnameknop (de opname wordt bewaard met de meetdata erbij).
- **Roeier groot genoeg in beeld** (de roeier is in de praktijk vaak klein in beeld):
  - **Tik op de roeier** → de app volgt hem en analyseert een uitsnede op **volle sensorresolutie**, niet het verkleinde voorbeeldbeeld.
  - **Automatisch zoomen** (CameraX-zoom, telelens indien aanwezig), zodat de roeier een vaste hoogte in beeld houdt.
  - **Waarschuwing "te klein in beeld, zoom in of kom dichterbij"**, op basis van de minimale roeierhoogte in pixels die we in fase 1b meten.
  - **Opnemen in hoge resolutie** (1080p/4K), zodat achteraf analyseren ook een scherpe uitsnede oplevert.
  - Tip in de app: telefoon in een stuurhouder of klem.
- **Beeldstabilisatie**, in twee lagen:
  1. **Stabilisatie van de telefoon zelf** (optisch/elektronisch, via CameraX ingeschakeld waar het toestel het ondersteunt). Haalt trillingen van fiets en boot weg. Kost een beetje beeldhoek.
  2. **"Volgcamera" op de roeier**: omdat we de roeier toch volgen, toont de app een uitsnede die de roeier steeds in het midden houdt. Dit werkt live, op opnames en achteraf (ook in het lab). Hoe hoger de opnameresolutie, hoe meer ruimte er is om te verschuiven.
  - Grens: stabilisatie houdt de roeier niet in beeld als hij echt uit het camerabeeld verdwijnt. Dan moet de coach meedraaien of uitzoomen. Een gimbal helpt daar het meest op de fiets.
- Prestatiedoel: soepele overlay op een middenklasse-toestel, accu- en warmtegedrag getest bij een sessie van 30–60 minuten.
- **Klaar als:** je het op het water kunt gebruiken tijdens een training.
- **Stand van zaken (eerste versie gebouwd):** zie [`docs/fase-3-notities.md`](docs/fase-3-notities.md) (keuzes, metingen op de emulator, open punten, wat de coach moet testen). Wijzigingen t.o.v. dit plan: één tik op de roeier is genoeg en het bootpunt wordt automatisch gezaaid ("auto-voetenbord", op een fiets is een precieze voetenbord-tik niet te doen); automatisch zoomen staat standaard uit; de galerij berekent een live-opname opnieuw en gebruikt het zijspoor voor de GPS; benen standaard hybride.
- **Open punten fase 3:** de opknapbeurt van de bediening is gedaan in 0.6.0 (zie CHANGELOG.md); de duurtest van 30-60 minuten (accu, warmte, doorvoer op de telefoon) is nog niet gedaan; zie de open punten in de notities.

### Fase 4 — Stand 3 (analyse)
- Sessie-overzicht, grafieken per haal: segmenthoeken in de tijd, de volgorde benen → rug → armen, catch/finish-markers, verloop van tempo en snelheid, halen vergelijken (gemiddeld vs. een individuele haal).
- **Uitbreiding na een voorbeeld-rapport van de coach (ergometer, handmatige motion tracking):** **O-diagram** (snelheid van handvat, benen, rug en armen tegen de plek in de haal; gemiddeld, gekozen haal, alle halen, met referentie), **web** (tien assen als % van een referentie: gemiddelde van de sessie of een andere sessie; later de ploeg), **kentallen per haal** met vergelijking (haallengte, snelheden, ritme, drukopbouw/-afbouw, keersnelheid inpik/uitpik, aandelen en maxima per segment) en een **PDF-rapport**. Alleen wat de data betrouwbaar toelaat; de rest "indicatief" of weggelaten (massaverplaatsing in de recover).
- **Klaar als:** jij als coach er een bruikbaar nagesprek mee kunt voeren.
- **Stand van zaken (eerste versie gebouwd):** zie [`docs/fase-4-notities.md`](docs/fase-4-notities.md) (keuzes, betrouwbaarheid per kental, metingen op J06/J07, open punten, wat de coach moet testen) en [`docs/analyse-algoritmes.md`](docs/analyse-algoritmes.md) hoofdstuk 16. Sessies staan in Room met de ruwe per-frame-invoer als gecomprimeerd bestand ernaast; heropenen draait alleen de rekenkern.

### Fase 5 — Meermansboten
- Meerdere roeiers herkennen en per zitplaats volgen, synchronisatie tussen roeiers (catch- en finish-timing).
- **Ploegvergelijking (wens van de coach):**
  - Elke roeier wordt **los geanalyseerd**: een eigen kader en eigen meetreeks per zitplaats.
  - Alles wordt **tegelijk afgespeeld**, met **één tijdas**: de grafieken van alle roeiers liggen over elkaar, met een vaste kleur per zitplaats.
  - **Eén roeier uitlichten**: die krijgt een volle kleur en dikke lijn, de anderen worden grijs en dun. In het beeld wordt zijn skelet benadrukt. Zo bespreek je één persoon ten opzichte van de rest.
  - **Verschillen per haal** ten opzichte van de slag of het ploeggemiddelde: catch en finish te vroeg of te laat (ms), en per segment (benen, rug, armen) eerder of later.
  - Aanpak bij zijaanzicht: **één kader per roeier**. Dat is een uitbreiding van het volgkader uit fase 1b en lost een deel van het overlapprobleem op.
- Begint met een haalbaarheidstoets op je 2x- en 4x-opnames. Afhankelijk van het resultaat: een ander model of een andere camerapositie (schuin van voren of achteren).

- **Stand van zaken fase 5 (0.5.1):** de ploegvergelijking is gebouwd, zie [`docs/fase-5-notities.md`](docs/fase-5-notities.md) (stap 1-7) en `docs/analyse-algoritmes.md` hoofdstuk 17-19. Gebouwd: de timingschatter t.o.v. de slag met uitsprakenbeleid (per haal nooit stellig), volgen per plaats, keuzescherm (1x, 2x, 4x en boordroeien 2-, 4-, 4+, 8+ met kant van de riem per plaats), Room-schema 4, ploegscherm en PDF met **uitlichten van één roeier**, **verschillen per segment** (benen, rug, armen: start en piek, "lichaam-timing"), **O-diagram en web per roeier** t.o.v. de slag, **referentie slag of ploeggemiddelde** (mediaan), en een plausibiliteitstoets voor ploegen (geen stellige uitspraken per haal; een uniforme boordploeg geeft geen vals alarm). J03: de gelijktijdige uitval bij 9,5-16 s was een rietpluim voor de camera; plaats 3 komt nu terug (dekking 22,6% -> 80,3%). J08 (8+): geen enkele plaats haalt 50 px romp (39-47 px); volgen lukt (92-100% op 7 van 8 plaatsen) maar er zijn te weinig betrouwbare halen voor een timing-uitspraak.
- **Open punten fase 5:** de arm-vertekening bij boordroeien is een hypothese (geen opname met bekende bladtiming van een boordboot); de segmentverschillen zijn ruwer dan de catch/finish-lag (spreiding 30-95 ms op J06) en komen daarom alleen als "binnen de meetmarge" of "mogelijk" naar voren; het stijve plaatsmodel weigert op J08 plaats 4 te vaak (49% gedetecteerd); een 8+ op 1080p vraagt dichterbij filmen (romp >= 50 px) of een hogere resolutie; de duurtest van 30-60 minuten blijft open.

### Fase 5b — Drone-modus (bovenaanzicht)
Dronebeelden van bovenaf vragen een andere analyse dan zijaanzicht. Poseherkenning werkt van bovenaf slecht, maar het bovenaanzicht laat dingen zien die van opzij niet te zien zijn:
- **Riemhoeken:** de catch- en finishhoek per riem en de lengte van de haal (boog).
- **Synchronisatie in ploegen:** alle bladen zijn tegelijk zichtbaar, zonder overlap. Dit vult de beperking van fase 5 aan, waar roeiers elkaar van opzij overlappen.
- **Blad in en uit het water** per riem, vaak beter zichtbaar dan van opzij.
- **Koersvastheid en stuurbewegingen** van de boot.

Aanpak: detectie van boot en riemen (lijndetectie of een eigen getraind model) in plaats van poseherkenning. De video's komen binnen via de galerij (stand 2), dus er is geen aparte live-modus nodig. Elke opname krijgt vanaf het begin een kijkhoek (`zijaanzicht` / `bovenaanzicht`) mee in de data, zodat dit later naadloos aansluit.
**Haalbaarheid:** eerst testen op een paar dronevideo's (verschillende hoogtes, recht boven de boot of schuin).

- **Stand fase 5b (v0.6.0, experimenteel):** haalbaarheid gemeten op de 16 dronebeelden (zie [`docs/fase-5b-drone.md`](docs/fase-5b-drone.md)); alleen een **skiff recht van boven op ≥ 19 px/m** geeft bruikbare riemhoeken (met ≈: mediane fout 3-7 graden, p90 8-17), ploegen nog niet. In de app: kijkhoekkeuze in de galerij, voorcontrole ("onzeker" = geen hoeken), resultaatscherm met riemhoekgrafiek, catch/finish/boog, SPM en koersvastheid, PDF met bijlage, en sessies met `viewMode = bovenaanzicht` (Room schema 5).

### Fase 6 — Website roei-coach.nl *(kan parallel, vanaf fase 2)*
- Promotiepagina, schermafbeeldingen en demo, privacyverklaring, link naar de Play Store.
- Uitrol naar de VPS met dezelfde runbook-aanpak als jospape.
- **Stand van zaken (lokaal klaar, niet uitgerold):** `website/` (Nuxt statisch, NL, centrale teksten in `i18n/nl.ts`; home, schermafbeeldingen, hulp, privacyverklaring; Docker op 127.0.0.1:5175; Playwright-, linkcheck- en Lighthouse-controle gedaan) en het runbook + droogloop-script in `website/DEPLOY.md`. **Open voor de coach:** toestemming van de getoonde roeiers, contactadres, Play Store-URL, go-ahead voor de uitrol.

### Fase 7 — Nice-to-haves
- Echte detectie van het blad in en uit het water in beeld.
- Moment van druk zetten (buiging van de steel).

### Fase 8 — Play Store-release
Zie §6. **Stand van zaken (voorbereiding klaar, niets geupload):** pakket in `docs/play-store/` (store-teksten NL, contentrating-concept, Data safety-antwoorden en machtigingen, release-handleiding, checklist voor de coach, icoon 512, feature graphic, 6 telefoonschermafbeeldingen). In de app: `INTERNET` en `ACCESS_NETWORK_STATE` verwijderd, launcher-icoon (adaptief + monochroom), release-build met R8 en ondertekening via `keystore.properties`/omgevingsvariabelen, `android/scripts/make-upload-key.sh`, versionCode afgeleid van versionName, 16 KB-uitlijning gecontroleerd. **Open voor de coach:** developer-account, uploadsleutel maken, gesloten test (12 testers, 14 dagen bij een nieuw persoonlijk account), privacy-URL (site live), contactadres, toestemming mensen in de screenshots, release testen op de eigen telefoon. Zie `docs/play-store/checklist-coach.md`.

### Fase 9 — iOS-versie (App Store)
**Besluiten (december 2026):** de app komt ook in de Apple App Store. Gedeelde code via **Kotlin Multiplatform**: `:core` (de analysekern) wordt een KMP-module met targets `jvm` (voor de Android-app), `iosArm64` en `iosSimulatorArm64`; de golden-tests blijven de maatstaf voor "zelfde uitkomst". De schermen gaan later naar **Compose Multiplatform**, zodat Android en iOS één UI delen. Er is **geen Mac**: iOS bouwen en testen gaat via **GitHub Actions** (macOS-runners; de repo is openbaar, dus de minuten zijn gratis; toch paths-filter, timeouts en caching voor snelle runs). Apple Developer Program als **particulier** (€99 per jaar); inschrijven kan alleen via de Apple Developer-app op een iPhone/iPad/Mac, daarvoor en voor het testen (TestFlight) is er een eigen (oudere) iPhone. *Open:* de EU-handelaarsstatus (trader) bij een betaalde of commerciële app moet vóór publicatie worden bepaald; als "trader" worden naam en adres publiek getoond in de EU-store.

Deelstappen:
- **9a Kern naar KMP + CI** (gedaan): `:core` als KMP-module, productiecode in `commonMain` (geen `java.*`; vervangers in `PlatformFree.kt`), tests in `commonTest` (kotlin.test) en `jvmTest` (golden, JUnit 5), workflow `.github/workflows/core-ios.yml` (JVM-tests op Linux, iOS-compileren en `iosSimulatorArm64Test` op macOS). Lokaal in Docker draaien `:core:jvmTest` en `:core:linuxX64Test` (de gemeenschappelijke tests native, een extra `linuxX64`-target alleen ter controle); de iOS-kant is pas bewezen als de workflow groen is.
- **9a2 Golden-tests ook op iOS** (gedaan, zie PR): de golden-tests staan in `commonTest` (kotlin.test, kotlinx-io om van schijf te lezen) en draaien op de JVM, linuxX64 en de iOS-simulator met dezelfde tolerantie. Gradle-taak `prepareGoldenNative` pakt de `.gz`-bestanden uit naar `core/build/golden-native/`; de map gaat via `ROEI_GOLDEN_DIR` naar het testproces. Een afwijking op Native is een echte bevinding (geen tolerantie oprekken).
- **9b Gedeelde UI naar Compose Multiplatform:** schermen, navigatie, thema, viewmodels naar `commonMain`; Android-only onderdelen achter `expect/actual` of interfaces. Gedaan: 9b-1 tot en met 9b-5 (skelet, thema en Home/Help/Instellingen, alle teksten naar Compose Resources, rekenwerk naar `:core`, opslag en database naar `:storage` met Room KMP en Okio), zie `docs/fase-9b-plan.md`.
- **9c iOS-platformonderdelen:** camera en video opnemen (AVFoundation), afspelen (AVPlayer), pose-detectie (MediaPipeTasksVision voor iOS), Bluetooth voor PM5 en WaterRower (CoreBluetooth), gps (CoreLocation), database (Room KMP of SQLDelight), PDF-rapport en delen.
- **9d Ondertekenen en TestFlight via GitHub Actions** (gedaan, 9 december 2026): workflow `.github/workflows/ios-testflight.yml` ondertekent in de cloud met de App Store Connect API-sleutel (secrets, geen certificaten in git) en uploadt naar TestFlight; eerste build (0.8.0, build 3) door Apple verwerkt. Zie [`docs/ios/testflight.md`](docs/ios/testflight.md).
- **9e App Store-vermelding:** privacy manifest (`PrivacyInfo.xcprivacy`), `Info.plist`-teksten voor camera, locatie en Bluetooth, privacylabels, schermafbeeldingen, review-notities, indienen.

Plan voor 9b en verder, met inventaris van `:app`, bibliotheken en stappen: [`docs/fase-9b-plan.md`](docs/fase-9b-plan.md). Besluiten: XcodeGen voor het Xcode-project; de eerste iOS-versie komt zonder drone-modus en zonder video-export (ergometer blijft erin); haalbaarheidsproefjes (MediaPipe in Swift, skelet over AVPlayer) direct na 9b-1; tot het Apple-account er is testen we op de simulator in CI.

**Risico:** zonder Mac is debuggen alleen mogelijk via CI-logs en TestFlight op een echte iPhone (lange doorlooptijd per proef; geen simulator voor camera of Bluetooth). Kotlin/Native rekent in `kotlin.math` mogelijk in de laatste bit anders dan de JVM; de golden-tests draaien voorlopig alleen op de JVM, dus de iOS-uitkomst is nog niet bit-voor-bit bewezen.

---

## 5. Lokaal testen

| Wat | Hoe |
|---|---|
| **Web-lab** | Docker Compose op `127.0.0.1`, net als je andere projecten. Geautomatiseerde tests (Vitest) op de golden data |
| **Analysekern Android** | JVM-unittests (snel, zonder toestel) tegen dezelfde golden JSON-bestanden |
| **App op je telefoon** | Android Studio op **Windows** (niet in WSL: de emulator en USB werken daar slecht). Telefoon via USB of **draadloos debuggen** (Android 11+). Builds ook via de commandoregel met Gradle |
| **Emulator** | Alleen voor UI-werk en GPS-simulatie (gesimuleerde route). Camera en pose op een echt toestel testen |
| **Op het water** | Testversies via de **interne testtrack van Google Play**, zodat jij en andere coaches automatisch updates krijgen |

---

## 6. Play Store-release (stappen)

1. **Google Play-ontwikkelaarsaccount** (eenmalig ca. $25, identiteitsverificatie). Kies tussen een persoonlijk account en een organisatie-account. Een organisatie-account vereist een D-U-N-S-nummer, maar heeft geen verplichte testperiode.
2. **Nieuwe persoonlijke accounts** moeten eerst een **gesloten test met minimaal 12 testers gedurende 14 dagen** draaien voordat productie mag. Dat past mooi bij het testen met coaches van je vereniging.
3. App-ondertekening via **Play App Signing**, uploaden als **AAB**.
4. **Target-API** op het niveau dat Google op dat moment eist (nu Android 16 / API 36).
5. **Privacyverklaring** op roei-coach.nl, plus het **Data safety-formulier** (camera, locatie, waar video's blijven: lokaal op het toestel).
6. **Machtigingen** onderbouwen. Alleen voorgrondlocatie en geen achtergrondlocatie, dat voorkomt een zware beoordeling.
7. Store-vermelding: teksten in het Nederlands (en Engels?), schermafbeeldingen, feature graphic, contentrating.

*Het beleid van Google verandert regelmatig. We controleren deze punten opnieuw vlak voor de release.*

---

## 7. Risico's

| Risico | Impact | Maatregel |
|---|---|---|
| Pose-model herkent een zittende roeier in de boot slecht (riemen, reflecties, afstand) | Hoog | Fase 1 is precies hiervoor. Vroeg beslismoment, instructies voor de camerapositie |
| Overlap bij meermansboten | Hoog voor fase 5 | Aparte haalbaarheidstoets, alternatieve modellen, andere camerahoek |
| GPS meet de telefoon en niet de boot | Laag | De coach beweegt mee (boot of fiets), dus dit is een acceptabele benadering. Duidelijk labelen in de app |
| Bewegende en trillende camera (fiets, coachboot) | Middel | De analyse gebruikt hoeken en posities ten opzichte van het lichaam, dus de camerabeweging zelf stoort weinig. Advies: telefoon in een stuurhouder of klem. Testopnames vanaf de fiets meenemen |
| Accu en warmte bij live analyse | Middel | Lagere analyse-framerate (bijv. 15 fps) met interpolatie, getest in fase 3 |
| Detectie van blad in water en steelbuiging | Laag (nice-to-have) | Eerst benaderen via de handbeweging |

---

## 8. Open vragen

1. ~~Waar is de telefoon tijdens het filmen?~~ **Beantwoord:** in de coachboot of op de fiets langs de kant, in beide gevallen ongeveer even snel als de roeier. GPS is dus bruikbaar als benadering.
2. ~~Testopnames?~~ **Beantwoord:** beschikbaar of te regelen. Graag ook opnames vanaf de fiets.
3. ~~Web-lab eerst?~~ **Beantwoord:** ja.
4. ~~Taal?~~ **Beantwoord:** voorlopig alleen Nederlands, later tweetalig. Alle teksten staan daarom vanaf het begin centraal in één bestand, zodat vertalen later eenvoudig is.
5. ~~Verdienmodel?~~ **Beantwoord:** gratis. Geen betalingen, accounts of advertenties nodig.

**Kwaliteitspoort (vanaf v0.4.1):** elke wijziging in de analyse (rekenkern, kentallen, O-diagram, selectie, definities) moet de plausibiliteitstoets halen voordat ze bij de coach komt: `npm run plausibility` in `lab/` en `PlausibilityTest` in `:core` (zie docs/analyse-algoritmes.md 16.5), plus de app-test `ReportConsistencyTest`. Een FAIL betekent niet opleveren; een nieuwe WARN moet in het verslag worden uitgelegd.
