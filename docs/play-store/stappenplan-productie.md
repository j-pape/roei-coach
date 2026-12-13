# Stappenplan: Roei-coach 1.0.1 voor het eerst publiek in Google Play

Opgesteld op 2026-12-13. Uitgangssituatie: 1.0.1 (versionCode 1000100) staat in de interne testtrack en is door de coach op zijn telefoon getest. Er is nog nooit iets in productie gezet. Google wijzigt de Console regelmatig: namen van menu's kunnen iets afwijken.

Bronnen in deze map: `store-listing.md` (teksten, doelgroep, contentrating), `data-safety.md` (gegevensbeveiliging, machtigingen), `releasenotes-1.0.1.md` (Wat is er nieuw), `assets/` (icoon, feature graphic, schermafbeeldingen).

Doorlooptijd: met een gesloten test (fase B) **minimaal 3 tot 4 weken** (14 dagen testen, tot 7 dagen beoordeling van de toegang tot productie, daarna de beoordeling van de release). Zonder gesloten test enkele dagen.

---

## Fase A: voorbereiden (een avond)

### A1. Welk soort account heb je?
- [ ] Play Console > **Instellingen > Ontwikkelaarsaccount > Accountgegevens**: persoonlijk of organisatie, en wanneer aangemaakt.
- [ ] Open het **Dashboard** van Roei-coach. Staat er een blok **"Toegang tot productie aanvragen"** met voorwaarden (12 testers, 14 dagen)? Dan moet je fase B doen.
  - Persoonlijk account aangemaakt na 13 november 2023: fase B is verplicht.
  - Ouder account of organisatie: de Productie-track is meteen beschikbaar; sla fase B en C over.

### A2. App-content invullen (Beleid en apps > App-content)
Alles moet op "Voltooid" staan voordat je buiten de interne test kunt publiceren.
- [ ] **Privacybeleid:** `https://roei-coach.nl/privacy` (controleer even in de browser dat de pagina live is).
- [ ] **Advertenties:** de app bevat geen advertenties.
- [ ] **App-toegang:** "Alle functionaliteit is beschikbaar zonder speciale toegang". Zet bij de instructies (als de Console die vraagt):
  > Geen account nodig. De Ergometer-stand werkt met een Concept2 PM5 of WaterRower via Bluetooth. Zonder apparaat: Instellingen > Ergometer > "Demo-ergometers tonen" aanzetten; dan verschijnen een gesimuleerde PM5 en WaterRower.
- [ ] **Contentrating:** vragenlijst invullen volgens de tabel in `store-listing.md` (alles "nee"); verwachte uitkomst PEGI 3.
- [ ] **Doelgroep en inhoud:** alleen 18 jaar en ouder; niet aantrekkelijk voor kinderen.
- [ ] **Nieuws-app, overheidsapp, financiele functies, COVID-19:** nee.
- [ ] **Gezondheid:** "geen gezondheidsfuncties" (zie `store-listing.md`). Twijfel je omdat de app over sport gaat: de app meet geen gezondheids- of lichaamsgegevens en koppelt niet met Health Connect; het antwoord verandert niets aan de gegevensbeveiliging.
- [ ] **Advertentie-ID:** nee, de app gebruikt het niet.
- [ ] **Gegevensbeveiliging:** volgens `data-safety.md`: de app verzamelt en deelt **geen** gegevens. Vul het formulier in en dien het in.

### A3. Vermelding (Groeien > Store-aanwezigheid > Hoofdvermelding)
- [ ] App-naam, korte beschrijving en volledige beschrijving uit `store-listing.md` (versie 1.0.1).
- [ ] App-icoon: `assets/icon-512.png`. Feature graphic: `assets/feature-graphic-1024x500.png`.
- [ ] Telefoonschermafbeeldingen uit `assets/screenshots/`: **02 tot en met 05** zijn actueel. **01** (versie 0.6.1, oude Live-tekst, geen Ergometer-knop) en **06** (grafiek "Elleboog", sinds 0.7.1 weg) zijn verouderd: weglaten of eerst vervangen. Minimaal 2 schermafbeeldingen zijn verplicht.
- [ ] Controleer dat de getoonde mensen toestemming hebben gegeven (hoofden zijn vervaagd).
- [ ] **Store-instellingen:** app (geen game), categorie **Sport**, contact-e-mail en website `https://roei-coach.nl`.
- [ ] Opslaan.

---

## Fase B: gesloten test (alleen als A1 dat zegt; 14 dagen)

Eis van Google: minimaal **12 testers** die **14 dagen aaneengesloten** aangemeld zijn voor een gesloten test. Neem er **15 tot 20**: valt er iemand af, dan zak je anders onder de 12.

### B1. Testers verzamelen
- [ ] Vraag leden en coaches van de vereniging met een Android-telefoon en een Google-account (Gmail-adres of een adres dat aan een Google-account hangt).
- [ ] Maak een **Google Group** (groups.google.com, bijvoorbeeld "roei-coach-testers") of een e-maillijst in de Console. Een Google Group is makkelijker: nieuwe testers voeg je daar toe zonder de Console.

