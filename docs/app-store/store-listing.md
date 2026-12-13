# App Store-vermelding (Nederlands, iPhone)


Concept voor App Store Connect, voor iOS-versie 1.0.1 (de eerste publieke versie; 1.0.0 is alleen als TestFlight-build gebruikt). Gebaseerd op `docs/play-store/store-listing.md`, aangepast aan wat iOS v1 kan: geen drone, geen video-export. Lengtes gecontroleerd met `wc -m` (tekens, niet bytes). Apple wijzigt velden en limieten regelmatig: de limieten hieronder zijn die van App Store Connect in december 2026 (zie ook `checklist.md`).

## Naam en teksten (pagina "App-informatie" en de versiepagina)

| Veld | Waarde | Limiet |
|---|---|---|
| Naam | **Roei-coach** (10 tekens) | 30 |
| Ondertitel | **Roeitechniek met je camera** (26 tekens) | 30 |
| Promotietekst | zie hieronder (161 tekens; mag je zonder nieuwe versie wijzigen) | 170 |
| Trefwoorden | zie hieronder (kommagescheiden, zonder spaties) | 100 |
| Primaire taal | Nederlands | |
| Ondersteunings-URL | https://roei-coach.nl/hulp/ | verplicht |
| Marketing-URL | https://roei-coach.nl | optioneel |
| Privacybeleid-URL | https://roei-coach.nl/privacy/ (zie `privacy-tekst-ios.md`: de tekst moet eerst voor iOS zijn aangevuld) | verplicht |
| Copyright | `2026 Jos Pape` (Apple zet het jaartal en de naam; geen `(c)` nodig) | |
| Versie | 1.0.1 (moet exact gelijk zijn aan de versie van de gekozen build; die komt uit `versionName` van Android) | |

**Naam:** "Roei-coach" is de naam in `Info.plist` en op Android. Of de naam in de App Store nog vrij is, blijkt pas bij het invullen (de app-record bestaat al, dus de naam is bij het aanmaken geclaimd).

## Promotietekst (max. 170)

```
Gratis hulpmiddel voor roeicoaches: zie het skelet van je roeier, de slagfrequentie en de haalopbouw. Alles blijft op je iPhone: geen account, geen advertenties.
```

## Trefwoorden (max. 100, kommagescheiden, zonder spaties)

Naam en ondertitel worden door Apple al doorzocht; herhaal die woorden niet. Meervoud en enkelvoud hoeven niet allebei.

```
roeien,roeicoach,ergometer,concept2,waterrower,pm5,slagfrequentie,skelet,videoanalyse,split,ploeg
```

## Wat is er nieuw (versietekst, max. 4000)

```
Eerste versie van Roei-coach voor iPhone: video analyseren, live camera met skelet en slagfrequentie, gps-split en een Concept2- of WaterRower-ergometer koppelen.
```

## Beschrijving (max. 4000)

