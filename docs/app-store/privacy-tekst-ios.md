# Voorstel: aanvulling op de privacyverklaring voor iOS

> **Let op:** deze tekst veronderstelt dat de iPhone-app niets naar Google stuurt. Dat is nu niet waar (MediaPipe-logging, zie `app-privacy.md`). Publiceer pas na een besluit.

De privacypagina https://roei-coach.nl/privacy/ (`website/i18n/nl.ts`, sectie `privacy`) is voor Android geschreven. Voor de App Store moet de pagina ook iOS dekken (Apple eist een privacybeleid-URL die de app beschrijft). Dit document bevat voorgestelde teksten; `website/` is in een andere sessie in beheer, dus de eigenaar laat dit daar verwerken. Nederlands, in dezelfde stijl als de bestaande tekst. Per onderdeel staat welk veld in `nl.ts` het raakt.

## 1. In het kort (`privacy.summary`): vervang de derde bullet

Bestaand: "De app heeft geen internetmachtiging en kan dus zelf geen verbinding maken. ..."

Voorstel:

> De Android-app heeft geen internetmachtiging; de iPhone-app maakt zelf geen netwerkverbindingen (iOS kent zo'n machtiging niet). Beide sturen niets naar ons of naar derden. Iets verlaat je toestel alleen als jij in het deelmenu kiest om het te delen.

Voeg bovenaan toe (of in `versionNote`): "Deze verklaring geldt voor de Android-app (Google Play) en de iPhone-app (Apple App Store)."

## 2. Machtigingen (`privacy.permissions`): nieuwe kolom of regels voor iOS

Voorstel voor aangepaste teksten (iOS-tekst tussen haakjes toevoegen aan de bestaande regels, of een aparte tabel "iPhone"):

| Machtiging | Waarvoor | Waar blijven de gegevens |
|---|---|---|
| Camera | Live beeld met skelet en opnemen van video. | Het beeld wordt op je iPhone geanalyseerd. Een opname wordt in de eigen opslag van de app bewaard en, als je dat toestaat, ook als kopie aan je Fotobibliotheek toegevoegd. |
| Microfoon | Alleen om het geluid mee op te nemen als je een video opneemt. De app analyseert geen geluid. Je mag weigeren: de opname heeft dan geen geluid. | Het geluid zit in de opgenomen video op je iPhone. Alleen tijdens het opnemen. |
| Locatie, tijdens gebruik van de app | Snelheid en splittijd per 500 m tijdens een live-sessie. Alleen terwijl de app open is: de app vraagt nooit locatie op de achtergrond. | De gps-punten van een sessie worden met de sessie op je iPhone bewaard. Locatie komt van iOS (Corelocation) op je toestel en wordt nergens heen gestuurd. |
| Bluetooth | Alleen in de Ergometer-stand: zoeken naar en verbinden met een Concept2 PM5 of een WaterRower, om de gegevens van de ergometer (kracht, vermogen, tempo) naast de video te leggen. De app gebruikt Bluetooth niet om je locatie te bepalen en niet op de achtergrond. | De gegevens blijven op je iPhone. |
| Foto's (alleen toevoegen) | Na een live-opname voegt de app de video toe aan je Fotobibliotheek, zodat je hem makkelijk kunt delen of terugvinden. De app krijgt alleen toestemming om toe te voegen en leest niets uit je bibliotheek. Weiger je, dan blijft de opname in de app. | De video komt in Foto's op je iPhone; er wordt niets verzonden. |
| Video uit je bibliotheek | Voor "Opname analyseren" kies je zelf een video met de systeemkiezer van iOS. De app vraagt geen toegang tot je hele fotobibliotheek en krijgt alleen de video die je kiest. | De app maakt een kopie van die video in de eigen opslag, zodat de analyse en de speler hem later kunnen terugvinden. Verwijder je de app, dan verdwijnt de kopie. |

## 3. Welke gegevens ontstaan op je toestel (`privacy.dataItems`): iOS-variant

> Op de iPhone staat alles in de eigen opslag van de app (niet in Bestanden; een kopie van live-opnames kan, met jouw toestemming, ook in Foto's staan): video-opnames van live-sessies, het begeleidende bestand met de analysegegevens, de sessies in een lokale database en, bij een ergometer, de ruwe berichten van de ergometer. Die opslag maakt deel uit van de gewone iOS-back-up van je toestel (iCloud-back-up of een back-up via een computer, als je die zelf hebt aangezet). Die back-up beheert Apple; wij hebben er geen toegang toe. Verwijder je de app, dan verdwijnen de sessies, de video-opnames en de andere bestanden van de app van je iPhone.

(Technische noot voor de eigenaar: alleen de kopie van een video die je uit je bibliotheek kiest is in de code uitgesloten van de back-up (`VideoPickerIos.kt`); de database en de opnames van de Live-stand niet. De tekst hierboven is daarom bewust algemeen. Wil je iets stelligers beloven, laat dan eerst de opname-map uitsluiten van de back-up: dat is een kleine codewijziging, buiten stap 9e.)

## 4. Pose-herkenning (`privacy.onDevice`): één zin aanpassen

Bestaand: "... ook zonder internet (de app heeft de Android-machtigingen voor internet en netwerkstatus niet)."

Voorstel: "... ook zonder internet (de Android-app heeft de machtigingen voor internet en netwerkstatus niet; de iPhone-app gebruikt het netwerk niet)."

## 5. Delen (`privacy.sharing`)

Voeg toe: "Op de iPhone gebeurt dit via het deelmenu van iOS (bijvoorbeeld AirDrop, Berichten, Mail of Bestanden)."

## 6. Apple (nieuw kopje "Apple App Store en TestFlight")

> **Apple App Store en TestFlight.** De iPhone-app wordt verspreid via de Apple App Store en TestFlight. Apple verzamelt als beheerder van de App Store eigen gegevens, zoals je downloads en eventuele crashrapporten als je in iOS "Deel analyses met ontwikkelaars" hebt aangezet, en geeft ons daarvan alleen samengevatte statistieken in App Store Connect. Daarvoor geldt de privacyverklaring van Apple. Roei-coach zelf verzamelt niets en bevat geen analyse- of advertentiediensten.

Zo staat het ook in het App Privacy-antwoord ("Data Not Collected"): gegevens die Apple zelf verzamelt, tellen niet mee voor het label van de app.

## 7. Wat er NIET verandert

Kopje "Mensen in beeld", "Kinderen", "Geen tracking", de website-secties en "Je rechten en vragen" gelden voor beide apps. In "Je rechten" noemt de tekst map-namen van Android (Movies/Roei-coach en Documents/Roei-coach): schrijf daar "op Android" bij en voeg voor iPhone toe: "Op de iPhone wis je een sessie in de app of verwijder je de app; dan verdwijnen ook de video's en bestanden van de app."

## 8. Titel van de verklaring en `seoDescription`

`seoDescription`: "Welke gegevens de Roei-coach-app (Android en iPhone) gebruikt (camera, microfoon, locatie, Bluetooth voor een ergometer) en waarom: alles blijft op je toestel."
