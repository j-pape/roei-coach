# App Privacy (App Store Connect) en privacy-manifest

**STATUS:** opgelost en met een harde CI-poort bewezen (zie "Bevinding: MediaPipe-logging en de oplossing"). Het antwoord "Data Not Collected" en de zin "de app maakt geen netwerkverbindingen" gelden zolang die poort groen is.

## Antwoord

App Store Connect > App-privacy > "Verzamel je of je partners gegevens van deze app?" > **Nee, we verzamelen geen gegevens van deze app** (label: "Gegevens niet verzameld"). Apple telt gegevens als "verzameld" zodra ze het toestel verlaten (ook naar derden zoals SDK's). Alles wat alleen op het toestel wordt verwerkt telt niet. Camera, microfoon, locatie, Bluetooth, Foto's (alleen toevoegen), video's en sessies blijven op het toestel; er is geen account, geen analyse-SDK, geen advertentie-SDK, geen tracking. Apples eigen gegevens (downloads, crashes bij "Deel met ontwikkelaars") vallen buiten het label.

## Hoe dit is vastgesteld (audit, december 2026)

Workflow `.github/workflows/ios-screenshots.yml` (stap "Privacy audit" en "Network check"; resultaat in het artefact `ios-store-screenshots/audit/`):

- **Eigen code:** geen `URLSession`, `Network`, Ktor, WebView, Firebase, analytics of crashrapportage in `iosApp/Sources` en de Kotlin-code (`:shared`, `:core`, `:storage`). Posemodellen zitten in de app (SHA-256-gecontroleerd opgehaald bij het bouwen); niets wordt tijdens gebruik gedownload.
- **Gebouwde app (Release, simulator):** `nm -u` van het hoofdbestand en de frameworks.

## Bevinding: MediaPipe-logging en de oplossing

- **Wat:** het statische MediaPipe-pakket `MediaPipeTaskGraphs_library.a` (1.2.3, onderdeel van `MediaPipeTasksVision` via Swift Package Manager) bevat een logclient (`mediapipe::tasks::core::logging::google_internal::HttpLoggingClient`, `UrlSessionHttpClient`, URL `https://play.googleapis.com/log`, bericht `MediaPipeLogExtension`). Daardoor stond `NSURLSession` in de ongedefinieerde symbolen van het hoofdbestand.
- **Bewezen dat het echt verkeer was** (CI, run 48996716951): tijdens een video-analyse had het proces `RoeiCoach` een open TCP-verbinding naar Google (`:443`) en werd `play.googleapis.com` opgevraagd. De inhoud is niet vastgesteld (versleuteld; velden niet gedocumenteerd). Op Android bereikt het niets (geen `INTERNET`-machtiging), op iOS bestaat zo'n slot niet. Ook de TestFlight-builds deden dit.
- **Schakelaar gezocht:** de code staat in de map `google_internal` en is niet in de open-source MediaPipe-repository te vinden (geen treffer op `HttpLoggingClient` of de URL). In de binaire pakketten van 1.2.3 en 1.4.0 (december 2026) zit de logclient er nog in (in 1.4.0 in `MediaPipeTasksCommon`); er is geen optie in `BaseOptions`/`PoseLandmarkerOptions` en geen herkenbare vlag of omgevingsvariabele. Upgraden lost het dus niet op (1.4.0 is bovendien een ander pakket).
- **Oplossing** (`iosApp/Sources/Network/NetworkBlock.swift`, geinstalleerd als eerste in `RoeiCoachApp.init`, dus voordat MediaPipe wordt gebruikt): een `URLProtocol` die elk `http(s)`- en `ws(s)`-verzoek direct laat mislukken (`notConnectedToInternet`), globaal geregistreerd (voor de gedeelde sessie) en ingespoten in elke `defaultSessionConfiguration` en `ephemeralSessionConfiguration` (method swizzling van die klassemethoden; de MediaPipe-client bouwt zijn sessie uit `ephemeralSessionConfiguration`). De app heeft zelf geen netwerkcode, dus ook niet-Google-verkeer wordt geblokkeerd. Bestand-, data- en Bluetooth-verkeer blijft ongemoeid. Er wordt geen verbinding of DNS-opvraag gemaakt: het verzoek faalt voor het netwerk.
- **Poort in CI** (`.github/workflows/ios-screenshots.yml`, `iosApp/scripts/network-gate.sh`): in een Release-simulatorbouw draait de poort drie scenario's (volledige video-analyse, live camera op de debugvideo, demo-ergometer), telkens met 40 s na-wachttijd voor een periodieke flush, en bewaakt ondertussen elke halve seconde de internetsockets van het proces `RoeiCoach` (`lsof`) en alle DNS-vragen op de machine (`tcpdump`). Faalt bij elke internetsocket van de app of bij een DNS-vraag naar een Google- of MediaPipe-naam. Met de oplossing: groen (run 49015060767; de app logde in de analyse en in live elk 1 geblokkeerd verzoek, geen sockets, geen DNS). Een zelftest draait in dezelfde run met `-nonetblock YES` (de app blokkeert dan niet) en moet falen: de poort zag toen twee TCP-verbindingen naar Google en de DNS-vraag, dus de poort is gevoelig (rood zonder de oplossing: dezelfde run 49015060767, stap "Network gate self-test").
- **Beperkingen:** (1) de poort ziet alleen wat tijdens die scenario's gebeurt; een periodieke flush na meer dan 40 s zou ontsnappen, maar het blokkeren zelf is onvoorwaardelijk. (2) De poort is er niet voor DNS-vragen via andere paden dan Google/MediaPipe-namen, omdat DNS op de runner niet per proces te zien is; daarom wordt ook het socketgebruik van het proces bewaakt. (3) De swizzle hangt van de implementatie van MediaPipe af (een sessie uit `ephemeralSessionConfiguration`); een andere constructie bij een nieuwe MediaPipe-versie valt in de poort op. Bump MediaPipe dus alleen met een groene poort.

## Privacy-manifest (`iosApp/PrivacyInfo.xcprivacy`)

`NSPrivacyTracking` = false, geen tracking-domeinen, `NSPrivacyCollectedDataTypes` leeg. Gedeclareerde API's, vastgesteld uit de symbolen van de gebouwde app:

| Categorie | Reden | Waarom |
|---|---|---|
| UserDefaults | `CA92.1` | `NSUserDefaults` in het hoofdbestand en in `Shared`: instellingen (`AppSettings`, live-voorkeuren), alleen door de app zelf gelezen en geschreven. |
| SystemBootTime | `35F9.1` | `mach_absolute_time`, `clock_gettime_nsec_np`, `CACurrentMediaTime`: tijdsverschillen meten binnen de app (klok van camerabeelden, ergometer-berichten, tijdmeting in MediaPipe en Kotlin/Native). Niet om het toestel te herkennen. |
| FileTimestamp | `C617.1` | `stat`, `fstat`, `lstat` op bestanden in de eigen app-container (sessies, opnames, database, modellen in de bundel; gebruikt door SQLite, Okio, Skia en MediaPipe). |
| DiskSpace | `E174.1` | `statfs`/`fstatfs` in `Shared` (bestandssysteem-informatie bij het schrijven van bestanden, bv. SQLite). Wordt niet getoond of voor iets anders gebruikt. Nieuw toegevoegd in 9e: de eerdere build had deze verklaring niet (Apple meldde niets, maar de symbolen staan er wel in). |

Niet gevonden en dus niet gedeclareerd: `systemUptime`, `volumeAvailableCapacity`, `NSFileCreationDate`/`NSFileModificationDate`, `activeInputModes`. De debug-startargumenten (`-screen`, `-demo`) lezen `UserDefaults` via de argumenten van het proces; dat valt onder dezelfde reden.

**Derde partijen:** `MediaPipeTasksCommon.framework` levert zijn eigen `PrivacyInfo.xcprivacy` (FileTimestamp `C617.1`, SystemBootTime `35F9.1`, geen verzamelde gegevens volgens Google; de logclient in de bibliotheek wordt in onze app geblokkeerd, zie hierboven). `MediaPipeTasksVision` heeft geen manifest en geen vereiste API-symbolen. De statisch gelinkte bibliotheek `MediaPipeTaskGraphs` heeft geen manifest; zijn gebruik van `stat`/`fstat`/`mach_absolute_time` is hierboven in dat van de app opgenomen. De Kotlin/Compose/Skiko-code zit in `Shared.framework` (eigen build, geen apart manifest; de verklaring staat in dat van de app). Skiko, Compose en Kotlin/Native staan niet op Apples lijst van SDK's die een manifest moeten leveren.

Bewijs dat dit genoeg was: de upload van 0.8.0 (build 3) kreeg geen ITMS-91053-melding.

## Overige privacy-onderdelen van de app

- Toestemmingsteksten (`Info.plist`): camera, microfoon, locatie tijdens gebruik, Bluetooth en Foto's toevoegen (`NSPhotoLibraryAddUsageDescription`), allemaal Nederlands en met reden. Geen Foto's-leestoestemming: `PHPicker` geeft alleen de gekozen video.
- Locatie alleen op de voorgrond; geen achtergrondmodi (`UIBackgroundModes` ontbreekt).
- Back-up: de database en live-opnames staan in `Application Support` en zijn dus onderdeel van de iOS-back-up van de gebruiker (Apple); alleen de gekopieerde galerijvideo's zijn uitgesloten. Dat is geen verzameling door ons.