```
Roei-coach is een gratis hulpmiddel voor roeicoaches. Je ziet met de camera van je iPhone het skelet van de roeier, de app telt de slagfrequentie en laat zien of de haal goed wordt opgebouwd: eerst benen, dan rug, dan armen. Op een roei-ergometer leg je de gegevens van de ergometer naast de video.

Alles gebeurt op je eigen toestel. Geen account, geen advertenties, geen tracking en geen internetverbinding nodig.

LIVE
• Camera met skelet over de roeier
• Slagfrequentie (SPM) per haal
• Snelheid en splittijd per 500 m via gps (alleen terwijl de app open is)
• Volgkader: het beeld blijft op de roeier, ook als de boot door beeld vaart
• Opnemen van de sessie als video, met een begeleidend bestand met de analysegegevens

OPNAME ANALYSEREN
• Kies een video uit je bibliotheek, tik op de roeier en laat de app de hele video analyseren
• Optioneel: wijs het voetenbord aan voor een nauwkeuriger bootreferentie
• Speler met skelet, hand- en rugspoor en de krachtbron (benen, rug, armen) onder de video
• Ook voor ploegen: kies je plaats in de boot, ook bij boordroeien (per kant van de riem vergeleken)

ERGOMETER
• Film de roeier op een Concept2 PM5 of een WaterRower en lees de gegevens van de ergometer mee via Bluetooth
• Handen vrij: de app kiest de roeier, begint bij de eerste haal en stopt vanzelf
• Krachtcurve (PM5), vermogen, split en tempo naast de video, met een bevindingenkaart (bijvoorbeeld een late piek of een deuk in de curve) en stilstaande beelden in het PDF-rapport
• Demo-ergometers om de functie uit te proberen zonder apparaat

ANALYSE
• Bewaarde sessies met tempo, O-diagram, bewegingsvolgorde en kentallen per haal
• Benen, rug en armen: aandeel per haal, tot de benen gestrekt zijn
• Vergelijk halen en sessies
• Maak een PDF-rapport en deel het met je roeier of je vereniging

PRIVACY
• Het skelet wordt herkend door MediaPipe Pose Landmarker van Google (open source). Het model zit in de app en draait volledig op je toestel.
• Roei-coach stuurt zelf niets naar ons of naar anderen en gebruikt geen netwerkverbinding. Iets verlaat je toestel alleen als jij zelf op Delen tikt.
• Locatie alleen terwijl de app open is, nooit op de achtergrond.
• Bluetooth alleen om een ergometer te koppelen die jij kiest; de gegevens blijven op je toestel.

LET OP
De cijfers komen uit beeld van een gewone telefooncamera. Hoeken, snelheden en tempo zijn een schatting en geen meting met een referentie-instrument. Gebruik ze als hulpmiddel bij je eigen oordeel als coach. Het beste resultaat geeft een zijaanzicht, loodrecht op de vaarrichting, met de iPhone stabiel in een klem of houder. Je filmt mogelijk andere mensen: vraag toestemming (bij minderjarigen aan ouders) voordat je opnames buiten de club deelt.

Roei-coach is niet verbonden aan Concept2 of WaterRower; de namen worden alleen gebruikt om aan te geven met welke ergometers de app samenwerkt.

Roei-coach wordt gemaakt door een roeicoach en is gratis. Meer informatie en de privacyverklaring: roei-coach.nl
```

