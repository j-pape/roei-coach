# App Privacy (App Store Connect) en privacy-manifest

**STATUS: niet invullen voordat de bevinding hieronder is opgelost of besloten.** De audit in CI heeft aangetoond dat de iOS-app wel een verbinding met Google opent (zie "Bevinding: MediaPipe-logging"). Dit document beschrijft de onderbouwing; het verwachte antwoord "Data Not Collected" klopt pas als dat is opgelost.

## Verwacht antwoord (na oplossing)

App Store Connect > App-privacy > "Verzamel je of je partners gegevens van deze app?" > **Nee, we verzamelen geen gegevens van deze app** (label: "Gegevens niet verzameld"). Apple telt gegevens als "verzameld" zodra ze het toestel verlaten (ook naar derden zoals SDK's). Alles wat alleen op het toestel wordt verwerkt telt niet. Camera, microfoon, locatie, Bluetooth, Foto's (alleen toevoegen), video's en sessies blijven op het toestel; er is geen account, geen analyse-SDK, geen advertentie-SDK, geen tracking. Apples eigen gegevens (downloads, crashes bij "Deel met ontwikkelaars") vallen buiten het label.

## Hoe dit is vastgesteld (audit, december 2026)

Workflow `.github/workflows/ios-screenshots.yml` (stap "Privacy audit" en "Network check"; resultaat in het artefact `ios-store-screenshots/audit/`):

- **Eigen code:** geen `URLSession`, `Network`, Ktor, WebView, Firebase, analytics of crashrapportage in `iosApp/Sources` en de Kotlin-code (`:shared`, `:core`, `:storage`). Posemodellen zitten in de app (SHA-256-gecontroleerd opgehaald bij het bouwen); niets wordt tijdens gebruik gedownload.
- **Gebouwde app (Release, simulator):** `nm -u` van het hoofdbestand en de frameworks.

## Bevinding: MediaPipe-logging (opgelost? nee)

- Het statische MediaPipe-pakket `MediaPipeTaskGraphs_library.a` (versie 1.2.3, hoort bij `MediaPipeTasksVision` via Swift Package Manager) bevat een logclient (`mediapipe::tasks::core::logging::google_internal::HttpLoggingClient`, `UrlSessionHttpClient`, URL `https://play.googleapis.com/log`, bericht `MediaPipeLogExtension`). Daardoor staat `NSURLSession` in de ongedefinieerde symbolen van het hoofdbestand van de app.
- **Runtime bewezen:** tijdens de CI-run die een video analyseert (het posemodel wordt gemaakt en gebruikt) had het proces `RoeiCoach` een open TCP-verbinding naar `172.217.115.4:443` (Google) en werd `play.googleapis.com` opgevraagd (`audit/sockets-sample.txt`, `audit/dns.txt`). Wat er precies wordt verstuurd is niet vastgesteld (het is versleuteld; de protobuf-velden van `MediaPipeLogExtension` zijn niet gedocumenteerd). Verwacht: gebruiksstatistieken van de MediaPipe Tasks (taaktype, model, prestaties), geen beelden.
- Op Android bereikt deze logging niets: de app heeft daar geen `INTERNET`-machtiging. Op iOS bestaat zo'n slot niet.
- Gevolgen: (1) de teksten "nergens heen gestuurd" en "geen netwerkverbinding" in beschrijving, privacypagina en review-notities zijn dan onjuist; (2) het App Privacy-antwoord "Data Not Collected" is dan onjuist (Apple verlangt ook opgave van gegevens die een SDK van een derde verzamelt: waarschijnlijk "Diagnostiek > Prestatiegegevens" en "Gebruiksgegevens > Productinteractie", niet gekoppeld aan identiteit, niet voor tracking); (3) de privacypagina vermeldt "geen analysediensten".
- **Opties (productbeslissing voor de eigenaar):**
  1. Het verkeer onderdrukken, zodat het label "Gegevens niet verzameld" waar blijft. Denkbaar: in de Swift-brug `NSURLSession` voor `play.googleapis.com` blokkeren (bijvoorbeeld via method swizzling van `NSURLSession`-aanmaak met een `NSURLProtocol` dat dit domein weigert), en dan in CI bewijzen met dezelfde netwerkcontrole dat er geen verbinding meer is. Of MediaPipe zonder de logclient bouwen (zwaar). Of kijken of een nieuwere MediaPipe-versie een uit-schakelaar heeft.
  2. Het eerlijk opgeven: App Privacy invullen met de gegevenstypen hierboven, de privacypagina en de beschrijving aanpassen (Google MediaPipe-statistieken). Dat past slecht bij de belofte "alles blijft op je toestel".

## Privacy-manifest (`iosApp/PrivacyInfo.xcprivacy`)

`NSPrivacyTracking` = false, geen tracking-domeinen, `NSPrivacyCollectedDataTypes` leeg (dit moet bij optie 2 worden aangepast). Gedeclareerde API's, vastgesteld uit de symbolen van de gebouwde app:

| Categorie | Reden | Waarom |
|---|---|---|
| UserDefaults | `CA92.1` | `NSUserDefaults` in het hoofdbestand en in `Shared`: instellingen (`AppSettings`, live-voorkeuren), alleen door de app zelf gelezen en geschreven. |
| SystemBootTime | `35F9.1` | `mach_absolute_time`, `clock_gettime_nsec_np`, `CACurrentMediaTime`: tijdsverschillen meten binnen de app (klok van camerabeelden, ergometer-berichten, tijdmeting in MediaPipe en Kotlin/Native). Niet om het toestel te herkennen. |
| FileTimestamp | `C617.1` | `stat`, `fstat`, `lstat` op bestanden in de eigen app-container (sessies, opnames, database, modellen in de bundel; gebruikt door SQLite, Okio, Skia en MediaPipe). |
| DiskSpace | `E174.1` | `statfs`/`fstatfs` in `Shared` (bestandssysteem-informatie bij het schrijven van bestanden, bv. SQLite). Wordt niet getoond of voor iets anders gebruikt. Nieuw toegevoegd in 9e: de eerdere build had deze verklaring niet (Apple meldde niets, maar de symbolen staan er wel in). |

Niet gevonden en dus niet gedeclareerd: `systemUptime`, `volumeAvailableCapacity`, `NSFileCreationDate`/`NSFileModificationDate`, `activeInputModes`. De debug-startargumenten (`-screen`, `-demo`) lezen `UserDefaults` via de argumenten van het proces; dat valt onder dezelfde reden.

**Derde partijen:** `MediaPipeTasksCommon.framework` levert zijn eigen `PrivacyInfo.xcprivacy` (FileTimestamp `C617.1`, SystemBootTime `35F9.1`, geen verzamelde gegevens: dat zegt het manifest van Google, ondanks de logclient hierboven). `MediaPipeTasksVision` heeft geen manifest en geen vereiste API-symbolen. De statisch gelinkte bibliotheek `MediaPipeTaskGraphs` heeft geen manifest; zijn gebruik van `stat`/`fstat`/`mach_absolute_time` is hierboven in dat van de app opgenomen. De Kotlin/Compose/Skiko-code zit in `Shared.framework` (eigen build, geen apart manifest; de verklaring staat in dat van de app). Skiko, Compose en Kotlin/Native staan niet op Apples lijst van SDK's die een manifest moeten leveren.

Bewijs dat dit genoeg was: de upload van 0.8.0 (build 3) kreeg geen ITMS-91053-melding.

## Overige privacy-onderdelen van de app

- Toestemmingsteksten (`Info.plist`): camera, microfoon, locatie tijdens gebruik, Bluetooth (en straks Foto's toevoegen uit de PR `ios/recording-to-photos`), allemaal Nederlands en met reden. Geen Foto's-leestoestemming: `PHPicker` geeft alleen de gekozen video.
- Locatie alleen op de voorgrond; geen achtergrondmodi (`UIBackgroundModes` ontbreekt).
- Back-up: de database en live-opnames staan in `Application Support` en zijn dus onderdeel van de iOS-back-up van de gebruiker (Apple); alleen de gekopieerde galerijvideo's zijn uitgesloten. Dat is geen verzameling door ons.
