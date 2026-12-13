# Checklist: Roei-coach indienen in de App Store (alleen de eigenaar kan dit)

Je hebt alleen een browser en een iPhone nodig. Alles gebeurt op https://appstoreconnect.apple.com. De build staat er al (TestFlight); de teksten staan in dit mapje. Schermnamen in App Store Connect kunnen iets afwijken: Apple past de site regelmatig aan (controleer dit lijstje vlak voor het indienen).

Bestanden in deze map: `store-listing.md` (alle teksten), `app-privacy.md` (privacyvragen), `review-notes.md` (notitie voor de beoordelaar), `privacy-tekst-ios.md` (aanvulling voor de website).

## 0. Voorbereiding (voor je begint)

De netwerkpoort in CI (`ios-screenshots`, stap "Network gate") bewaakt dat de app geen verbinding maakt; de belofte "alles blijft op je toestel" en het antwoord "Gegevens niet verzameld" gelden zolang die groen is. Controleer vlak voor het indienen dat de laatste run van `ios-screenshots` op `main` groen is.

1. **Privacypagina aanvullen.** Laat de tekst uit `privacy-tekst-ios.md` op https://roei-coach.nl/privacy/ zetten en controleer dat de site live is. Apple eist de URL bij het indienen en controleert dat hij werkt en over de app gaat.
2. **Hulppagina:** controleer dat https://roei-coach.nl/hulp/ opent (ondersteunings-URL).
3. **Nieuwe build:** zorg dat de TestFlight-build die je indient na de samenvoeging van PR #29 (opslaan van opnames in Foto's, toestemming "alleen toevoegen") en PR #28 is gemaakt; de beoordelaar ziet anders andere toestemmingsvragen dan in `review-notes.md`.
4. **Test de app op je iPhone** via TestFlight met de testlijsten in `docs/fase-9b-plan.md` (Uitkomst 9c-1 tot en met 9c-6): vooral Live met echte camera, GPS en een echte PM5 of WaterRower. Dien niet in voordat Live en de ergometer op een echt toestel zijn geprobeerd; Apple probeert ze ook.
5. **Schermafbeeldingen ophalen:** GitHub > Actions > workflow **ios-screenshots** > **Run workflow** (tak `main`; na het samenvoegen van deze PR). Download na ca. 30 minuten het artefact **ios-store-screenshots** (zip). Daarin staat `6.9-inch-captioned/` (**dit is de map om te uploaden**: dezelfde zes schermen, elk met een Nederlandse kop, een blauwe huisstijlachtergrond en een getekend telefoonkader), `6.9-inch/` met dezelfde zes zonder kop (`01-speler` tot en met `06-start`), en `candidates/` met alle andere opnames (andere scrollposities en schermen) als je een ander beeld wilt. Elk bestand is 1320 x 2868, JPEG zonder transparantie. De beelden tonen een getekende roeier (illustratie, geen echt persoon) met door de app berekende waarden. Zie "Bekende beperkingen" onderaan.

## 1. Build kiezen

1. **Versienummer instellen (1.0.1).** App Store Connect (Engelse interface) > **Apps** > Roei-coach > links onder "Distribution" > **iOS App** > de versie die Apple zelf heeft aangemaakt: **"1.0 Prepare for Submission"**. Scroll op die versiepagina omlaag naar de sectie **General App Information**, veld **Version**: wijzig **1.0** in **1.0.1** (typ precies dit, met alle drie de cijfers) en klik rechtsboven op **Save**. Het versienummer van de gekozen build moet hiermee gelijk zijn: dat is `CFBundleShortVersionString`, afkomstig uit `versionName` in `android/app/build.gradle.kts`. Een 1.0.0-build past er dus niet bij. Staat er nog geen build 1.0.1 op TestFlight, start dan op main de workflow `ios-testflight` (zie `docs/ios/testflight.md`) en wacht tot Apple de build heeft verwerkt; de eerdere 1.0.0-build is niet bruikbaar (die toont de demo-ergometers nog standaard).
2. Scroll op dezelfde versiepagina naar **Build** > **Add Build** > kies de recentste build met versie **1.0.1** (status "Ready to Submit"; wacht tot Apple hem heeft verwerkt, 5 tot 30 minuten na de upload). Test die 1.0.1-build eerst in TestFlight.
3. **Exportconformiteit:** de build zet `ITSAppUsesNonExemptEncryption = NO`, dus Apple vraagt niets meer. Verschijnt er toch een vraag: "Gebruikt de app encryptie?" > Ja, maar alleen standaard (HTTPS/Apple-systeembibliotheken) > "vrijgesteld"; de app gebruikt geen eigen encryptie. (Er is zelfs geen netwerkgebruik.)

