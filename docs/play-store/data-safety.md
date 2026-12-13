# Data safety-formulier en machtigingen

Afgeleid uit de code (laatst gecontroleerd voor versie 1.0.1, release-build; sinds 0.7.0 is Bluetooth toegevoegd voor de Ergometer-stand, zie hieronder).

**Gecontroleerd voor 1.0.1 op 2026-12-13:** de code staat sinds 1.0.0 deels in `:core`, `:storage` en `:shared`; daarom opnieuw gecontroleerd. Geen netwerkcode in `app/`, `core/`, `storage/` en `shared/` (alleen de Gradle-taak die bij het bouwen de modellen ophaalt, niet in de app); afhankelijkheden (Room, Okio, Compose, CameraX, Media3, MediaPipe, play-services-location) voegen geen netwerk, analytics of advertenties toe; locatie nog steeds via FusedLocationProvider (`GpsTracker`); `allowBackup=false`; FileProvider niet geexporteerd; opslaglocaties ongewijzigd; samengevoegd release-manifest en de getekende 1.0.1-APK (`aapt2`) bevatten precies de machtigingen hieronder en geen `INTERNET` of `ACCESS_NETWORK_STATE`. Antwoorden in het formulier ongewijzigd. Invullen in Play Console > Beleid en apps > App-content > Gegevensbeveiliging.
Bronnen voor het formulier: zie `checklist-coach.md` (Google-beleidspagina's, opgehaald 2026-12-01).

## Controle in de code

| Wat | Bevinding |
|---|---|
| Netwerk | Geen netwerkcode in `app/`, `core/`, `storage/` en `shared/` (geen HttpURLConnection, OkHttp, WebView, sockets). De machtigingen `INTERNET` en `ACCESS_NETWORK_STATE` kwamen alleen uit bibliotheken en zijn met `tools:node="remove"` uit het manifest verwijderd; de release-APK bevat ze niet (`aapt2 dump permissions`). De app kan dus geen verbinding maken. |
| Pose-model | `pose_landmarker_heavy.task` (analyse van opgenomen video) en `pose_landmarker_full.task` (live-stand en het vinden van personen) worden bij het bouwen opgehaald (Gradle-taken `fetchPoseModelHeavy` en `fetchPoseModelFull`, SHA-256-gecontroleerd) en zitten als asset in de APK/AAB. Niets wordt op het toestel gedownload. |
| Locatie | `play-services-location` (FusedLocationProvider): de positie komt van Google Play-services op het toestel; de app stuurt hem nergens naartoe. Dit werkt zonder `INTERNET`-machtiging in de app. |
| Advertenties, analytics, crashrapportage | Geen SDK's daarvoor. Geen advertentie-ID. |
| Account / aankopen | Geen. |
| Bluetooth | Alleen BLE-GATT met een door de gebruiker gekozen ergometer; geen advertenties, geen scans op de achtergrond, geen koppeling zonder keuze. Ruwe ergometerdata (gz-JSONL) in de app-map bij de sessie. Rapport (PDF) kan stilstaande beelden uit de video bevatten, onvervaagd; het wordt alleen gedeeld via het deelmenu. |
| Opslag | Room-database (Room KMP, op Android met de SQLite van het systeem) in de app-map, video via MediaStore in Movies/Roei-coach, zijspoor in Documents/Roei-coach en in de app-map, PDF/video-exports in de cache. Back-up uitgezet (`allowBackup=false`). |
| Delen | Alleen via het Android-deelmenu (`ACTION_SEND`, FileProvider, niet geexporteerd) nadat de gebruiker op Delen tikt. |
| Verwijderen | In de app: Analyse > sessie > **Verwijderen** (`SessionsViewModel.delete`; verwijdert de sessie uit de database, de video zelf blijft staan, dat zegt de dialoog ook). Deinstalleren wist de database en de app-map. Video's in Movies/Roei-coach en bestanden in Documents/Roei-coach blijven staan tot de gebruiker ze zelf wist. De privacyverklaring zegt dit. Er is geen "alles wissen"-knop (mogelijke verbetering, niet nodig voor Play). |

## Antwoorden in het formulier

| Vraag | Antwoord |
|---|---|
| Verzamelt of deelt je app de vereiste typen gebruikersgegevens? | **Nee.** Camera, microfoon en locatie worden alleen op het toestel verwerkt en nergens heen gestuurd; volgens Google hoeft lokaal verwerkte data niet te worden opgegeven. |
| Alle gegevenstypen (locatie, persoonlijke info, financieel, gezondheid, berichten, foto's en video's, audio, bestanden, agenda, contacten, app-activiteit, web, app-info/prestaties, apparaat-ID's) | Alle: **niet verzameld, niet gedeeld**. |
| Wordt alle verzamelde data tijdens verzending versleuteld? | Niet van toepassing (er is geen verzending). Als de Console de vraag toch toont: nee-antwoord is niet nodig omdat er niets wordt verzameld. |
| Biedt je app gebruikers een manier om verwijdering van hun gegevens te vragen? | Er wordt niets verzameld; bij "verzamelt geen data" verdwijnt deze vraag meestal. Zo niet: antwoord dat gegevens alleen op het toestel staan en de gebruiker ze zelf verwijdert (sessie verwijderen in de app, of deinstalleren). |
| Privacybeleid-URL | https://roei-coach.nl/privacy (site is live; verplicht ook als er geen data wordt verzameld) |
| Beveiligingsprocedures / Families / UPI-badge | Niet van toepassing. |

**Aandachtspunt (onzeker):** Google zegt dat het delen van gegevens met een andere app op hetzelfde toestel moet worden opgegeven. Het deelmenu is door de gebruiker gestart en de gebruiker kiest zelf de ontvangende app; wij lezen dit als geen "delen" door de app. Twijfel je, noem dan bij "Foto's en video's" en "Bestanden" de optie "gedeeld, gebruiker-gestart, optioneel". De privacyverklaring beschrijft het deelmenu al.

## Machtigingen en onderbouwing (voor Play Console en eventuele review)

Samengevoegd release-manifest bevat precies: CAMERA, RECORD_AUDIO, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, BLUETOOTH_SCAN (neverForLocation), BLUETOOTH_CONNECT, BLUETOOTH en BLUETOOTH_ADMIN (die laatste twee alleen tot Android 11, maxSdkVersion 30), WAKE_LOCK en een interne AndroidX-machtiging (`nl.roeicoach.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, door de bibliotheken, niet door ons).

| Machtiging | Waarom | Gedrag |
|---|---|---|
| `CAMERA` | Live camerabeeld met slagfrequentie en opnemen van de sessie (de analyse met skelet volgt achteraf op de opname). Kernfunctie van de app. | Wordt gevraagd bij het openen van Live. De galerij-analyse werkt zonder. Beeld wordt op het toestel verwerkt. |
| `RECORD_AUDIO` | Alleen om geluid mee op te nemen bij een video-opname. De app analyseert geen geluid. | Optioneel: bij weigeren is de opname stil. Alleen tijdens het opnemen. |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Snelheid en splittijd per 500 m tijdens een live-sessie. | Alleen voorgrond; geen `ACCESS_BACKGROUND_LOCATION`, geen voorgrondservice. Optioneel: zonder locatie werkt de app, zonder snelheid en split. De gps-punten worden met de sessie op het toestel bewaard. |
| `BLUETOOTH_SCAN` (met `neverForLocation`), `BLUETOOTH_CONNECT` (Android 12 en hoger) | Alleen in de Ergometer-stand: zoeken naar en verbinden met een Concept2 PM5 of een WaterRower (FTMS), om de gegevens van de ergometer naast de video te leggen. De vlag `neverForLocation` zegt dat de app Bluetooth niet gebruikt om de locatie af te leiden. | Gevraagd bij Zoeken in de Ergometer-stand. Zonder toestemming werkt de rest van de app. Op Android 10 en 11 eist Android daarvoor de locatietoestemming (die de app al kan vragen); de oude `BLUETOOTH` en `BLUETOOTH_ADMIN` gelden alleen tot en met Android 11. De app schrijft één opdracht naar een PM5 (meldfrequentie van de stroke-gegevens, 0x0034) en niets naar een FTMS-roeier. De ruwe berichten staan op het toestel en worden alleen gedeeld via "Ruwe data delen". |
| `WAKE_LOCK` | Normale machtiging (geen prompt) die Media3 (ExoPlayer) toevoegt om tijdens het afspelen de verwerking actief te houden. | Geen gebruikersdata. |
| Foto's/video's | Geen machtiging nodig: de gebruiker kiest een video via de systeemkiezer; de app krijgt alleen die video (persistente leesrechten op die ene URI). | |

Data safety: Bluetooth-gegevens van de ergometer worden niet verzameld en niet gedeeld (alleen op het toestel); antwoorden in het formulier blijven dus ongewijzigd.

Niet aanwezig (bewust): INTERNET, ACCESS_NETWORK_STATE, ACCESS_BACKGROUND_LOCATION, READ_MEDIA_*, READ/WRITE_EXTERNAL_STORAGE, FOREGROUND_SERVICE.

Tekst voor het Console-veld "waarom heeft de app locatie nodig" (indien gevraagd): "Tijdens een live-sessie toont de app de snelheid en de splittijd per 500 m van de boot of fiets waarop de coach meebeweegt. Locatie wordt alleen gebruikt zolang de app geopend is op het scherm en wordt niet gedeeld."
