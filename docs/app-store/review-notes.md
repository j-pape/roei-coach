# Notities voor de App Review


Plak het blok "Notes" hieronder (Engels, want de beoordelaar leest Engels) in App Store Connect, versiepagina, sectie **App Review Information** > **Notes**. Daar vul je ook contactgegevens in (naam, telefoonnummer, e-mail: verplicht en alleen voor Apple zichtbaar).

- **Sign-in required:** uitvinken. De app heeft geen account en geen inlog.
- **Demo-account:** niet van toepassing.
- **Bijlage: schermopname, verplicht gebleken.** Apple vroeg er bij de eerste indiening van 1.0.1 om (richtlijn 2.1, "Information Needed", december 2026). Zie "Schermopname voor Apple" hieronder.
- **Lengte:** het veld Notes is beperkt tot 4000 tekens. Het blok hieronder **vervangt** de oude notitie; plak het er niet onder, want samen past het niet.

## Notes (plakken)

```
Roei-coach: rowing technique analysis from video, on the device. Numbers follow the questions of App Review (guideline 2.1).

1. SCREEN RECORDING
See the recording attached in App Review. The app has no account, no login, no user-generated content shared between users and no paid features.

2. PURPOSE AND AUDIENCE
A free tool for rowing coaches and rowers. The coach films a rower; the app draws the rower's skeleton, counts the stroke rate and shows whether the stroke is built up in the right order (legs, back, arms). It gives technique feedback from ordinary phone video, without sensors or frame-by-frame review.

3. HOW TO USE THE MAIN FEATURES (no login, no boat, no rowing machine needed)
a) Analyse a video: Home > "Opname analyseren" > "Video kiezen". Pick any video with a person in side view (rowing is not required). Tap the person; the app analyses the video and opens the player with skeleton and charts. Saved analyses are under Home > "Analyse", with a PDF report to share.
b) Ergometer without hardware: Home > "Instellingen" > switch on "Demo-ergometers tonen". Then Home > "Ergometer" > "Demo PM5 (demo)" > "Verbind met de demo": a simulated rowing machine, no Bluetooth used. "Verder naar de camera" opens the camera with the ergometer data. "Zoek apparaten" scans for a real Concept2 PM5 or WaterRower.
c) Live camera: Home > "Live". Point the camera at a person and tap them: skeleton and stroke rate appear. The red button records. This screen is landscape on purpose; the rest is portrait.

4. EXTERNAL SERVICES
None. The app makes no network connections and collects no data: no server, analytics, authentication, payments or cloud AI. Pose detection runs on the device with Google MediaPipe Tasks Vision (Apache 2.0); the models are bundled. Data leaves the device only when the user taps Share.

5. REGIONS
The app works the same in all regions. The interface is in Dutch only. iPhone only.

6. REGULATED INDUSTRY / PROTECTED MATERIAL
Not applicable. Not a medical or health app; the numbers are estimates from video. Concept2 and WaterRower are named only to say which machines work with the app; there is no affiliation.

7. IN-APP PURCHASE
None. No purchases, subscriptions or ads.

PERMISSIONS (the app keeps working if the user refuses one, without that feature)
- Camera: Live and Ergometer camera screens only.
- Microphone: sound in the recorded video; not analysed.
- Location (When In Use): speed and split per 500 m on the Live screen; never in the background.
- Bluetooth: only to connect to the rowing machine the user selects.
- Photos (add only): saves a copy of a Live recording. The app never reads the library; choosing a video uses the system picker.

Encryption: standard Apple encryption only (ITSAppUsesNonExemptEncryption = NO).
```

## Schermopname voor Apple

Eisen van Apple: opgenomen op een echt toestel met de nieuwste iOS, beginnend bij het starten van de app, met het normale gebruik. Zet de opname aan via het Bedieningspaneel en neem op met de build die je indient.

1. App starten vanaf het beginscherm.
2. "Opname analyseren": video kiezen, op de roeier tikken, speler met skelet, grafieken en rapport tonen.
3. "Live": camera op een persoon richten, aantikken, kort opnemen.
4. "Instellingen": "Demo-ergometers tonen" aan; daarna "Ergometer" > "Demo PM5 (demo)" > "Verbind met de demo" > "Verder naar de camera".
5. "Analyse": de lijst met opgeslagen sessies.

Film alleen jezelf of iemand die toestemming gaf. De opname gaat alleen naar Apple en komt **niet** in deze (openbare) repository.

Stuur de opname als bijlage bij je antwoord op het bericht van Apple, met hetzelfde blok als tekst. Noem in dat antwoord ook het iPhone-model en de iOS-versie waarmee je hebt opgenomen.

## Waarom deze tekst (voor jou)

- **Zeven genummerde punten:** dit zijn de vragen die Apple bij een nieuwe app stelt (richtlijn 2.1). Staan de antwoorden al in Notes, dan hoeft de beoordelaar ze bij een volgende versie niet opnieuw te vragen.
- **Geen inlog:** de grootste reden voor afwijzing van apps met speciale hardware is dat de beoordelaar de functie niet kan proberen (richtlijn 2.1, volledigheid). Daarom staat de demo-ergometer erin, met de exacte knopnamen uit de app (let op: de demo staat standaard uit en moet in Instellingen worden aangezet, zie "Demo-ergometers tonen").
- **Foto's (alleen toevoegen):** `NSPhotoLibraryAddUsageDescription` staat in `iosApp/Info.plist` (PR #29, samengevoegd): Live-opnames worden na toestemming als kopie in Foto's bewaard; de app leest de bibliotheek niet.
- **Machtigingen:** richtlijn 5.1.1 eist dat elke vraag naar toegang een duidelijke reden heeft en dat de app ook werkt als je weigert. Dat klopt hier: zonder microfoon is de opname stil, zonder locatie ontbreekt de split, zonder Bluetooth werkt de rest.
- **Bluetooth zonder apparaat:** de simulatie (demo) gebruikt geen Bluetooth; alleen "Zoek apparaten" doet dat. Zonder PM5 in de buurt toont de app na 15 s dat er niets gevonden is.
- **Video's van mensen:** de beoordelaar kan zijn eigen video kiezen. Er zit bewust geen echte roeivideo in de repository of de app (geen foto's of video's van echte mensen in git).
- **Camera in de review:** de Live-stand werkt alleen goed met een persoon op ongeveer 5 tot 20 m in beeld; een beoordelaar die zich voor de camera zet krijgt wel een skelet, maar de melding "Roeier te klein in beeld" kan verschijnen. Dat is geen fout.
