# Wijzigingen

Alle noemenswaardige wijzigingen per versie, van de laatste commit (0.4.1) tot 0.6.0. De tussenversies 0.5.0 en 0.5.1 zijn niet apart
uitgebracht; ze staan hier samen onder 0.5.x, ingedeeld naar de fase-notities in `docs/`.

## 0.6.0 (testversie voor de coach)

### Bediening en uiterlijk (opknapbeurt)
- Startscherm met de drie standen **Live**, **Opname analyseren** en **Analyse**, met rechtsboven **Instellingen** en **Hulp en over**.
- Nieuw: **Instellingen** (GPU/CPU voor de pose-herkenning, standaardlengte van de roeier voor nieuwe analyses, standaard spoor-modus). Alleen
  bestaande instellingen zijn hierheen verhuisd; lens, 4K, stabilisatie en auto-zoom blijven bij Live omdat ze van de camera afhangen.
- Nieuw: **Hulp en over** met korte camera-tips, wat de banden, stippen en het teken ≈ betekenen, de versie en een link naar de
  privacyverklaring (het adres is voorlopig tot de site live staat).
- Eén kaartstijl overal (afgeronde hoeken, dunne rand), één typeschaal, vaste knopstijl (gevuld voor de hoofdactie, omrand voor de rest),
  terugpijl en titel boven elk scherm, chips die nooit afbreken, knoppen en pictogrammen van minstens 48 dp met inhoudsbeschrijving.
- Terug verliest geen werk: een lopende analyse vraagt eerst om bevestiging, een lopende live-opname wordt eerst gestopt en bewaard,
  een klaar resultaat staat al in de lijst Analyse.
- Het keuzescherm van een opname werkt ook liggend (beeld links, keuzes rechts) en houdt de startknop altijd in beeld.
- Alle teksten van de schermen staan in `strings.xml` (Nederlands).

### Kleine verbeteringen
- Ploegscherm: de kant van de riem (bakboord of stuurboord) van een plaats is te wisselen; de app rekent dan alleen de kern opnieuw uit de bewaarde
  gegevens, de video wordt niet opnieuw geanalyseerd.
- PDF: de eenheid op de y-as van de O-diagrammen overlapt niet meer met de aslabels (vooral zichtbaar op de kleine grafieken per plaats).
- Lijst Analyse: **Alles wissen** met bevestiging (de video's zelf blijven staan).

### Bovenaanzicht met een drone (experimenteel)
- Kijkhoekkeuze in het keuzescherm, voorcontrole (bij "onzeker" worden geen hoeken getoond), resultaatscherm met riemhoekgrafiek, catch,
  finish en boog per riem, koersvastheid en een PDF-rapport. Alleen een skiff recht van boven op ongeveer 19 px/m geeft bruikbare hoeken (zie `docs/fase-5b-drone.md`).

### Website en Play Store
- Website `website/` (Nuxt, statisch, Nederlands): home, schermafbeeldingen, hulp, privacyverklaring. Lokaal op http://127.0.0.1:5175, nog niet uitgerold.
- Play Store-voorbereiding: release-build met R8 en ondertekening, launcher-icoon, geen `INTERNET`-machtiging, Data safety-antwoorden, store-teksten en
  checklist voor de coach (`docs/play-store/`).

## 0.5.x

### Ploeganalyse (fase 5a en 5c)
- Boottype 1x, 2x, 4x en boordroeien (2-, 4-, 4+, 8+) met de kant van de riem per plaats; de app stelt de plaatsen voor, de coach bevestigt.
- Elke roeier los gevolgd en geanalyseerd; ploegscherm met de tijdlijn per haal (catch en finish t.o.v. de slag, banden van 50 en 100 ms) en een kaart per plaats.
- **Uitlichten** van één roeier (volle kleur, dikke lijn; de rest grijs), ook in de video.
- **Lichaam-timing per segment** (benen, rug, armen), **O-diagram per roeier** t.o.v. de slag en **web per roeier**.
- **Referentie**: de slag of het ploeggemiddelde.
- Uitspraken per haal zijn nooit stellig: "binnen de meetmarge" of "mogelijk".
- Ploegsessies in de database (Room-schema 3 en 4 met migraties); heropenen rekent alleen de kern.
- PDF-rapport voor de ploeg. Alles heet "lichaam/handvat-timing (geen bladmeting)".

### Weergave en kentallen
- **Spoor-modi** (Normaal, Hand, Rug) in het afspeelscherm, het ploegscherm en de gedeelde analysevideo.
- **Beenmodel**: de benen worden gemeten als heup t.o.v. het voetenbord (vast voetanker); het aandeel benen aan het eind van de slag is nog een bekende beperking.
- **Plaatsingstijd en uitdraaitijd** van het handvat als kental (altijd indicatief, ≈).
- Plausibiliteitstoets (lab en kern) en de app-test `ReportConsistencyTest` als kwaliteitspoort.

## 0.4.1
Laatste gecommitte versie: live, opname analyseren en analyse (O-diagram, web, kentallen, PDF) voor één roeier.