## 2. Versiepagina (links: "1.0 Prepare for Submission", na het wijzigen van de versie "1.0.1 Prepare for Submission")

1. **Schermafbeeldingen:** App Store Connect > de app > links de versie 1.0.0 > sectie **App-previews en schermafbeeldingen** > groep **6,9-inch scherm** voor iPhone. Staan daar al de platte beelden (zonder kop) van een eerdere upload, verwijder die dan eerst (kruisje bij elk beeld) en sleep de zes JPEG's uit `6.9-inch-captioned/` erin (volgorde zoals de bestandsnamen `01`..`06`; de volgorde is te wijzigen door te slepen). Als Apple vraagt om 6,5-inch: die wordt automatisch van de 6,9-inch afgeleid, upload niets extra's. iPad: niet nodig (de app is iPhone-only).
2. **Promotietekst:** plak uit `store-listing.md` (161 tekens).
3. **Beschrijving:** plak het blok uit `store-listing.md`.
4. **Trefwoorden:** plak de regel uit `store-listing.md` (97 tekens).
5. **Ondersteunings-URL:** `https://roei-coach.nl/hulp/`. **Marketing-URL:** `https://roei-coach.nl`.
6. **Wat is er nieuw:** plak uit `store-listing.md`.
7. **Copyright:** `2026 Jos Pape`.
8. **Inloggegevens voor review:** "Inloggen vereist" **uit**. Vul **Contactgegevens** in (naam, telefoon, e-mail) en plak bij **Notities** het Engelse blok uit `review-notes.md`.
9. **Versievrijgave:** kies "Handmatig deze versie vrijgeven" als je het moment zelf wilt bepalen, of "Automatisch na goedkeuring".

## 3. App-informatie (links, onder "Algemeen")

1. **Naam** "Roei-coach", **Ondertitel** "Roeitechniek met je camera" (uit `store-listing.md`).
2. **Categorie:** primair **Sport**, secundair **Gezondheid en fitness** (of leeg laten).
3. **Inhoudsrechten:** "Bevat de app inhoud van derden?" > **Nee** (zie `store-listing.md`).
4. **Leeftijdsclassificatie:** **Bewerk** > beantwoord de vragenlijst met de antwoorden uit `store-listing.md`; verwacht **4+**.
5. **Privacybeleid-URL:** `https://roei-coach.nl/privacy/`.

## 4. App-privacy (links, onder "Beleid"/"Apps privacy")

1. **Privacybeleid-URL** (zelfde als hierboven).
2. **Privacypraktijken van de app:** Aan de slag > "Verzamel je of je partners gegevens van deze app?" > **Nee, we verzamelen geen gegevens van deze app** > **Opslaan** > **Publiceren**. Het label wordt dan "Gegevens niet verzameld". De onderbouwing staat in `app-privacy.md`.

## 5. Prijs en beschikbaarheid

1. **Prijs:** Gratis (prijsniveau 0).
2. **Beschikbaarheid:** landen naar keuze (alle landen kan). Zet uit: beschikbaarheid op **Apple Silicon Mac** en op **Apple Vision Pro** (de app is iPhone-only en daar niet getest).
3. **Handelaarsstatus EU (DSA):** App Store Connect vraagt of je "handelaar" bent (verplicht om in de EU te verspreiden). Een gratis hobby-app zonder inkomsten is meestal **geen handelaar**; dan kun je alleen in de EU verspreiden zonder je adres te publiceren. Ben je wel handelaar (je biedt de app aan in het kader van een beroep of bedrijf), dan toont Apple je adres, telefoonnummer en e-mail in de Store. Dit is jouw beslissing; zie de officiele uitleg van Apple onder "Accounts" > "Handelaarsstatus beheren".
4. **Belastingen en bankzaken:** niet nodig voor een gratis app (de "Betaalde apps"-overeenkomst is alleen voor betaalde apps).

## 6. Indienen

