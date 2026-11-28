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

## 4. Fases

Elke fase eindigt met iets wat jij kunt testen.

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

### Fase 2 — Android-basis + stand 2 (opname analyseren)
- Kotlin-project, MediaPipe op het toestel, de analysekern overgezet en getest tegen de golden data uit fase 1.
- Video uit de galerij kiezen → analyseren → afspelen met skelet-overlay en SPM.
- **Klaar als:** dezelfde video geeft op de telefoon dezelfde resultaten als in het lab.

### Fase 3 — Stand 1 (live)
- CameraX live met overlay, live SPM, GPS-snelheid en split, opnameknop (de opname wordt bewaard met de meetdata erbij).
- Prestatiedoel: soepele overlay op een middenklasse-toestel, accu- en warmtegedrag getest bij een sessie van 30–60 minuten.
- **Klaar als:** je het op het water kunt gebruiken tijdens een training.

### Fase 4 — Stand 3 (analyse)
- Sessie-overzicht, grafieken per haal: segmenthoeken in de tijd, de volgorde benen → rug → armen, catch/finish-markers, verloop van tempo en snelheid, halen vergelijken (gemiddeld vs. een individuele haal).
- **Klaar als:** jij als coach er een bruikbaar nagesprek mee kunt voeren.

### Fase 5 — Meermansboten
- Meerdere roeiers herkennen en per zitplaats volgen, synchronisatie tussen roeiers (catch- en finish-timing).
- Begint met een haalbaarheidstoets op je 2x- en 4x-opnames. Afhankelijk van het resultaat: een ander model of een andere camerapositie (schuin van voren of achteren).

### Fase 5b — Drone-modus (bovenaanzicht)
Dronebeelden van bovenaf vragen een andere analyse dan zijaanzicht. Poseherkenning werkt van bovenaf slecht, maar het bovenaanzicht laat dingen zien die van opzij niet te zien zijn:
- **Riemhoeken:** de catch- en finishhoek per riem en de lengte van de haal (boog).
- **Synchronisatie in ploegen:** alle bladen zijn tegelijk zichtbaar, zonder overlap. Dit vult de beperking van fase 5 aan, waar roeiers elkaar van opzij overlappen.
- **Blad in en uit het water** per riem, vaak beter zichtbaar dan van opzij.
- **Koersvastheid en stuurbewegingen** van de boot.

Aanpak: detectie van boot en riemen (lijndetectie of een eigen getraind model) in plaats van poseherkenning. De video's komen binnen via de galerij (stand 2), dus er is geen aparte live-modus nodig. Elke opname krijgt vanaf het begin een kijkhoek (`zijaanzicht` / `bovenaanzicht`) mee in de data, zodat dit later naadloos aansluit.
**Haalbaarheid:** eerst testen op een paar dronevideo's (verschillende hoogtes, recht boven de boot of schuin).

### Fase 6 — Website roei-coach.nl *(kan parallel, vanaf fase 2)*
- Promotiepagina, schermafbeeldingen en demo, privacyverklaring, link naar de Play Store.
- Uitrol naar de VPS met dezelfde runbook-aanpak als jospape.

### Fase 7 — Nice-to-haves
- Echte detectie van het blad in en uit het water in beeld.
- Moment van druk zetten (buiging van de steel).

### Fase 8 — Play Store-release
Zie §6.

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