### B2. Gesloten test aanmaken
- [ ] **Testen en releasen > Testen > Gesloten testen**: gebruik de standaardtrack ("Alfa") of maak er een.
- [ ] Tabblad **Testers**: voeg de Google Group of de e-maillijst toe. Vul een feedbackadres of -URL in.
- [ ] Tabblad **Landen/regio's**: minstens Nederland (en België als je dat wilt).
- [ ] Ga naar **Intern testen**, open release 1.0.1 en kies **Release promoveren > Gesloten testen** (dezelfde AAB, niet opnieuw uploaden).
- [ ] Releasenaam `1.0.1`, releasenotes uit `releasenotes-1.0.1.md`.
- [ ] **Release beoordelen > Uitrol naar gesloten test starten.** De eerste gesloten release gaat door de beoordeling van Google (meestal binnen enkele dagen; bij een nieuwe app soms langer).

### B3. Testers aanmelden
- [ ] Na goedkeuring: kopieer de **aanmeldlink** (tabblad Testers, "Deelnemen via internet") en stuur die naar de testers met deze uitleg:
  1. Open de link op je telefoon of computer, ingelogd met het Google-account dat op de lijst staat.
  2. Tik op **Word tester**.
  3. Installeer Roei-coach via de link naar Google Play.
  4. **Blijf 14 dagen aangemeld**: niet afmelden en de app niet verwijderen. Gebruik de app gerust en meld wat je opvalt.
- [ ] Het Dashboard toont hoeveel testers aangemeld zijn en hoeveel dagen al voorbij zijn. Controleer dat het er minstens 12 zijn.

### B4. Tijdens de 14 dagen
- [ ] Houd kort bij: hoe je testers hebt geworven, welke feedback je kreeg en wat je daarmee deed. Google vraagt dit bij de aanvraag (fase C).
- [ ] Vind je een fout: meld het, dan komt er een PR en een nieuwe build (1.0.2 of een herbouw van 1.0.1). Upload die naar de gesloten test; de testers blijven aangemeld.
- [ ] Bekijk **Kwaliteit > Android vitals** op crashes.

---

## Fase C: toegang tot productie aanvragen (na 14 dagen)

- [ ] **Dashboard > Toegang tot productie aanvragen** (de knop wordt actief als aan de voorwaarden is voldaan).
- [ ] Beantwoord de vragen eerlijk en concreet, bijvoorbeeld:
  - *Hoe heb je testers geworven?* Leden en coaches van de roeivereniging, via een Google Group.
  - *Hoe gebruikten ze de app?* Live op het water met gps, analyse van opnames, ergometer (PM5/WaterRower), pdf-rapport delen.
  - *Welke feedback kreeg je en wat heb je veranderd?* Volgens je notities uit B4.
  - *Waarom is de app klaar voor productie?* Getest op meerdere telefoons, geen crashes in Android vitals, de functies werken zonder internet en zonder account.
- [ ] Indienen. Beoordeling: meestal binnen 7 dagen. Bij een afwijzing staat erbij wat er moet gebeuren (vaak: langer of met meer testers testen).

---

## Fase D: publiceren in productie

- [ ] (Aanrader) **Publicatieoverzicht > Beheerde publicatie** aanzetten: na goedkeuring bepaal jij zelf het moment waarop de app live gaat.
- [ ] **Testen en releasen > Productie > Landen/regio's:** kies de landen (bijvoorbeeld Nederland en België, of alle landen; de app is alleen in het Nederlands).
- [ ] Ga naar **Gesloten testen** (of Intern testen), open release 1.0.1 en kies **Release promoveren > Productie**.
- [ ] Releasenaam `1.0.1`, releasenotes uit `releasenotes-1.0.1.md`.
- [ ] **Release beoordelen.** Los de waarschuwingen op die de Console toont; fouten (rood) moeten weg, waarschuwingen (geel) mogen blijven als je ze begrijpt.
- [ ] Gefaseerde uitrol is optioneel (bijvoorbeeld eerst 20%, later 100%). Bij een eerste release met weinig gebruikers kan 100% gewoon.
- [ ] **Uitrol naar productie starten.** Beoordeling: enkele uren tot enkele dagen.
- [ ] Na goedkeuring (met beheerde publicatie): **Publicatieoverzicht > Wijzigingen publiceren**.

---

## Fase E: na de publicatie

- [ ] Zoek "Roei-coach" in Google Play op je telefoon en controleer de vermelding, schermafbeeldingen en installatie.
- [ ] Kopieer de Play Store-URL (`https://play.google.com/store/apps/details?id=nl.roeicoach`).
- [ ] Website bijwerken (`website/i18n/site.ts`: `playStoreUrl`, `appVersion`, `privacyUpdated`) en opnieuw uitrollen: in een aparte website-sessie.
- [ ] De gesloten test mag blijven bestaan voor volgende testversies.
- [ ] Houd de eerste weken **Android vitals** en de recensies in de gaten.
- [ ] Een volgende versie altijd met een hogere `versionName` (zie `release-bouwen.md`); eerst naar Intern testen, dan promoveren.