1. Controleer bovenaan de versiepagina dat er geen rode waarschuwingen staan.
2. **Voeg toe voor beoordeling** > **Dien in voor beoordeling**. De beoordeling duurt meestal 1 tot 2 dagen.
3. Wijst Apple af, dan staat de reden in "Beoordelingsberichten" en per e-mail. Meest voorkomend voor deze app: de beoordelaar kan Live niet beproeven (zie `review-notes.md`), of een tekst/privacy-URL klopt niet. Antwoord in de "Resolution Center" en dien opnieuw in; een nieuwe build is meestal niet nodig.

## De zes schermafbeeldingen (wat ze tonen)

Koppen in de map `6.9-inch-captioned/` (kop / regel eronder; ze komen uit `iosApp/scripts/compose-store-captions.py` en zijn afgestemd op `store-listing.md` en `app-privacy.md`):

1. Zie hoe de haal wordt opgebouwd / Benen, rug en armen per haal, uit je eigen video
2. Elke haal in één diagram / Het O-diagram laat zien wie wanneer werk doet
3. Ook voor ploegen / Vergelijk de timing van alle roeiers in de boot
4. Krachtcurve naast de video / Concept2 PM5 en WaterRower via Bluetooth
5. Alle kerngetallen op een rij / Tempo, stuwtijd, haallengte en meer
6. Alles blijft op je iPhone / Geen account, geen advertenties, geen internet nodig

Wat het app-scherm zelf toont:


1. `01-speler`: de speler op een getekende roeier met het skelet dat de app berekent, het tempo (SPM), de tijdlijn met haalmarkeringen en de grafiek "Krachtbron" (benen, rug, armen) met het verloop van de haal.
2. `02-o-diagram`: het O-diagram (snelheid van handvat, benen, rug en armen over de haal) met de tempo-grafiek erboven.
3. `03-ploeg`: de ploeganalyse van een 2x met beide skeletten en de tijdlijn per haal ten opzichte van de slag.
4. `04-krachtcurve`: de ergometerkaart met de gemiddelde krachtcurve (PM5-demo) en de bevindingen (late piek, deuk).
5. `05-kerngetallen`: de kerngetallen (tempo, stuwtijd, recover, haallengte, aandeel benen/rug/armen) en de conclusies.
6. `06-start`: het beginscherm met de vier standen (Live, Opname analyseren, Ergometer, Analyse).

## Bekende beperkingen van de schermafbeeldingen (lees dit)

- Er staat bewust geen echt persoon in de beelden (geen foto's of video's van echte mensen in de repository). De roeier is een getekende illustratie (`iosApp/scripts/render-demo-rower.py`); de invoer van de analyse is synthetisch (een bewegende figuur), de waarden en grafieken zijn wat de app daaruit berekent. Dat is eerlijk (zo ziet de app er uit met zulke invoer) maar het zijn geen metingen van een echte roeier. Noem dat niet anders in de beschrijving.
- De sessienamen ("Techniek 24 spm" enzovoort) en de ergometer ("Demo PM5") komen uit demodata; de demo-ergometer is een gesimuleerde PM5.
- De Live-stand staat er niet bij: in de simulator is er geen camera en een getekende roeier wordt door het posemodel niet betrouwbaar herkend. Wil je Live tonen, maak dan zelf een schermafbeelding op je iPhone (alleen met toestemming van de roeier; geen herkenbare minderjarigen).
- In het O-diagram staan bij "Inpik" en "Uitpik" kleine vierkantjes (een ontbrekend symbool in het lettertype van de iOS-weergave van de kaart). Dat is een bekende kleinigheid; kies zo nodig `03`, `04` of `05` eerst.
- Apple eist dat schermafbeeldingen de app tonen zoals hij werkt (richtlijn 2.3): gebruik geen bewerkte beelden die functies tonen die er niet zijn. Andere iPhones maken andere afmetingen; 6,9 inch is 1320 x 2868 (6,5 inch 1242 x 2688 of 1284 x 2778 wordt ook geaccepteerd).

## Na goedkeuring

- Controleer de pagina in de App Store op je iPhone (zoek "Roei-coach").
- Zet de link in `README.md` en op de website (buiten dit plan).
- Volgende updates: `ios-testflight` draaien, in App Store Connect een nieuwe versie maken, build kiezen, indienen.
