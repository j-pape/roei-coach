# iOS-build naar TestFlight

De iOS-app wordt volledig in GitHub Actions gebouwd, ondertekend en geüpload (geen Mac nodig). Workflow: `.github/workflows/ios-testflight.yml`.

## Een upload starten

1. GitHub, tabblad **Actions**, workflow **ios-testflight**, **Run workflow** (kies de tak `main`).
2. Na 15 tot 30 minuten staat er bij de stap "Exporteren en uploaden" dat de upload gelukt is. De laatste stap vraagt via de App Store Connect API of de build zichtbaar is (dat mag mislukken: Apple verwerkt hem nog).
3. Apple verwerkt de build daarna 5 tot 30 minuten; je krijgt een e-mail als er iets aan mankeert (bijvoorbeeld ITMS-91053: een ontbrekende reden voor een privacy-gevoelige API, dan komt die in `iosApp/PrivacyInfo.xcprivacy`).

## Hoe het ondertekenen werkt

1. `xcodebuild archive` maakt een **niet-ondertekend** archive voor het toestel (arm64). Met automatisch ondertekenen kiest Xcode hier een development-profiel en dat eist een geregistreerd toestel ("Your team has no devices"); dat hebben we niet nodig.
2. De ingebedde frameworks (MediaPipe via Swift Package Manager, het Kotlin-framework) krijgen een ad-hoc-handtekening. Zonder die stap liet het exporteren de MediaPipe-frameworks ongetekend en weigerde Apple de upload (code 90035, "Invalid Signature").
3. `xcodebuild -exportArchive` (methode `app-store-connect`, bestemming `upload`, automatisch ondertekenen, met de API-sleutel en `-allowProvisioningUpdates`) laat Xcode in de cloud het distributiecertificaat en -profiel aanmaken, ondertekent alles opnieuw en uploadt direct.
4. Als extra controle vraagt `iosApp/scripts/asc-check-build.mjs` via de App Store Connect API of de build zichtbaar is en wat de verwerkingsstatus is (token wordt nooit afgedrukt).

## Versie en buildnummer

- **Versie** (`MARKETING_VERSION`): gelijk aan `versionName` in `android/app/build.gradle.kts` (nu 0.8.0). De workflow leest die zelf, dus Android en iOS tonen dezelfde versie, ook op het startscherm.
- **Buildnummer** (`CURRENT_PROJECT_VERSION`): het nummer van de workflow-run (`github.run_number`). Dat loopt altijd op; Apple eist een uniek nummer per upload binnen één versie.

## Secrets (GitHub, Settings, Secrets and variables, Actions)

| Secret | Waarvoor |
|---|---|
| `APPLE_TEAM_ID` | Het Team ID van het Apple-ontwikkelaarsaccount (`DEVELOPMENT_TEAM` en `teamID` bij het exporteren) |
| `ASC_KEY_ID` | Sleutel-ID van de App Store Connect API-sleutel |
| `ASC_ISSUER_ID` | Issuer-ID van het team (zelfde pagina als de sleutels) |
| `ASC_KEY_P8` | De volledige inhoud van het `.p8`-bestand, inclusief de BEGIN- en END-regels |

De sleutel moet de rol **Admin** hebben (nodig voor automatisch ondertekenen in de cloud: Xcode maakt het distributiecertificaat en het profiel zelf aan). De workflow schrijft de sleutel naar een tijdelijk bestand (alleen leesbaar voor de runner), gebruikt hem voor `xcodebuild -allowProvisioningUpdates` en de upload, en verwijdert hem aan het eind (ook bij een fout). Certificaten en profielen staan niet in git.

## De sleutel vervangen (rotatie)

1. App Store Connect, Gebruikers en toegang, Integraties, App Store Connect API: maak een nieuwe Team-sleutel met rol Admin en download het `.p8`-bestand (kan maar één keer).
2. Werk de drie secrets `ASC_KEY_ID`, `ASC_ISSUER_ID` (verandert normaal niet) en `ASC_KEY_P8` bij (`gh secret set ASC_KEY_P8 < AuthKey_XXXX.p8`).
3. Start de workflow om te controleren, en trek daarna de oude sleutel in.

## Na de eerste upload: testen op de iPhone

1. App Store Connect, de app, tabblad **TestFlight**. Wacht tot de build de status "Gereed om te testen" heeft (bij de eerste build vraagt Apple soms nog om de exportconformiteit; de app geeft `ITSAppUsesNonExemptEncryption = NO` al mee).
2. Maak onder **Interne testers** een groep (Internal Testing), voeg jezelf toe (je Apple-account moet Gebruiker met toegang zijn) en zet de build erin.
3. Installeer de app **TestFlight** op de iPhone, log in met hetzelfde Apple-account en installeer Roei-coach. Interne builds hoeven niet door de beoordeling van Apple.

## Bekende waarschuwingen (niet fataal)

- ITMS-90725 ("SDK version issue", ook per e-mail): de build is met de iOS 26.5-SDK gemaakt; vanaf **april 2027** eist Apple de iOS 27-SDK (Xcode 27) voor uploads. Beide iOS-workflows kiezen Xcode nu expliciet met `maxim-lobanov/setup-xcode` (`xcode-version: latest-stable`), zodat we meeschuiven zodra de runners Xcode 27 hebben. Controleer vóór april 2027 in een run (stap "Run maxim-lobanov/setup-xcode") dat Xcode 27 gekozen is; vastzetten kan met bijvoorbeeld `xcode-version: "26.6"`.
- Verder kwamen er bij de eerste upload (versie 0.8.0, build 3) geen andere ITMS-meldingen, ook niet over het privacy-manifest of "required reason"-API's.
- "Upload Symbols Failed" voor de MediaPipe-frameworks: de binaire pakketten bevatten geen dSYM. Alleen de symbolen van die frameworks ontbreken in crashrapporten.
- Apple kan na de verwerking per e-mail nog ITMS-91053 melden (ontbrekende reden voor een privacy-gevoelige API in de app of een framework); voeg die dan toe aan `iosApp/PrivacyInfo.xcprivacy`.

## Wat erin zit

- Alleen iPhone, staand, minimaal iOS 17; app-icoon 1024 px zonder doorzichtigheid (gegenereerd uit `docs/play-store/assets/icon-512-bron.svg`, met `node` en `@resvg/resvg-js`).
- Zonder de testbestanden van de haalbaarheidsproeven (testfoto, testvideo en posemodel worden alleen in de simulator-CI opgehaald). De proefschermen zijn alleen via een startargument bereikbaar, dat gebruikers niet kunnen meegeven.
- Privacy-manifest: geen tracking en geen verzamelde gegevens; verklaarde API's: UserDefaults (CA92.1), systeemtijd (35F9.1) en bestandsdatums (C617.1).
