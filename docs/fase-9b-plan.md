# Fase 9b en verder: plan voor de iOS-app

Stand: plan, nog niets gebouwd (9a en 9a2 zijn klaar: `:core` is KMP en de golden-tests draaien op JVM, Linux-native en iOS-simulator). Versies en ondersteuning zijn op 5 december 2026 nagekeken; wat niet te controleren was staat als **(onbevestigd)**.

Uitgangspunten: geen Mac (iOS bouwen alleen via GitHub Actions, macOS-minuten zijn gratis omdat de repo publiek is), testtoestel iPhone 13 Pro, minimaal iOS 17, UI in Compose Multiplatform, de Android-app blijft de hele tijd releasebaar (geen big-bang).

## 1. Inventaris van `:app` (ca. 16.700 regels, 100 bestanden)

Klassen: **(a)** bijna ongewijzigd naar commonMain, **(b)** common met interface of expect/actual, **(c)** eigen iOS-implementatie.

| Onderdeel | Regels | Doet | Android-afhankelijk | Klasse |
|---|---|---|---|---|
| `ui` (thema, componenten, Home, Instellingen, Help) | 546 | Material3-thema, knoppen, startscherm | `android.graphics` in BrandMark, `Context`-voorkeuren (AppSettings), intents (Help) | **a**; AppSettings en Help **b** |
| Navigatie (`MainActivity`, 101) | 101 | Geen navigatiebibliotheek: een keten `if (open) Scherm`, vlaggen in de ViewModels. Daarnaast debug-intents (adb) | Activity, Intent | **a** (de keten verhuist zoals hij is); debug-intents blijven Android |
| ViewModels (Gallery 750, Sessions 216, Live 190, Erg 296) | ~1.450 | Toestand met Compose-`mutableStateOf`, `viewModelScope` | `AndroidViewModel`/`Application`, `MediaStore`, `Uri`, `Context` | **b**: `AndroidViewModel` naar gewone `ViewModel` plus interfaces (bestanden, picker, delen); lifecycle-viewmodel is KMP |
| Strings (`strings.xml`, 876 regels, 834 teksten, ~860 verwijzingen, alleen NL, geen plurals, `%1$s`-argumenten) | | `stringResource`/`getString` | Android-resources | **a**: verhuizen naar Compose Resources (`composeResources/values/strings.xml`, zelfde formaat). Verwijzingen in `Texts.kt` e.d. die `Context.getString` gebruiken krijgen een resource-lader; mechanische omzetting |
| Compose-schermen (Gallery 347, Crew 588, Player 580, Sessions 775, Erg 336, Live 448, Drone 266, charts/overlay ~700) | ~4.000 | De eigenlijke UI | Meestal puur Compose; `ActivityResult`-pickers, `LocalContext`, `Configuration`, `PreviewView`, `ExoPlayer` in Player/Crew/Drone/Live | **a** voor de Compose-delen; speler en camera zijn **c** (zie onder) |
| Room (`data`: Entities 181, Dao 62, AppDatabase 89, Analytics 139) | ~470 | 4 tabellen, schema versie 6 met migraties en schemabestanden | `androidx.room`, `Context` | **b**: Room KMP (builder per platform) |
| Bestandsopslag (SessionStore 314, RawStore 201, DroneStore 99, Sidecar 289, ErgRecorder 218) | ~1.100 | Opslag van sessies, ruwe landmarks en erg-logs (gzip) | `java.io`, `java.util.zip`, `Context.filesDir`, `Bitmap` | **b**: kotlinx-io of Okio (Okio heeft ook gzip, kotlinx-io niet; Native heeft geen gzip in de stdlib) |
| Analyse (`analysis` 1.612, `video` 979) | ~2.600 | Analysepijplijn, rekenhulp, beeldbewerking | Rekenwerk is puur (ca. 1.700 regels: AnalysisResult, CrewResult, AutoFoot, HullStep, `video/*Math`, YuvCrop, selectors); `PoseRunner`, `PersonFollower`, `VideoAnalyzer`, `CrewAnalyzer` gebruiken MediaPipe, `Bitmap`, `MediaMetadataRetriever`; `VideoDecoder` gebruikt MediaCodec | rekenwerk **a**; analyse-orkestratie **b** (interfaces `PoseDetector`, `FrameSource`); `VideoDecoder` **c** |
| MediaPipe pose | (in PoseRunner 83, PersonFollower 264) | Pose uit een beeld | `com.google.mediapipe` | **c** (zie 3) |
| Media3-afspelen (PlayerScreen, CrewScreen, DroneScreen) | in ~1.400 | Video met skeletoverlay, lus, tempo | ExoPlayer, `PlayerView` | **c**: AVPlayer; overlay en bediening blijven Compose |
| CameraX-opnemen (`live`: LiveCamera 302, LiveScreen 448, LiveEngine 708, FramePool, Recorder, Replay, Bench) | ~2.800 | Live-analyse, opnemen, pose per beeld | CameraX, camera2, `PreviewView`, `HandlerThread`/`java.util.concurrent` | LiveEngine (rekenen) **b**; LiveCamera en preview **c**; opnemen **c** |
| BLE (`erg`: BleGattSource 296, BleScanner 105, GattQueue 65, ErgPermissions 52) | ~520 | PM5- en WaterRower-verbinding | `android.bluetooth` | **c** of **b** met Kable. De rest van `erg` (parsers staan in `:core`, sessie, processor, schermen, demo's, ~2.100 regels) is **a/b** |
| GPS (`GpsTracker` 60, GpsMath 74) | ~130 | Snelheid en splittijd | Play Services Location | GpsMath **a**; tracker **c** (CoreLocation) |
| Export (`ReportPdf` 876, `DroneReportPdf` 166, `VideoExporter` 307, `ErgShare`, `ErgReport`) | ~1.500 | PDF-rapport, video met overlay exporteren, delen | `android.graphics.pdf.PdfDocument`, Canvas, MediaCodec/MediaMuxer, `FileProvider` | rapportmodel **a** (ReportModel, Texts); PDF **c** (UIGraphicsPDFRenderer of eigen tekenlaag); video-export **c** (AVAssetWriter); delen **c** (UIActivityViewController) |
| Galerij en bestandskiezer | in GalleryViewModel | Video kiezen uit de telefoon | `ActivityResultContracts`, `MediaStore`, content-URI's | **c**: PHPicker / UIDocumentPicker achter een interface |
| Permissies (`ErgPermissions`, in Live/Gallery) | ~100 | Camera, microfoon, locatie, Bluetooth | `Manifest.permission`, `ActivityResult` | **c**: interface `Permissions`; iOS vraagt per framework bij eerste gebruik |
| Coroutines en threads | ~80 plaatsen | `viewModelScope`, `Dispatchers`, enkele `Thread`/`Executor`/`ConcurrentLinkedQueue` | `java.util.concurrent` in LiveEngine/FramePool | **b**: coroutines zijn KMP; `Dispatchers.IO` bestaat op Native; handmatige threads naar coroutines of `atomicfu`/Mutex |

Grof totaal: **a** ca. 6.500 regels (39%), **b** ca. 5.500 (33%), **c** ca. 4.700 (28%). De PDF-laag (1.000+ regels Canvas-tekenwerk) is het grootste losse herschrijfwerk.

## 2. Doelstructuur

```
android/
  core/        KMP, klaar (jvm + iosArm64 + iosSimulatorArm64 + linuxX64)
  shared/      NIEUW, KMP + Compose Multiplatform: schermen, ViewModels, thema, strings, Room, platforminterfaces (commonMain);
               androidMain en iosMain met de platformimplementaties
  app/         dunne Android-schil: MainActivity, manifest, signing, debug-intents, Play-release (dit blijft de releasebare app)
  iosApp/      Xcode-project (gegenereerd) + Swift: App-entry, camera-/MediaPipe-brug, Info.plist, privacy manifest
```

Zonder Xcode: het projectbestand wordt in CI **gegenereerd met XcodeGen** uit een kleine `project.yml` (in git; het `.xcodeproj` niet). Reden: de `project.pbxproj` met de hand schrijven of door een agent laten onderhouden is foutgevoelig en onleesbaar, XcodeGen is klein, draait op de macOS-runner (`brew install xcodegen`) en een YAML-diff is reviewbaar. Tuist is krachtiger maar zwaarder (eigen manifest in Swift, meer versies en caching om te beheren); niet nodig voor één app. Een met de hand geschreven project kan alleen als laatste redmiddel (elke wijziging is een CI-ronde). Het Kotlin-framework komt in het project via een Xcode-buildfase die `./gradlew :shared:embedAndSignAppleFrameworkForXcode` aanroept (JetBrains-sjabloon). Bewust gekozen: **geen** `kmp-wizard`-kopie; we bouwen de minimale vorm zelf en vergelijken met de officiële sjabloon.

Compose versus de Android-BOM: `shared` gebruikt de `org.jetbrains.compose`-plug-in en -artifacts; de Android-schil mag de BOM houden voor wat ze zelf nog gebruikt, maar de versies van Compose-bibliotheken die `shared` meebrengt moeten gelijk blijven aan wat CMP verwacht. **(onbevestigd)** hoe CMP 1.13 omgaat met BOM 2026.11 (hoogste versie wint in Gradle); de walking skeleton test dat meteen.

## 3. Bibliotheken (gecontroleerd in Maven Central op 5-12-2026)

| Onderdeel | Keuze | Status |
|---|---|---|
| Compose Multiplatform | **1.13.0** (1 december 2026, gebaseerd op Kotlin 2.4.20; Native vanaf 2.4.0, wij hebben 2.4.21) | Past. Minimale iOS-versie **(onbevestigd)**, niet in de notities; JetBrains noemt historisch iOS 13 |
| ViewModel/lifecycle | `androidx.lifecycle` 2.11.x (nu 2.11.1 in de app) is KMP; JetBrains-fork `org.jetbrains.androidx.lifecycle:lifecycle-viewmodel` staat op 2.11.0 | Eerst de gewone androidx-artifacts proberen **(onbevestigd dat de iOS-varianten voor Compose volstaan)** |
| Navigatie | **geen bibliotheek**: de huidige vlaggenketen blijft; later eventueel `navigation-compose` (JetBrains 2.10.0) | Besluit: uitstellen. De schermen zijn een platte keten, een library levert nu niets |
| Database | **Room KMP 2.8.5** (versie al in de app) met `androidx.sqlite` BundledSQLiteDriver, KSP per target (`kspIosSimulatorArm64`, `kspIosArm64`, `kspAndroid`) | Past qua versie; Room KMP vraagt `@ConstructedBy`, expect/actual voor de builder en omzetting van `Context`-gebruik. Schema-export en migratietests (nu Robolectric) moeten opnieuw bekeken. Alternatief SQLDelight 2.4.1: niet nodig |
| BLE | **Kable 0.46.0** (`com.juul.kable:kable-core`, Android + iOS, coroutines) boven eigen CoreBluetooth | iOS-ondersteuning bestaat al jaren; of Kable de PM5-/FTMS-details dekt (notificaties, MTU, serviceherontdekking) is **onbevestigd** en wordt in stap 8 aan de echte PM5/WaterRower gemeten. Terugval: eigen `CBCentralManager` in Swift achter dezelfde interface |
| Bestanden/gzip | **Okio** (multiplatform, gzip) of kotlinx-io plus Okio alleen voor gzip | Versie nog te kiezen |
| Coroutines | 1.11.0 (al in de app) | Past |
| MediaPipe iOS | **MediaPipeTasksVision** via Swift Package Manager (`github.com/google-ai-edge/mediapipe`, product `MediaPipeTasksVision`); de Google-pagina noemt alleen SPM. Live-modus met `detectAsync(image:timestampInMilliseconds:)` en een resultaathandler op een serial queue | Minimale iOS-versie van de binary **(onbevestigd)**; GPU-delegate op iOS **(onbevestigd)**: de iOS-opties tonen geen delegate-instelling |
| Koppeling MediaPipe | **Swift-brug via een Kotlin-interface** (`PoseDetector`), geen cinterop | Reden: MediaPipeTasksVision is een binair xcframework uit SPM; cinterop op een SPM-binary is omslachtig en nog experimenteel in Kotlin. In `iosApp` implementeert Swift de interface en geeft hem bij het starten aan Kotlin. Zelfde patroon voor camera, afspelen en BLE-terugval |
| Afspelen | **AVPlayer** in een `UIKitView` (Compose) met de overlay als Compose-laag erboven; frametijd via `AVPlayerItemVideoOutput`/periodieke tijdwaarnemer | Past in principe; zie risico 1 |
| Camera | **AVCaptureSession** in Swift, preview als `UIKitView`, frames (`CVPixelBuffer`) naar Kotlin of rechtstreeks naar de Swift-MediaPipe; opnemen met `AVCaptureMovieFileOutput` | Past in principe; prestaties onbevestigd |
| Strings | **Compose Resources** (zelfde `strings.xml`-formaat, `%1$s` werkt) | Past; geen plurals in gebruik |
| Overig | CoreLocation, UIGraphicsPDFRenderer, UIActivityViewController, PHPicker via `iosApp`-Swift of Kotlin/Native `platform.*` | Geen extra bibliotheken |

Minimaal iOS 17 is een eigen keuze (iPhone 13 Pro krijgt de nieuwste iOS, dus geen praktische beperking); Compose en Room lijken daar ruim boven te zitten, maar de eis van MediaPipeTasksVision moet nog gelezen worden in de `Package.swift`/release-notes (onbevestigd).

## 4. Stappenplan (elke stap een eigen PR; Android blijft groen en releasebaar)

Inspanning: S = dagdeel, M = 1 tot 2 dagen, L = meer dan 2 dagen (inclusief CI-rondes, ca. 10 tot 25 minuten per iOS-build).

| Stap | Wat | Klaar als | Maat | Echte iPhone |
|---|---|---|---|---|
| **9b-1 Walking skeleton** | `shared` (KMP + CMP) met één Compose-scherm (thema + tekst uit Compose Resources + een knop); `iosApp` via XcodeGen; CI-job bouwt voor de simulator, start de app en maakt een schermafdruk (artefact); Android-app toont hetzelfde scherm uit `shared` achter een debug-vlag | CI groen, screenshot van het scherm uit de simulator, `app-build` onveranderd groen | L (eerste toolchain-ronde) | nee |
| 9b-2 Thema en gedeelde componenten **(klaar, zie "Uitkomst 9b-2")** | `ui` (thema, Components, FootIcons, Home/Help/Settings) naar `shared`; `AppSettings` achter interface | Android-app gebruikt `shared`-UI, alle `:app`-tests groen, iOS toont Home | M | nee |
| 9b-3 Strings naar Compose Resources **(klaar, zie "Uitkomst 9b-3")** | `strings.xml` verhuizen, `getString`-aanroepen via resource-lader; controlescript dat alle sleutels bestaan | Geen `R.string` meer in `shared`; de bestaande tekst-/rapporttests groen | M (mechanisch, veel regels) | nee |
| 9b-4 Rekenwerk en modellen | `analysis`/`video`/`sessions` pure delen (a) naar `shared` of `:core`; java-API's vervangen | `:core`- en `:app`-tests groen, geen `android.*` in die bestanden | M | nee |
| 9b-5 Opslag en database | Room KMP, Okio-bestandsopslag, `SessionStore` achter interface; migratietests op JVM | Bestaande database op een toestel wordt zonder dataverlies gelezen (migratietest met schemabestanden); iOS maakt en leest een sessie in de simulator-test | L | nee |
| 9b-6 ViewModels en schermen | Gallery/Sessions/Erg-schermen en ViewModels naar `shared` met interfaces voor picker, delen, permissies; navigatieketen mee | Alle schermen met nepdata zichtbaar in iOS-simulator-screenshot; Android gedraagt zich gelijk (bestaande Robolectric-tests) | L | nee |
| **9c-1 Video kiezen en afspelen** | PHPicker + AVPlayer-`UIKitView` met skeletoverlay uit `shared` | Een video uit de bibliotheek speelt met overlay, scrubben en lus | M | **ja** |
| 9c-2 Analyse van een opname | `VideoDecoder` (AVAssetReader), MediaPipeTasksVision via Swift-brug, analysepijplijn op iOS | Dezelfde analyse van J06 op iOS binnen de golden-toleranties voor de poses (landmarks vergeleken met Android-uitvoer) | L | ja (snelheid, geheugen) |
| 9c-3 Rapport en export | PDF (UIGraphicsPDFRenderer), delen, video-export (AVAssetWriter) | PDF visueel gelijk aan Android; export opent in Foto's | L | ja |
| 9c-4 Live camera | AVCaptureSession, preview, live-analyse, opnemen | Live-analyse op de iPhone met stabiele framerate en opname | L | **ja** |
| 9c-5 Ergometer (BLE) | Kable of eigen CoreBluetooth; permissieteksten | Verbinden met PM5 en WaterRower, krachtcurve en opname | M | **ja** (en een echte erg) |
| 9c-6 GPS | CoreLocation achter de interface | Snelheid en splittijd lopen | S | ja |
| 9d Ondertekenen en TestFlight **(klaar, zie "Uitkomst 9d")** | Apple-account, certificaten, App Store Connect API-sleutel als secrets, `xcodebuild archive` en upload | Build op de iPhone via TestFlight | M | ja |
| 9e App Store-vermelding | Privacy manifest, `Info.plist`-teksten, privacylabels, schermafbeeldingen, review-notities | Ingediend | M | ja |

Volgorde-opmerking: 9b-6 en 9c-1 kunnen pas echt getest worden als het Apple-account er is voor TestFlight (9d); tot dan test je op de simulator in CI (alleen screenshots en tests). Wil je eerder op de iPhone, dan is 9d (alleen signing met een bijna lege app) een goede tussenstap na 9b-1; de coach heeft dan al de pijplijn.

## Besluiten (5-12-2026)
- **Xcode-project:** XcodeGen (`project.yml` in git, `.xcodeproj` niet).
- **Eerste iOS-versie zonder drone-modus en zonder video-export**; die volgen later. Ergometer (BLE) blijft erin.
- **Haalbaarheidsproefjes direct na 9b-1:** MediaPipeTasksVision in Swift en het skelet over een AVPlayer-video.
- **Posemodel (zoals de Android-app sinds 0.7.2):** `pose_landmarker_heavy` voor het analyseren van opnames, `full` voor live en het zoeken van personen. De iOS-app volgt dit in 9b-4/9c-2; de app wordt daardoor ca. 30 MB groter.
- **Tot het Apple-account er is:** testen op de simulator in CI (screenshots); daarna 9d naar voren halen voor TestFlight op de iPhone 13 Pro.

## Uitkomst haalbaarheidsproefjes (stap 9b-1a, 5-12-2026)

Beide proeven draaien in CI op de iOS-simulator (iPhone 17 Pro, iOS 26.5, Apple Silicon-runner) en zijn in `ios-app.yml` opgenomen; code in `iosApp/Sources/Spike/` en `android/shared/src/*/kotlin/nl/roeicoach/shared/spike/`, testbestanden via `iosApp/scripts/fetch-spike-assets.sh` (niet in git).

**Spike A, MediaPipe-pose via een Swift-brug: werkt.** `POSE_OK n=33 ms=75..99 first_ms=209..304`: 33 punten op een publiekdomein-portret (Library of Congress, via Wikimedia Commons), de punten liggen op het lichaam (schermafdruk bekeken).
- *Package:* `https://github.com/google-ai-edge/mediapipe`, product `MediaPipeTasksVision`, versie 1.2.3 (gelijk aan de Android-app; 1.3.0 bestaat sinds 3 december). Google publiceert dus wel SPM (naast CocoaPods), als binaire xcframeworks.
- *Minimale iOS-versie:* **iOS 15** (`.iOS(.v15)` in de `Package.swift`); onze iOS 17 zit er ruim boven.
- *Delegate:* de iOS-opties kennen `baseOptions.delegate` met `.CPU` en `.GPU`; de proef gebruikt `.CPU` (XNNPACK, in de log: "Created TensorFlow Lite XNNPACK delegate for CPU"). GPU is niet getest (de simulator is daarvoor niet representatief).
- *Tijd op de simulator (CPU, `pose_landmarker_full`, 960x1198-beeld):* 75 tot 99 ms warm, 209 tot 304 ms bij de eerste herkenning. Niet representatief voor een iPhone 13 Pro; die moet het echt meten (9c-2).
- *Koppeling:* Kotlin-interface `PoseDetector` (commonMain), Swift implementeert hem en zet hem bij het starten in `PoseBridge.shared.detector`. Dat patroon werkt zonder cinterop.
- *Problemen onderweg (alle opgelost, allemaal relevant voor 9c-2):*
  1. **`unsafeFlags`:** het package gebruikt `-all_load` (`unsafeFlags`), en Xcode weigert dat bij een package dat op versie wordt opgehaald ("uses unsafe build flags"). Oplossing: in `project.yml` op **revisie** vastzetten (de commit van tag v1.2.3, `1b9800ed...`). Google noemt dit zelf in de `Package.swift`.
  2. **`-all_load` botst met het statische Kotlin-framework:** ca. 20.900 dubbele symbolen (Skiko zit meerdere keren in het statische archief; `-all_load` trekt alles binnen). Oplossing: het `Shared`-framework **dynamisch** maken (`isStatic = false`); dat is nu zo ingesteld in `android/shared/build.gradle.kts`. Gevolg: het framework wordt ingebed in de app (iets grotere app, geen probleem voor de App Store).
  3. **Naamsbotsing:** MediaPipe heeft in Swift al een type `Landmark`; de Kotlin-klasse heet daarom `PoseLandmark`.
- *Resterend:* het model (`.task`, ca. 9 MB) zit als app-resource (CI haalt het op met SHA-256-controle); echte beelden (pixelbuffers uit de camera of `AVAssetReader`) en de live-modus (`detectAsync`) zijn niet geprobeerd.

**Spike B, overlay op AVPlayer in Compose (`UIKitView`): werkt, met een omweg.**
- *Z-volgorde:* de Compose-`Canvas` en -tekst op de `UIKitView` met de `AVPlayerLayer` worden **boven** de video getekend (schermafdruk bekeken: stip, lijn en tijd over de testbeelden). Dat was het grootste risico.
- *Gemeten verschil speltijd tegenover overlay-tijd:* bij afspelen 1 tot 10 ms in drie runs (2 tot 7 ms in de laatste; de overlay leest `player.currentTime()` per Compose-beeld, dus hooguit een beeld achter), na zoeken **0 ms**. `itemTimeForHostTime` gaf bij afspelen exact dezelfde waarde als `currentTime` (1 beeld = 33 ms; het verschil zit dus ruim binnen een beeld).
- *Pauzeren en zoeken:* `seekToTime` met nultolerantie naar 5,0 en 1,0 s (gepauzeerd) leverde precies 5000 en 1000 ms op; de overlay volgt exact. In de schermafdrukken van de gepauzeerde standen (5,0 en 1,0 s) klopt het ingebrande getal in de video (testsrc, 5 en 1) met de overlay-tijd, de stip en de lijn. Let op: de simulator is zo traag dat een schermafdruk 3 tot 10 s duurt; de drie "afspelen"-afdrukken (2, 5 en 8 s) zijn daardoor te laat gemaakt en tonen al de gepauzeerde stand. De synchronisatie tijdens het afspelen rust daarom op de `SYNC`-logregels (1 tot 10 ms), niet op die afdrukken; de CI laat de app op een ack-bestand wachten bij de zoekstanden.
- *Omweg:* de `onResize`-parameter van `UIKitView` werd in 1.13.0 voor een eigen lambda niet aangeroepen (laag-afmetingen bleven 0x0, video onzichtbaar). Oplossing: een eigen `UIView`-subklasse die `layoutSubviews` overschrijft en de `AVPlayerLayer` laat meegroeien (`PlayerContainerView`).
- *Zorgen voor het echte toestel:* (1) de simulator is traag (een schermafdruk duurde 3 tot 10 s); de timing van beeldweergave en CPU/GPU-belasting zeggen weinig over een iPhone; (2) de proef gebruikt de speltijd per Compose-beeld; bij 30 of 60 fps video en een zware pose-overlay moet op het toestel worden gemeten of het skelet netjes meeloopt (mogelijk beter: per videobeeld via `AVPlayerItemVideoOutput`/`CADisplayLink`); (3) `UIKitView` met een eigen subklasse en een rode achtergrond-diagnose is nog niet op een echte iPhone gezien; (4) de proef tekent geen skelet en test geen pinch/zoom.

## Uitkomst stap 9b-2 (thema, componenten, Home/Help/Instellingen)

- **Verhuisd naar `:shared` (commonMain, pakket `nl.roeicoach.ui` ongewijzigd, dus geen import-wijzigingen in `:app`):** `theme/Theme.kt` (kleuren en typografie letterlijk gelijk; er was geen eigen lettertype), `Components.kt`, `FootIcons.kt`, `HomeScreen.kt`, `HelpScreen.kt`, `SettingsScreen.kt`, `AppSettings.kt`, nieuw `UiIcons.kt` (de drie pictogrammen terugpijl/info/instellingen; `PlayerIcons` in `:app` verwijst ernaar) en het logo (`composeResources/drawable/logo_merk.xml`). `BrandMark.kt` (Canvas voor de pdf) blijft in `:app`. De minimale thema-kopie en `SkeletonScreen` uit 9b-1 zijn vervallen, en daarmee ook de debug-ingang `debug_shared`: Android gebruikt nu de echte gedeelde schermen.
- **AppSettings:** dezelfde klasse en API (`AppSettings.get(context)`, zelfde eigenschappen, standaardwaarden en `update...`), nu in commonMain boven de interface `KeyValueStore`. Android: `SharedPreferencesStore` op dezelfde SharedPreferences `settings` met dezelfde sleutels (bestaande gebruikersinstellingen blijven behouden; `AppSettingsTest` leest waarden zoals de oude klasse ze schreef). iOS: `UserDefaultsStore` op `NSUserDefaults`. `PlatformContext` is op Android een typealias van `Context`, op iOS een leeg object, zodat de aanroepen in `:app` ongewijzigd blijven.
- **Teksten:** 69 teksten verhuisd naar `shared/.../composeResources/values/strings.xml` en uit die van `:app` gehaald, plus `home_unavailable` (nieuw). Vier staan bewust in beide (`app_name` voor het manifest; `back`, `erg_title`, `erg_disclaimer` worden door schermen in `:app` nog via `R.string` gebruikt); tot 9b-3 ze allemaal omzet. `StringsSharedTest` (in `:app`) bewaakt dat alleen die vier dubbel zijn en gelijk, dat elke tekst in `:shared` gebruikt wordt, en dat formaatargumenten genummerd zijn. Dat `R.string.x` en `Res.string.x` bestaan, dwingt de compiler af (een ontbrekende sleutel is een bouwfout). Er zijn geen plurals in gebruik; `%1$s` werkt in beide.
- **Navigatie:** `HomeScreen` krijgt de acties als parameters; `null` betekent "niet beschikbaar op dit platform" (knop uitgeschakeld met de tekst "Nog niet beschikbaar op iPhone"). `HelpScreen(version, onBack, onOpenUrl)` en `SettingsScreen(settings, onBack, onUseGpuChanged, onErgDebug)` hebben geen Android-afhankelijkheden meer (versie, link openen en de GPU-schakelaar naar `GalleryViewModel` lopen via parameters). `BackHandler` komt uit `org.jetbrains.compose.ui:ui-backhandler` (experimenteel, opt-in).
- **iOS:** zonder argumenten toont de app Home (met Help en Instellingen). `-screen home|help|settings` opent een scherm direct (voor de CI); `-spike pose|overlay` werkt zoals voorheen. `ios-app.yml` maakt schermafdrukken van de drie schermen en faalt als de app crasht.
- **Afwijking van het plan:** `trailLabelRes` (gaf een `R.string`-id) is vervangen door de composable `trailLabel(m)` in `:shared`; de twee aanroepen in `PlayerScreen` en `CrewScreen` zijn daarop aangepast.

## Uitkomst stap 9d (ondertekenen en TestFlight, 9 december 2026)

- Workflow `.github/workflows/ios-testflight.yml` (alleen handmatig starten): bouwt voor het toestel, ondertekent in de cloud met de App Store Connect API-sleutel (secrets `APPLE_TEAM_ID`, `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8`), uploadt naar TestFlight en controleert via de API dat de build er is. Gebruik en sleutelrotatie: [`docs/ios/testflight.md`](ios/testflight.md).
- Versie = `versionName` van de Android-app (0.8.0), buildnummer = `github.run_number`. Eerste geslaagde upload: versie 0.8.0, build 3 (nog met het 9b-1-skeletscherm, de tak was ouder dan 9b-2; geïnstalleerd en geopend op de iPhone 13 Pro). Daarna build 4 vanaf de tak na 9b-2: echte Home, Help en Instellingen, door Apple verwerkt tot VALID.
- Gevonden onderweg (alle opgelost): (1) `archive` met automatisch ondertekenen eist een geregistreerd toestel, dus archive zonder ondertekening en ondertekenen bij het exporteren; (2) de MediaPipe-frameworks uit Swift Package Manager bleven ongetekend (Apple 90035), opgelost met een ad-hoc-handtekening vóór het exporteren.
- Toegevoegd voor de App Store: app-icoon (1024 px, zonder alfa, uit `docs/play-store/assets/icon-512-bron.svg`), privacy-manifest (`iosApp/PrivacyInfo.xcprivacy`; UserDefaults CA92.1, SystemBootTime 35F9.1, FileTimestamp C617.1). `UILaunchScreen`, `ITSAppUsesNonExemptEncryption = NO` en de staande oriëntatie stonden al in de Info.plist.
- De TestFlight-build bevat de proefbestanden (testfoto, -video, posemodel) niet: die worden alleen in de simulator-CI opgehaald.
- **TODO vóór april 2027:** Apple eist dan de iOS 27-SDK (Xcode 27) voor uploads (ITMS-90725, nu alleen een waarschuwing). Beide iOS-workflows kiezen Xcode met `setup-xcode` (`latest-stable`); controleer dat Xcode 27 gekozen wordt zodra de runners hem hebben, en bouw dan opnieuw.
- Open: de privacy-manifesten van Compose, Skiko en MediaPipe zijn niet nagelopen; bij de eerste upload (build 3) kwam er geen ITMS-91053-melding; Apple mailt eventuele ontbrekende redenen alsnog.

## Uitkomst stap 9b-3 (alle teksten naar Compose Resources)

- **Verhuisd:** alle 826 teksten staan nu in `shared/src/commonMain/composeResources/values/strings.xml` (756 nieuw verhuisd, 70 al sinds 9b-2; inclusief drone en video-export: één bron). In `android/app/src/main/res/values/strings.xml` staat alleen **`app_name`**: het manifest verwijst ernaar (`android:label="@string/app_name"`) en Android leest dat zelf uit `res/`. Dezelfde tekst staat ook in `:shared` (Home-titel); `StringsSharedTest` bewaakt dat ze gelijk zijn. De drie andere dubbelen uit 9b-2 (`back`, `erg_title`, `erg_disclaimer`) zijn opgelost: alleen nog in `:shared`. Er zijn geen XML-resources of notificatiekanalen die naar teksten verwijzen.
- **Verwijzingen in `:app`:** ca. 940 `R.string.x` zijn `Res.string.x` geworden (26 bestanden); er is geen `R.string` meer (de test `StringsSharedTest` bewaakt dat, met een lege toegestane lijst).
- **Buiten composables:** in composables `stringResource(Res.string.x)` (Compose Resources). Voor gewone functies (`Texts.s`, `AnalysisInfo`, `LiveInfo`, het PDF-rapport, ViewModels, BLE-meldingen, toasts) één helper `str(Res.string.x, args)` in `:app` (`nl.roeicoach.ui.Strings.kt`) die de suspend-functie `getString` met `runBlocking` aanroept. Reden: al die aanroepen zijn gewone functies die een String teruggeven; ze omzetten naar suspend zou het PDF- en rapportpad en de testen omgooien. Het kost per tekst één kleine leesactie op het asset-bestand (daarna in het geheugen van de bibliotheek) en de bibliotheek wisselt zelf van dispatcher, dus geen vastloper op de hoofdthread. De Robolectric-tests (rapport, ergometer-teksten) draaien er ongewijzigd op. Hiervoor staat `publicResClass = true` en `api(compose.components.resources)` in `:shared`.
- **Formaat en ontsnapping (gemeten, niet aangenomen):** de bibliotheek vult alleen `%N$s` en `%N$d` in (regex `%(\d+)\$[ds]`, argumenten met `toString()`); alle teksten gebruiken alleen die vormen, er zijn geen `%.1f`-achtige opmaken en de app rekent zelf de decimale komma uit (`Locale.US` en `.replace('.', ',')` in de code), dus er is geen afhankelijkheid van de taalinstelling. Twee verschillen met Android die in de bron zijn rechtgezet: (1) Compose Resources kent geen `%%` (er komt dan `%%` op het scherm); in de verhuisde teksten staat een letterlijk procentteken nu als `%` (14 teksten, allemaal met argumenten); (2) de Gradle-plug-in verwerkt `\'` en `\"` niet (de backslash blijft staan): 4 teksten zijn omgezet naar `'` en `"`. Verder knipt Android (aapt2) witruimte aan de randen af; `crew_vs_crew` begon met een spatie, die is weggelaten zodat de uitkomst gelijk blijft (mogelijk plakt daardoor in de ploegtitel "ploeg" en "t.o.v." aan elkaar; de oorspronkelijke bedoeling was een spatie, dat is een los te herstellen detail).
- **Controle op gelijke tekst:** eenmalig vergeleken: de oude Android-tekst (strings.xml van vóór de verhuizing, met de ontsnappings- en `String.format`-regels van Android) tegen de nieuwe uitkomst van Compose Resources (het gegenereerde `.cvr`-bestand met de bibliotheekregex), met representatieve argumenten: 826 van 826 teksten gelijk, geen tekst verloren of erbij. Blijvend: `StringsFormatTest` haalt elke tekst via de echte bibliotheek op (Robolectric) en vergelijkt met wat Android van de bron-XML zou maken; dat vangt ook een latere foute `%%` of `\'`. Een bekend, bewust verschil: Android formatteerde `%d` met de taalinstelling van het toestel (bijvoorbeeld Arabische cijfers); nu altijd gewone cijfers.
- Weesteksten die al vóór 9b-3 nergens gebruikt werden (bijvoorbeeld `home_settings`) zijn niet verwijderd (geen functionele wijziging).

## 5. Risico's en open vragen

1. **Overlay op video en camera in Compose iOS (hoog):** een `UIKitView` met AVPlayer of camera onder Compose-tekening werkt in principe (CMP 1.13 verbetert de interop), maar het skelet moet per frame synchroon met het beeld getekend worden; op iOS lopen UIKit-laag en Compose-laag niet in dezelfde render-pas. Maatregel: in 9c-1 eerst een proef met het skelet over een speler voordat de rest erop gebouwd wordt; terugval is de overlay als `CALayer` in Swift.
2. **MediaPipe op iOS (hoog):** koppeling via SPM-binary en Swift-brug is de verwachte route maar nog niet geprobeerd; framerate, warmte en geheugen van `pose_landmarker_full` op een iPhone 13 Pro onbekend; minimale iOS-versie en delegate-keuze onbevestigd. Maatregel: een Swift-proefje (alleen MediaPipe, buiten Kotlin) al in 9b-1 of direct erna, in CI getest op de simulator (de simulator is langzaam en heeft geen echte camera).
3. **Debuggen zonder Mac (hoog):** alleen CI-logs, screenshots uit de simulator en TestFlight op de iPhone. Maatregel: veel loggen, `xcresult`/crashlogs als artefact, schermafdruk-tests, kleine stappen, en de interfaces zo dat veel logica op linuxX64 te testen is (dat werkt nu al).
4. **Android-release (middel):** `:app` wordt dunner en leest uit `shared`; elke stap moet de Play-build (R8, 16 KB, versionCode) gelijk houden. Maatregel: na elke PR `app-build`, `testDebugUnitTest` en een release-build; R8-regels voor Compose-resources controleren. Een Play-release halverwege is mogelijk omdat elke stap afzonderlijk groen is.
5. **CI-tijd per ronde (middel):** een koude Kotlin/Native-build met Compose en MediaPipe kan 15 tot 25 minuten duren; met Gradle- en `~/.konan`-cache hopelijk 8 tot 12. Maatregel: iOS-job alleen bij wijzigingen in `shared`/`core`/`iosApp`, simulator alleen voor `iosSimulatorArm64`, apparaat-build (`iosArm64`) alleen in 9d. Gratis minuten (publieke repo) maken dit een tijds-, geen geldprobleem.
6. **Toolchain-compatibiliteit (middel):** Kotlin 2.4.21 + CMP 1.13.0 (gebouwd op 2.4.20) + AGP 9.5 + Room KMP/KSP: de combinatie is niet door mij gebouwd; de walking skeleton toetst dit als eerste.
7. **Gzip, `String.format` en dergelijke:** kleine Native-gaten (zie 9a); Okio en `formatFixed` dekken de bekende.

Alle eerdere open vragen zijn beantwoord; zie **Besluiten** hierboven.
