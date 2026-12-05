# YouTube-upload van de uitlegvideo's

Korte handleiding voor het uploaden van de vier video's in YouTube Studio. Alle bestanden staan klaar; alleen plakken en kiezen.

## Voorbereiding

1. Open de map in Windows Verkenner:
   `\\wsl.localhost\Ubuntu\home\developer\projects\roei-coach\tools\video\out\youtube\`
2. Daarin staan vier mappen, elk met dezelfde zes bestanden:

| Bestand | Gebruik |
|---|---|
| `video.mp4` | de video |
| `thumbnail.jpg` | miniatuur (1280x720) |
| `ondertitels.nl.srt` | Nederlandse ondertitels (met timing) |
| `titel.txt` | titel om te plakken |
| `beschrijving.txt` | beschrijving om te plakken |
| `tags.txt` | tags, kommagescheiden |

3. Eenmalig: maak in YouTube Studio (Inhoud > Afspeellijsten > Nieuwe afspeellijst) de afspeellijst **Roei-coach uitleg**. Je kunt hem ook tijdens de eerste upload aanmaken.
4. Upload de video's in de volgorde 1 tot en met 4, zodat de afspeellijst vanzelf goed staat.

In de beschrijving staat de zin "De app komt binnenkort in de Google Play Store; volg roei-coach.nl." Er staat bewust geen markering in de plakklare tekst. Zodra de app in de Play Store staat, vervang je later deze zin door de Play-link (zie "Daarna").

## De video's

| Nr | Map | Titel | Duur |
|---|---|---|---|
| 1 | `1-roei-coach-in-het-kort` | Roei-coach: roeitechniek analyseren met je telefoon (gratis) | 0:48 (promo, geen hoofdstukken) |
| 2 | `2-opname-analyseren` | Roei-coach: een opname analyseren, stap voor stap | 2:43 |
| 3 | `3-o-diagram-lezen` | Het O-diagram lezen: wie doet wanneer werk in de haal? | 1:50 |
| 4 | `4-onder-de-motorkap` | Onder de motorkap van Roei-coach: hoe de app van video naar cijfers komt | 3:45 |

Paden, bijvoorbeeld voor video 1:
`\\wsl.localhost\Ubuntu\home\developer\projects\roei-coach\tools\video\out\youtube\1-roei-coach-in-het-kort\video.mp4` (idem `thumbnail.jpg`, `ondertitels.nl.srt`, enzovoort). De mapnamen voor de andere video's staan in de tabel.

## Stappen per video

Klik in YouTube Studio rechtsboven op **Maken > Video's uploaden** en sleep `video.mp4` erin. Dan, voor elke video:

1. **Titel**: plak de inhoud van `titel.txt`.
2. **Beschrijving**: plak de inhoud van `beschrijving.txt`. De hoofdstukken (video 2, 3 en 4) staan al in de beschrijving; YouTube herkent ze aan de tijden.
3. **Miniatuur**: Miniatuur > Miniatuur uploaden > `thumbnail.jpg`.
4. **Afspeellijst**: kies **Roei-coach uitleg**.
5. **Publiek**: kies **Nee, niet specifiek voor kinderen gemaakt**. Laat de leeftijdsbeperking op nee.
6. **Meer opties** (Meer weergeven):
   - **Tags**: plak de inhoud van `tags.txt`.
   - **Taal van de video**: Nederlands.
   - **Categorie**: voorstel **Sport** (de video's gaan over sporttechniek). Alternatief: Wetenschap en technologie; kies dat alleen als je vooral de techniek van de app wilt benadrukken.
   - **Opmerkingen**: voorstel **aan, met de moderatie "Basis"** (mogelijk ongepaste opmerkingen worden vastgehouden ter beoordeling), zodat je vragen van coaches krijgt zonder spam. Wil je geen onderhoud, zet ze dan uit.
   - Betaalde promotie en gewijzigde inhoud: nee.
7. **Ondertitels**: kies bij Meer opties Ondertiteling > Bestand uploaden > **Met timing** > `ondertitels.nl.srt`. Taal: Nederlands.
8. **Videoelementen**: eindscherm en kaarten zijn niet nodig (de video heeft zelf een eindkaart).
9. **Zichtbaarheid**: kies zelf, een van beide:
   - eerst **Verborgen** (niet-vermeld), de video bekijken met ondertitels en hoofdstukken, en later in Studio op **Openbaar** zetten;
   - of direct **Openbaar**.
   Voor de promo (video 1) geldt: de Play Console accepteert openbaar of niet-vermeld, dus "Verborgen" is hier genoeg tot de Store-vermelding live gaat.
10. Controleer in de gepubliceerde video of de hoofdstukken verschijnen onder de tijdlijn (video 2, 3 en 4).

## Per video aandachtspunten

- **Video 1**: toont PM5 en WaterRower (demo-data). De beschrijving noemt dat en de disclaimer richting Concept2 en WaterRower al.
- **Video 2**: eerste hoofdstuk op 0:00, daarna 7 hoofdstukken.
- **Video 3**: de voorbeeldschema's zijn getekend, niet gemeten; dat staat in de beschrijving.
- **Video 4**: toont ook PM5 en WaterRower (demo-data), met dezelfde disclaimer.
- In elke beschrijving staat dat gezichten onscherp zijn gemaakt; de beelden zijn al onscherp in de MP4.

## Daarna

1. **Play Console**: kopieer de YouTube-URL van video 1 (de promo) en vul die in bij Store-aanwezigheid > Hoofdvermelding > **Video**. Zie `docs/play-store/store-listing.md`, sectie "Promo-video (YouTube)", waar de regel `[YOUTUBE-URL LATER]` staat; vervang die daar ook door de echte URL.
2. **Play-link**: zodra de app in de Play Store staat, voeg de link toe aan de beschrijvingen (vervang de zin "De app komt binnenkort in de Google Play Store; volg roei-coach.nl." door de link) via YouTube Studio > Inhoud > video > Bewerken.
3. **Website (niet nu)**: de videopagina https://roei-coach.nl/video/ speelt de MP4's zelf af. Eventueel later YouTube-links toevoegen.

## Opnieuw genereren

```sh
node tools/video/build.mjs thumbs     # thumbnails
node tools/video/build.mjs youtube    # titels, beschrijvingen, tags, ondertitels, video
```

De teksten staan in `tools/video/youtube.json` (niet in de map `out/`, die buiten git valt); daar staat ook de markering `[PLAY-LINK LATER]`. Pas daar aan en draai `youtube` opnieuw; dat controleert ook de lengtes en hoofdstukregels.
