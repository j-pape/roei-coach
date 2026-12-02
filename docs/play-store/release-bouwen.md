# Release bouwen, ondertekenen en controleren

Alles via Docker (zoals de debug-build), vanuit `android/`.

## Eenmalig: uploadsleutel maken (door de coach)

```sh
android/scripts/make-upload-key.sh
```

Vraagt naam en wachtwoord, maakt `android/signing/upload-keystore.jks` en `android/keystore.properties` (beide in `.gitignore`; niets
hiervan komt in git). **Maak een back-up van het .jks-bestand en het wachtwoord buiten de repo.** Play App Signing bewaart de
echte app-ondertekeningssleutel; deze sleutel is alleen de uploadsleutel.

Alternatief zonder bestand: omgevingsvariabelen `ROEI_KEYSTORE_FILE` (pad, absoluut in de container of relatief aan `android/`),
`ROEI_KEYSTORE_PASSWORD`, `ROEI_KEY_ALIAS`, `ROEI_KEY_PASSWORD` (de `gradle`-service in `compose.yaml` geeft ze door). Zonder
een van beide bronnen bouwt de release ongetekend (de APK is dan niet installeerbaar, de AAB niet uploadbaar).

## Bouwen

```sh
cd android
docker compose --profile build run --rm app-release     # :app:bundleRelease en :app:assembleRelease
```

- AAB (uploaden naar Play): `android/app/build/outputs/bundle/release/app-release.aab`
- APK (testen op een toestel/emulator): `android/app/build/outputs/apk/release/app-release.apk`
- R8-mapping (`mapping.txt`) zit in de AAB; Play Console gebruikt hem voor leesbare crashrapporten.
- Release-type: R8-minify en resource-shrinking aan, regels in `android/app/proguard-rules.pro`.

## versionCode en versionName

`versionName` (in `android/app/build.gradle.kts`, nu 0.6.2) is de bron; `versionCode` wordt eruit afgeleid:

`versionCode = major * 1.000.000 + minor * 10.000 + patch * 100 + herbouwnummer`

- 0.5.1 geeft 50100, 0.6.0 geeft 60000, 1.0.0 geeft 1000000.
- Het herbouwnummer (0 tot 99) is voor een tweede upload van dezelfde versie (Play weigert een versionCode die al is gebruikt): `docker compose --profile tools run --rm gradle :app:bundleRelease :app:assembleRelease -PversionBuild=1` (de `app-release`-service heeft vaste taken; een eigen opdracht vervangt ze).
- Een nieuwe upload moet altijd een hogere versionCode hebben dan alle eerdere. Elke versieverhoging van `versionName` doet dat vanzelf.
- Max. toegestaan door Play: 2.100.000.000.

## SDK-niveaus

compileSdk 37.1 (Android 17), targetSdk 37, minSdk 29. Google eist voor nieuwe apps en updates targetSdk 36 of hoger vanaf 31 augustus 2026 (zie `checklist-coach.md`), dus we zitten erboven.

## Netwerk-machtigingen verwijderd

`INTERNET` en `ACCESS_NETWORK_STATE` kwamen via bibliotheken in het manifest en zijn verwijderd (`tools:node="remove"` in `AndroidManifest.xml`).
Controle: `aapt2 dump permissions app-release.apk` toont alleen CAMERA, RECORD_AUDIO, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION,
WAKE_LOCK en de interne `nl.roeicoach.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. Zie `data-safety.md` voor de onderbouwing.
Als een toekomstige functie netwerk nodig heeft (bijvoorbeeld modeldownload): verwijder dan die regels en pas de privacyverklaring en het Data safety-formulier aan.

## Debug-functies in release

De debug-intents (`debug_video`, `debug_live_replay`, `debug_live_bench`, `debug_sessions`, `debug_crew_open`, `debug_render_pdf`, ...) en de
kopieen van rapporten en exports naar de externe app-map (`getExternalFilesDir`) controleren allemaal
`ApplicationInfo.FLAG_DEBUGGABLE`; de release-build is niet debuggable, dus ze doen niets (de code zit er wel in; dit is niet
weggecompileerd). Getest op de emulator met de release-APK: een `am start ... --es debug_video ...` start geen analyse, schrijft geen
`export/`-map en logt niets; een PDF-deling laat geen `*-rapport.pdf` in de externe app-map achter (bij de debug-build wel).
Het zijspoor van een live-opname gaat in release wel naar de app-map en `Documents/Roei-coach`: dat is een productfunctie en staat in de privacyverklaring.

## R8-test op de emulator (release-APK, getekend met een wegwerpsleutel)

Op Pixel_10 (API 37, x86_64) met de definitieve release-APK: galerij-analyse (10 halen, gelijk aan de debug-build), live met de virtuele camera en gps-mock (8,1 km/u), PDF-rapport delen, ploeganalyse 2x (2 plaatsen): geen crash en geen R8-uitzondering in logcat.
Eerste poging crashte: MediaPipe gebruikt Flogger, dat zijn aanroeper via klassenamen zoekt (`no caller found on the stack for: FluentLogger`); opgelost met de keep-regel in `proguard-rules.pro`. Voeg bij nieuwe bibliotheken altijd een release-test toe.

## 16 KB-pagina's

Gecontroleerd op de release-APK (alle ABI's: arm64-v8a, armeabi-v7a, x86, x86_64):

- `zipalign -c -P 16 -v 4 app-release.apk` geeft "Verification successful" (build-tools 37.0.0).
- ELF `LOAD`-segmenten van alle .so-bestanden (libmediapipe_tasks_jni, libimage_processing_util_jni, libsurface_util_jni, libandroidx.graphics.path) hebben uitlijning 2**14 (16384).
- RELRO-vlag niet apart gecontroleerd (alle .so-bestanden komen van recente AndroidX/MediaPipe-releases; Android Studio's APK Analyzer toont dit).
- Niet getest op een 16 KB-emulator-image (alleen x86_64 4 KB-emulator beschikbaar).