Verschillen met de Play Store-tekst: "galerij" is "bibliotheek"; "Opname analyseren" heet zo op het beginscherm; "Volgcamera" is "Volgkader"; de zin dat de app geen netwerktoegang vraagt is weggelaten (op iOS bestaat zo'n machtiging niet; de tekst zegt nu dat de app zelf geen netwerkverbinding gebruikt, wat klopt: zie `app-privacy.md`); er staan geen drone en geen video-export in.

## Categorie

- **Primair: Sport.** **Secundair: Gezondheid en fitness** (optioneel; laat leeg als je liever geen gezondheidsclaim wekt: de app geeft geen medisch of gezondheidsadvies, alleen techniekanalyse).
- Prijs: **gratis** (prijsniveau 0). Geen aankopen in de app, geen abonnementen, geen advertenties.
- Beschikbaarheid: alle landen en regio's is prima (de tekst is Nederlands); wil je beperken, kies dan Nederland en Belgie. Zie `checklist.md` voor de EU-handelaarsverklaring.
- Apparaten: **alleen iPhone** (zie het besluit in `docs/fase-9b-plan.md`, "Uitkomst stap 9e"): de app is niet voor iPad gebouwd, dus geen iPad-schermafbeeldingen nodig. Zet onder "Beschikbaarheid" uit: "Maak deze app beschikbaar op Apple Silicon Mac" en "Maak deze app beschikbaar op Apple Vision Pro" (de app is op die apparaten niet getest en heeft een achtercamera, GPS en Bluetooth nodig).

## Leeftijdsclassificatie (vragenlijst in App Store Connect)

Verwachte uitkomst: **4+** (laagste klasse). Apple heeft de vragenlijst in 2025 vernieuwd; de vragen hieronder zijn de onderwerpen daarvan. Vul zelf de vragenlijst in zoals hij op het scherm staat; antwoord op alles wat hier staat "Nee" met "Geen".

| Onderwerp | Antwoord |
|---|---|
| Cartoon- of fantasiegeweld, realistisch geweld, langdurig of sadistisch geweld | Geen |
| Seksuele of naaktheidsinhoud, seksuele thema's | Geen |
| Grof taalgebruik of humor | Geen |
| Horror- of angstthema's | Geen |
| Alcohol, tabak, drugs (verwijzingen of gebruik) | Geen |
| Gokken en simulatiegokken, loot boxes | Geen |
| Wedstrijden met prijzen of echt geld | Geen |
| Medische of behandelinformatie | Geen (geen diagnose of gezondheidsadvies) |
| Gezondheids- of welzijnsonderwerpen | Nee (techniekanalyse van een sport, geen gezondheidsclaims) |
| Volwassen/gevoelige thema's | Geen |
| Onbeperkte toegang tot het web (browser, webweergave) | Nee |
| Door gebruikers gemaakte inhoud die met anderen wordt gedeeld in de app | Nee (alleen het systeemdeelmenu na een tik op Delen) |
| Berichten of chat tussen gebruikers, ontmoeten van onbekenden | Nee |
| Advertenties | Nee |
| Ouderlijk toezicht of leeftijdscontrole in de app | Nee |

Hoger dan 4+ komt niet voor: er is geen enkele reden om de leeftijd te verhogen. De doelgroep is coaches (volwassenen); dat is geen App Store-veld (anders dan de Play Store "Doelgroep"). Kies bij de vraag of de app voor kinderen is (Kids-categorie): **niet** in de Kids-categorie.

## Overige velden

- **Inhoudsrechten** (Content Rights): "Bevat, toont of verleent de app toegang tot inhoud van derden?" Antwoord **Nee**. MediaPipe is een softwarebibliotheek (Apache 2.0), geen inhoud; de gebruiker toont alleen zijn eigen video's.
- **Exportconformiteit:** de build zet `ITSAppUsesNonExemptEncryption = NO`; de vraag verschijnt dan niet meer bij elke build. Zie `checklist.md`.
- **Gezondheidsapp / medisch hulpmiddel (nieuwe EU/Apple-vragen):** nee.
- **Regelgevers:** de app valt niet onder financiele of overheidsdiensten.
- **Schermafbeeldingen:** zie `checklist.md` (artefact `ios-store-screenshots`, map `6.9-inch-captioned/`: zes beelden van 1320 x 2868 met een Nederlandse kop, brand-achtergrond en getekend telefoonkader; zonder kop staan ze in `6.9-inch/`). De koppen staan in `iosApp/scripts/compose-store-captions.py` en zeggen niets dat de beschrijving niet ook zegt: kop 6 ("Alles blijft op je iPhone", "Geen account, geen advertenties, geen internet nodig") volgt `app-privacy.md` (Gegevens niet verzameld, geen netwerkverbinding; de netwerkpoort in CI bewaakt dat), kop 4 noemt alleen de ergometers die de beschrijving noemt.
- **Header en zoekresultaten (optioneel, alleen zichtbaar op iOS 27 en nieuwer):** de map `creative/` in het artefact `ios-store-screenshots` bevat `header-3840x1646.png` en `search-3840x2560.png` (PNG, RGB, zonder transparantie; gemaakt door `iosApp/scripts/compose-creative-assets.py`, tekst en beeld staan binnen het door Apple aangegeven veilige gebied). Upload: App Store Connect > de app > de versie > **Product Page Information** > tab **Header and Search Results** > **Header** en **Search Results**. Controleer het resultaat met **Preview** op iPhone (staand). Zonder deze beelden toont de App Store gewoon de gewone productpagina; er is niets verplicht. De map bevat ook `header-debug.png` en `search-debug.png` met het veilige gebied rood omlijnd; die zijn alleen om te controleren en worden niet geupload.
- **App-voorbeeldvideo:** niet nodig.
