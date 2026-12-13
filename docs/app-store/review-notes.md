# Notities voor de App Review


Plak het blok "Notes" hieronder (Engels, want de beoordelaar leest Engels) in App Store Connect, versiepagina, sectie **App Review Information** > **Notes**. Daar vul je ook contactgegevens in (naam, telefoonnummer, e-mail: verplicht en alleen voor Apple zichtbaar).

- **Sign-in required:** uitvinken. De app heeft geen account en geen inlog.
- **Demo-account:** niet van toepassing.
- Bijlage: niet nodig. Wil je het de beoordelaar makkelijk maken, voeg dan een korte schermopname toe van de ergometer-demo (kan met de iPhone zelf: Controlecentrum > opnemen).

## Notes (plakken)

```
Roei-coach is a free tool for rowing coaches. It analyses rowing technique from video on the device. There is no account, no sign-in, no ads, no in-app purchases and no tracking. The app makes no network connections and collects no data; everything (video, pose detection with the bundled MediaPipe model, sessions, reports) stays on the device. Nothing leaves the device unless the user taps Share.

You do not need a boat or a rowing machine to review the app.

1. Analyse a video (no special equipment): Home > "Opname analyseren" > "Video kiezen". Pick any video from the photo library that shows a person in side view (a person walking or exercising is fine; a rowing video is not required). Tap the person, then the app analyses the whole video and shows the player with the skeleton overlay. No photo library permission dialog appears: the app uses the system picker (PHPicker) and only receives the video the user picks. Saved analyses are listed under Home > "Analyse"; a PDF report can be shared from there.

2. Ergometer without hardware: Home > "Ergometer". The Bluetooth ergometer feature needs a Concept2 PM5 or a WaterRower, which you probably do not have. The demo ergometers are hidden by default: first open Home > "Instellingen" (Settings) and switch on "Demo-ergometers tonen" (card "Ergometer"). Then go back to Home > "Ergometer", choose "Demo PM5 (demo)" and tap "Verbind met de demo": the app then connects to a built-in simulated PM5 that produces strokes and force curves, and nothing uses Bluetooth. "Verder naar de camera" opens the camera with the ergometer overlay (this asks for camera permission). The real Bluetooth scan ("Zoek apparaten") shows the Bluetooth permission dialog and only looks for Concept2 PM5 and FTMS rowers; it does nothing without such a device.

3. Live camera: Home > "Live". Point the camera at a person, tap the person in the image, and the app follows them and shows a skeleton and a stroke-rate counter. The red button records a video (with sound) to the app's own storage and, if the user allows add-only Photos access, also saves a copy to the Photos library. The screen turns to landscape on purpose; the rest of the app is portrait.

Why each permission is needed (all texts are in Dutch, the app is Dutch):
- Camera: live video with skeleton and stroke rate, and recording a session. Used only on the Live and Ergometer camera screens.
- Microphone: only to record sound together with a session video. The app does not analyse sound. The user may refuse; the recording then has no sound.
- Location (When In Use only): speed and split time per 500 m while the Live screen is open. The user may refuse; the app then works without speed. No background location, no background modes.
- Bluetooth: only on the Ergometer screen, only to connect to a Concept2 PM5 or WaterRower that the user selects. Bluetooth is not used to determine location and not in the background.
- Photos (add only): after a Live recording the app saves the video to the user's Photos library. This asks for add-only access (NSPhotoLibraryAddUsageDescription); the app never reads the library. Refusing does not stop the recording, the video stays in the app. Choosing a video to analyse needs no permission (system picker).

Third-party code: MediaPipe Tasks Vision (Google, Apache 2.0, pose landmarker models bundled in the app, nothing is downloaded). The app is not affiliated with Concept2 or WaterRower; their names are only used to say which machines the app works with. The app uses standard Apple encryption only (ITSAppUsesNonExemptEncryption = NO).

The app is for iPhone only, Dutch language only. The numbers are estimates from phone video and are not medical or health measurements.
```

## Waarom deze tekst (voor jou)

- **Geen inlog:** de grootste reden voor afwijzing van apps met speciale hardware is dat de beoordelaar de functie niet kan proberen (richtlijn 2.1, volledigheid). Daarom staat de demo-ergometer vooraan, met de exacte knopnamen uit de app (let op: de demo staat standaard uit en moet in Instellingen worden aangezet, zie "Demo-ergometers tonen").
- **Foto's (alleen toevoegen):** `NSPhotoLibraryAddUsageDescription` staat in `iosApp/Info.plist` (PR #29, samengevoegd): Live-opnames worden na toestemming als kopie in Foto's bewaard; de app leest de bibliotheek niet.
- **Machtigingen:** richtlijn 5.1.1 eist dat elke vraag naar toegang een duidelijke reden heeft en dat de app ook werkt als je weigert. Dat klopt hier: zonder microfoon is de opname stil, zonder locatie ontbreekt de split, zonder Bluetooth werkt de rest.
- **Bluetooth zonder apparaat:** de simulatie (demo) gebruikt geen Bluetooth; alleen "Zoek apparaten" doet dat. Zonder PM5 in de buurt toont de app na 15 s dat er niets gevonden is.
- **Video's van mensen:** de beoordelaar kan zijn eigen video kiezen. Er zit bewust geen echte roeivideo in de repository of de app (geen foto's of video's van echte mensen in git).
- **Camera in de review:** de Live-stand werkt alleen goed met een persoon op ongeveer 5 tot 20 m in beeld; een beoordelaar die zich voor de camera zet krijgt wel een skelet, maar de melding "Roeier te klein in beeld" kan verschijnen. Dat is geen fout.
