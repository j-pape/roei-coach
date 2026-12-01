# Fase 5a: ploeganalyse ("de slag is de waarheid"): notities en metingen

> **Stand 0.5.1 (fase 5c):** de resterende wensen zijn gebouwd (uitlichten, verschillen per segment, O-diagram en web per roeier, ploeggemiddelde als referentie, boordroeien, J03-herstel, J08-meting): zie "Stap 7" onderaan. De regel hieronder beschrijft de stand van 0.5.0 en is door stap 3 en 7 achterhaald.

Status 0.5.0-dev (oud): stap 1 (schatter) en stap 2 (volgen per plaats in de galerij-analyse, debug-intent) klaar en gemeten; keuzescherm, Room 2 -> 3, ploegscherm, speler met meerdere skeletten, PDF-sectie en de app-kant van de plausibiliteitstoets zijn nog niet gebouwd.

## Stap 1: de timingschatter (lab + Kotlin in pariteit)

Ontwerp en formules: `analyse-algoritmes.md` hoofdstuk 17. Invoer voor J06: slagroeier uit `golden/J06.json` (met bootkader uit het romp-volgen), boeg uit `lab/eval/out/boeg/J06-roi.roei.json` (het oude enkelvoudige volgcamera-spoor van de boeg, 796 van 800 beelden gedetecteerd, zelfde `side` en richting), het romp-volgen van de slag voor beide plaatsen. Coach-markeringen per plaats: `groundtruth/J06.json` en `J06-boeg.json` (het verschil boeg - slag per haal is de "geannoteerde" offset; 11 halen, in 10 daarvan een meting).

### Metingen J06 (`node eval/crew-eval.mjs`, coach-markeringen of gedetecteerd+gecalibreerd: identiek)

| | catch | finish |
|---|---|---|
| halen met schatting (van 11) | 10 | 10 |
| gemeten offset, mediaan (ms; negatief = boeg eerder dan slag) | -34,7 | -29,0 |
| herhaalbaarheid: sd / p90 van \|x - mediaan\| (ms) | 22,8 / 39,2 | 15,3 / 20,0 |
| doel herhaalbaarheid (sd, p90) | <= 40 | <= 50 |
| geannoteerd verschil boeg - slag, mediaan / sd (ms) | +32,8 / 22,4 | 0,0 / 32,5 |
| nauwkeurigheid: mediaan \|gemeten - geannoteerd\| (ms) (doel <= 40) | **65,2** | **45,4** |
| p90 van die fout (ms) | 87,1 | 71,5 |
| halen binnen 50 ms ("binnen de meetmarge"), doel >= 90% | **8/10 (80%)** | 9/10 (90%) |
| stellige uitspraken (doel 0) | 0 | 0 |
| kruiscorrelatie en keerpunt eens (<= 40 ms), van 11 | 9 | 5 |
| sessie-niveau (bootstrap 90%) | n=10, mediaan -34,7 [-44,4; -29,6]: binnen de meetmarge | n=10, mediaan -29,0 [-38,5; -19,6]: binnen de meetmarge |

Synthetische toets (criterium 3), lab en Kotlin: alle zes verschuivingen (0, 10, 17, 33, 50, 100 ms) binnen 5 ms (mediaan over de halen), p90 van de absolute fout <= 8 ms bij 0,68 px meetruis. Kotlin geeft dezelfde getallen als het lab.

### Wat de metingen zeggen

- **De schatter is precies** (synthetisch +-5 ms) **en herhaalbaar** (sd 15-23 ms op echte beelden, onder de doelen). De 45-65 ms afstand tot de coach-markeringen is dus geen ruis van de schatter.
- **Systematisch verschil lichaam/handvat versus blad.** De boeg heeft in lichaam en handvat een eigen fase t.o.v. de slag: heup ca. 60 ms eerder, handvat 15-30 ms eerder, romp +-0-100 ms (verschilt per signaal en per venster), terwijl de coach de bladen bij de boeg 0-67 ms later ziet bij de catch (gemiddeld +33 ms) en gelijk bij de finish. Zo'n constante stijlverschil tussen twee roeiers (de een "hangt" langer bij de catch) is met lichaamssignalen niet van een bladverschil te scheiden. Het blijft binnen de meetmarge (50 ms), maar het kost de nauwkeurigheidstoets (criterium 5) en het deel "binnen de meetmarge" van criterium 6 (catch 80%, doel 90%: de halen 5 en 10 liggen op -73 en -85 ms, de laatste ook met een coach-verschil van 0).
- **Gevoeligheid voor de signaalkeuze.** Alleen handvat: catch -26 / finish -17 ms (beter bij de coach, maar sd 24 ms bij de catch en het handvat valt bij een slecht zichtbare pols weg); handvat + romp: catch -8 / finish -27 ms; alle drie (gekozen, handvat dubbel): -35 / -29 ms. Er is gekozen op fysisch argument (alle drie de signalen uit de opdracht, het handvat het zwaarst), niet op de laagste fout op deze ene clip: bij 11 halen en 1 boeg valt de signaalkeuze niet los te trekken van de eigenaardigheden van deze twee roeiers.
- **SPM per haal per plaats (criterium 2).** Onafhankelijke haaldetectie per plaats: verschil |slag - boeg| mediaan 0,60 spm, 4 van 11 halen binnen 0,5 (max 1,44). Uit de lags (`periode = slag + lag volgende catch - lag catch`): mediaan 0,28, 6 van 10 binnen 0,5 (max 0,96). Een verschil van 1 frame (33 ms) in de periode is bij 27 spm al 0,4 spm, en de coach-markeringen springen per haal 0-67 ms: een eis van 0,5 spm per haal ligt dus onder de beeldresolutie. Per sessie (mediaan) is het verschil klein.
- **Koppeling (criterium 2, gedeeltelijk).** Elke slag-haal (11 van 11) heeft een boeg-partner binnen +-0,4 s op catch en finish.

### Besluit van de coördinator (na stap 1)

- Criterium 5 wordt "getallen rapporteren" (geen geslaagd/gefaald). Criterium 6: 0 stellige uitspraken per haal en sessie-oordeel "binnen de meetmarge" op J06: gehaald (mediaan -34,7 / -29,0 ms, grens 60 ms). Uitsprakenbeleid: analyse-algoritmes.md 17. Optie B alleen als "consistentie" (spreiding rond de eigen mediaan), niet als correctie.
- SPM: per sessie (gemiddelde per plaats binnen 0,5 spm); verschil per haal alleen informatief.
- Uitleg voor de bijlage (gewone taal): "De app ziet het lichaam en de handen, niet de bladen. Een vast verschil kleiner dan ca. 0,1 seconde kan evengoed een verschil in hoe iemand het blad laat vallen zijn als een verschil in timing; daar doet de app daarom geen stellige uitspraak over."


## Stap 2: volgen per plaats (emulator Medium_Phone_API_37.0, debug-intent, galerij-pad)

Ontwerp: `analyse-algoritmes.md` hoofdstuk 18. Uitvoer (niet in git): `/tmp/.../scratchpad/fase5/` (`J06-crew-app.json`, `shots/crew-*.png`).

### J06, twee plaatsen (nieuw bow-spoor uit de app)

| criterium | uitkomst |
|---|---|
| 1 identiteit: wisselingen / sprongen > 1,5 T | 0 / 0 (beelden met beide plaatsen: 794; kleinste afstand > 1 T in alle) |
| detectie per plaats | slag 100% (799/799), boeg 99,4% (794/799) (doel >= 90%) |
| PCK@0,2 T schouder+heup tegen de annotaties | slag 18/32 = 56% (enkelvoudig: 18/32 = 56%, gelijk), boeg 27/44 = 61% (de PCK van de annotaties is zelf onbetrouwbaar, zie `groundtruth-formaat.md`) |
| overlay op het oog | `shots/crew-3.3s.png`, `crew-9.0s.png`, `crew-14.5s.png`, `crew-21.0s.png`: elke kleur op de eigen roeier (oranje slag, blauw boeg), geen wissel |
| 2 koppeling, SPM | 11/11 gekoppeld; gemiddelde SPM slag 27,10 / boeg 27,21 (verschil 0,11, doel <= 0,5 per sessie) |
| 7 runtime (emulator) | 2 plaatsen: 80,6 s totaal (extract 70,5 + kern 10,1); enkelvoudige analyse van dezelfde clip: 55,3 s; **1,46x** (doel <= 2,5x). De emulatortijden schommelen sterk (een eerdere run met een kapotte versie gaf 132 s extract; deze meting is de laatste, schone) |
| timing, nieuw bow-spoor | catch: n=10, mediaan -38,3 ms, sd 24,3; finish: n=11, mediaan -26,0 ms, sd 13,4; sessie "binnen de meetmarge" voor beide. Nauwelijks verschoven t.o.v. het lab met het oude bow-spoor (-34,7 / -29,0; sd 22,8 / 15,3) |

### Tussenfouten die de meting aan het licht bracht
1. Poort t.o.v. het midden van het volgkader (1,1 T): de slag viel na 12 s weg (kader loopt achter als de boot beweegt). Fix: referentie = laatst geziene positie.
2. Plaatsmodel t.o.v. het romp-volgen: bij een hull-drift van 100 px (1,7 T) weigerde het de juiste persoon; beide plaatsen kwijt vanaf 12,8 s, de slag brak af na 415 beelden (4 halen i.p.v. 11). Fix: relatief aan de slag.

### Stretch
- **J09 (2x, ver, achter riet):** beide plaatsen 99,9% gedetecteerd, 11 halen; de timing wisselt sterk (catch sd 65 ms, n=5; finish sd 36 ms, n=6) en de bootstrap-intervallen zijn breed. Met het nieuwe oordeel (`crewVerdict`: "onzeker" bij te weinig halen of spreiding > 40/50 ms) is het oordeel "onzeker" (geverifieerd, zie de rapportage).
- **J03 (4x + stuur, seeds op 4 plaatsen, start 3 s):** alle vier de plaatsen 100% gedetecteerd en 0 wisselingen/sprongen tot beeld ~196-215 (ca. 9-10 s in de clip); daarna raken alle vier **tegelijk** kwijt en breekt de slag de analyse af (60 beelden). Oorzaak niet onderzocht (gemeenschappelijk voor alle plaatsen: beeld/boot, niet de identiteit). Daardoor 2 halen per plaats, te weinig voor een timing-uitspraak; de eis "slag-detectie niet slechter dan enkelvoudig" is niet getoetst.
- **J08 (8+):** niet gemeten.

### Wat nog moet
Keuzescherm met plaatsvoorstel (kern klaar: `proposeSeats`), Room-schema 3 met een ploegsessie en een `raw.json.gz` per plaats plus migratietest, ploegscherm (tijdlijn per haal, kaart per plaats, overlay van slide/romp/handvat), speler met een skelet per plaats, PDF-sectie, de app-kant van de plausibiliteitstoets (de kern-kant staat in `CrewTest.plausibiliteitPloegJ06`), J03 na het verlies-op-10-s, J08. De drie Robolectric-tests in :app (Migration/SessionStore/ReportConsistency) kunnen in deze omgeving niet draaien (ze moeten een Maven-artefact `android-all-instrumented` ophalen); de overige 45 app-tests slagen.


## Stap 3: robuustheid, UI, opslag (0.5.0)

- **Robuustheid:** geen plaats breekt de analyse nog af (ook de slag niet in een ploeg); een kwijte plaats probeert via de identiteitspoort (1,1 T) terug te komen en het gat staat in de beelden zonder persoon. Een haal waarin een plaats minder dan 90% van de beelden gevolgd is krijgt voor die plaats "geen uitspraak" en telt niet mee in de sessie; is de slag in die haal niet gevolgd, dan geldt dat voor alle plaatsen. Dekking per plaats staat in scherm en rapport ("boeg: 85% van de video gevolgd").
- **Keuzescherm:** 1x / 2x / 4x (roeispanen uitgeschakeld: "volgt later"); na de tik op de slag stelt de app de overige plaatsen voor (`proposeSeats`, brede detectie op het getoonde beeld; geen detectie = gestippelde verwachte plek); chips per plaats om te selecteren, verplaatsen (tik), verwijderen of toe te voegen; "Analyseer ploeg" gebruikt de bevestigde markeringen, de slag is altijd de aangetikte roeier. Op J06 (beeld van 1,0 s, roeiers klein) vond de detectie geen personen; de verwachte plek van plaats 2 lag er toevallig op.
- **Opslag:** Room-schema 3 (`sessions.boatType`, tabel `seats`, een `raw.json.gz` per plaats behalve de slag die het bestand van de sessie deelt), migratie 2 -> 3 met test (`MigrationTest`); heropenen draait alleen de rekenkern (op de emulator bij J06 2x ca. 21 s direct na een installatie, anders enkele seconden).
- **Ploegscherm:** video met een skelet per plaats (dun, plaatskleur) en de lijn heup-voetenbord, tijdlijn per haal met banden (50/100 ms) en tik-om-te-springen, kaart per plaats (oordeel, catch/finish, consistentie, SPM, dekking), curven van heup/handvat/romp van alle plaatsen op één tijdas, en PDF (ploegsectie met tijdlijn per plaats en bijlage F: methode, waarom geen stellige uitspraak onder 0,1 s, label).
- **End-to-end J06 via de echte UI (emulator):** boottype 2x -> tik op de slag -> plaatsvoorstel -> "Analyseer ploeg" -> 65 s -> ploegscherm (catch 30 ms, finish 34 ms voor de slag, binnen de meetmarge; spreiding 42 ms: stabiel) -> PDF (13 pagina's, 190 kB). Screenshots in `scratchpad/fase5/ui/`.
- **Spoor-modi** (Normaal / Hand-modus / Rug-modus; `TrailMath`, `TrailTest`): speler, ploegscherm (een spoor per plaats in de plaatskleur) en de gedeelde video.

## Stap 4: benen = heup t.o.v. voetenbord (coach-verzoek)

Zie analyse-algoritmes.md 13.1. Meting van de betrouwbaarheid voor en na het uitzetten van de kniecontroles (`node eval/knee-check-impact.mjs`; "betrouwbaar" = controles gehaald en geldige handvatbaan; "in aanmerking" = ook een gemeten bootreferentie):

| clip | markeringen | halen | betrouwbaar voor / na | in aanmerking voor / na |
|---|---|---|---|---|
| J06 | coach | 11 | 9 / 9 | 9 / 9 |
| J06 | gedetecteerd | 11 | 9 / 9 | 9 / 9 |
| J07 | coach | 9 | 3 / 3 | 3 / 3 |
| J07 | gedetecteerd | 9 | 1 / 1 | 1 / 1 |
| J03 | coach | 9 | 0 / 0 | 0 / 0 |
| J03 | gedetecteerd | 9 | 0 / 1 | 0 / 1 |

Afkeurredenen (per haal in `scratchpad/fase5/knee-impact.txt`): de knie-codes (`legsNotExtended`, `catchTooOpen`) kwamen vooral voor naast slide- en monotonie-fouten (J07: 8 van 9 halen hebben `slideShort`/`slideLong`/`hipNotMonotonic`, dus de knie was niet de reden van afkeuren); alleen J03 gedetecteerd haal 7 (`legsNotExtended` als enige reden) wordt nu betrouwbaar. De verwachting "zonder knie meer betrouwbare halen" komt dus niet uit: de overwegende afkeurredenen zijn heup-voetenbord-gebaseerd (`slideShort`, `slideLong`, `hipNotMonotonic`) of enkel-spreiding (`anchorMoves`: J03 halen 2, 3, 4, 8, 9; J07 gedetecteerd haal 1). Niet versoepeld. De plausibiliteitstoets is groen (58 pass, 8 warn, 0 fail; was 46 pass: de extra 12 zijn de ploegtoetsen die er nu bij horen).

**`anchorMoves` omgezet (besluit lead):** met een gemeten voetenbordpunt (tap-meting) en een romp-kader wordt de spreiding van dat punt t.o.v. de romp getoetst (grens 0,8 T); de enkel is alleen de terugval. Voor -> na (voor = 0.4.1: knie-controles aan, enkelspreiding; na = knie uit, voetenbordpunt): betrouwbaar / in aanmerking J06 coach 9/9 -> 9/9, J06 gedetecteerd 9/9 -> 9/9, J07 coach 3/3 -> 3/3, J07 gedetecteerd 1/1 -> 1/1, J03 coach 0/0 -> 0/0, J03 gedetecteerd 0/0 -> 1/1. De code `anchorMoves` verdween bij J03 haal 3, 8 en 9 (het punt staat stil in de boot); die halen blijven onzeker door andere codes (`legsUncertain`, `slideShort`) of zijn ok maar zonder geldige handvatbaan (haal 9). Per haal: `scratchpad/fase5/knee-impact2.txt`. Niets versoepeld: dezelfde grens op een meer directe meting.

## Stap 5: plaatsingstijd en uitdraaitijd (gevalideerd en ingebouwd)

Ingebouwd met definitie (b) 0,05 T (besluit lead); zie analyse-algoritmes.md 16.6. Namen: "Plaatsingstijd (handvat)" (met ≈) en "Uitdraaitijd (handvat)". Waar: kentallentabel (groep "Keerpunten (handvat)"), sleutelgetallen A.10/A.11 in het PDF-rapport met bijlage (bladreferentie ca. 0,25 s uitgelegd), de haallijst in de speler, de ploegkaart per plaats (alleen informatief), de plausibiliteitstoets (lab en Kotlin), golden. Niet gedaan: markeringen van keerpunt en catch in de segmentgrafiek van de speler. Validatie (alleen de tabellen hieronder, uit `eval/placement-validate.mjs`):

`node eval/placement-validate.mjs` (J06 slag en boeg, J07, J03; coach-halen; handvatkeerpunt uit `turningCycle`; sub-frame lineaire doorsnede). Per definitie mediaan (sd) in ms; tussen haakjes de referentie.

Plaatsingstijd (keerpunt -> echte terugbeweging); referentie coach-blad-in minus keerpunt: J06 slag 227 (42), boeg 272 (61), J07 -245 (248: keerpunt-detectie op J07 onbetrouwbaar), J03 226 (303).

| definitie | J06 slag | J06 boeg | J07 | J03 |
|---|---|---|---|---|
| (a) snelheid >= 10% piek | 104 (130) | 131 (137) | 48 (9) | 159 (248) |
| (a) 15% piek | 225 (141) | 233 (140) | 69 (175) | 258 (313) |
| (b) 0,05 T terug | 139 (37) | 152 (68) | 114 (15) | 160 (36) |
| (b) 0,10 T terug | 207 (107) | 231 (95) | 155 (48) | 237 (251) |
| (c) benen >= 10% piek | 60 (31) | 78 (1103) | 97 (204) | 120 (842) |

Uitdraaitijd (finish-keerpunt -> echte beweging vooruit; (c) = armen+romp); referentie keerpunt minus coach-blad-uit: J06 slag 267 (24), boeg 242 (27), J07 263 (94), J03 353 (44).

| definitie | J06 slag | J06 boeg | J07 | J03 |
|---|---|---|---|---|
| (a) 10% piek | 20 (7) | 28 (9) | 21 (64) | 35 (4) |
| (a) 15% piek | 30 (10) | 42 (9) | 30 (67) | 54 (9) |
| (b) 0,05 T | 66 (10) | 73 (5) | 73 (66) | 85 (8) |
| (b) 0,10 T | 94 (9) | 103 (4) | 105 (68) | 124 (11) |
| (c) 10% | 38 (14) | 36 (13) | 229 (1150) | 31 (19) |

**Keuze (voorstel): (b) 0,05 T terug/vooruit, met lineaire interpolatie, voor beide.** Reden: de laagste spreiding over de clips (catch 15-68 ms, finish 5-10 ms behalve J07), geen drempel op een piek die zelf ruist, (a) en (c) zijn instabiel (sd tot > 1 s). Catch: ca. 110-160 ms, dus "≈ indicatief" (spreiding 0,5 tot 2 beelden); finish ca. 65-85 ms (spreiding minder dan een beeld, behalve J07). **De coach-blad-referentie klopt er niet mee:** het blad komt 227-272 ms ná het handvatkeerpunt (en 242-267 ms vóór het handvat-keerpunt aan de finish), dus een definitie vanaf het handvatkeerpunt meet niet het moment van het blad; de verwachting "zeer kort" geldt voor de tijd tot de handen echt terugbewegen (60-160 ms), niet tot de blad-in-markering. J07: een haal zonder te vinden keerpunt krijgt geen waarde.

## Open: J03 en J08
J03 (gezamenlijk verlies rond 9-10 s, plaats 3 blijft kwijt) en J08 (8+) zijn niet onderzocht; zie hieronder voor wat gemeten is.

## J03 (4x, start 3 s) opnieuw, nu zonder afbreken
Alle 928 beelden verwerkt (eerder brak de slag na 274 af). Detectie: plaats 1 (slag) 80,2%, plaats 2 80,4%, plaats 3 22,6% (na het verlies rond 9-10 s niet teruggevonden), plaats 4 79,5%; 8 halen op de plaatsen 1, 2 en 4. Geen wisselingen: de volgorde klopt in alle beelden met beide buren (737 / 206 / 202 beelden) en de kleinste afstand tussen buren is 152-165 px (ca. 2,5 T). Alle oordelen "onzeker" (te weinig betrouwbare halen). De oorzaak van het gezamenlijke verlies rond 9-10 s en van het blijvend kwijt zijn van plaats 3 is niet onderzocht (tijdbox niet gebruikt). De eis "slag-detectie niet slechter dan enkelvoudig" is niet getoetst: de enkelvoudige analyse van J03 is niet opnieuw gemeten.


## Stap 6: reviewpunten (UI en controle)
- Tijdlijnlabels in het Nederlands ("later dan slag" / "eerder dan slag"); de gele band is de gekozen haal voor de curven (staat nu in de legenda); "Gevolgd: 100% van de video"; de consistentieregel toont catch- en finishspreiding apart met de grenzen (40/50 ms) en zegt alleen "stabiel" als beide aan hun grens voldoen (`CrewTextsTest`); kaarttekst in dezelfde schaal als de 0.4.1-kaarten; chips "Normaal / Hand / Rug" passen; liggend scherm (video links, details rechts); het scherm opent op het eerste beeld van de analyse (daarvoor is er geen skelet, dat was de "ontbrekende" skeletten in de eerste schermafdruk).
- Schermafdrukken in `scratchpad/fase5/ui/`: `crew-top-small.png`, `crew-hand-thin-zoom.png`, `crew-rug-thin-zoom.png`, `single-hand-zoom.png`, `single-rug-zoom.png`, `export-hand-9.4/13.4/17.8.png` (uit de gedeelde mp4 met Hand-modus), `pdfpage-1..10.png` (PdfRenderer; ploegpagina = 7), `live3.png` (Live met J06-replay), `live1.png` (Live met de virtuele camera).


## Stap 7: fase 5c, het restant van de ploegvergelijking (0.5.1)

Ontwerp: `analyse-algoritmes.md` hoofdstuk 19. Schermafdrukken (emulator Medium_Phone_API_37.0): `scratchpad/fase5c/` (zie het rapport voor de lijst).

### J03: oorzaak en herstel (tijdbox ~1 u)

**Wat het is.** Geen camerabeweging, zoom of snede: **een rietpluim tussen camera en boot**. In de beelden rond 9-11 s (`fase5c/j03/grid1.jpg`) schuift een bos riet voor de lens; vanaf ca. 9,5 s is de hele ploeg onzichtbaar (de camera blijft met de boot meedraaien), en ca. 16 s is het riet voorbij (`grid2.jpg`). Alle vier de plaatsen zijn daarom gelijktijdig weg: een volledige afdekking van ca. 6,5 s (plaats 4 vanaf 9,5 s, 2 vanaf 9,8 s, 3 vanaf 9,9 s, de slag vanaf 10,2 s; terug tussen 15,6 en 16,1 s). Zes seconden is niet te overbruggen met een voorspelling: daar zijn geen roeiers te zien.

**Waarom plaats 3 daarna wegbleef (hypothese, uit het gedrag; het voorval is niet apart geïnstrumenteerd).** De herdetectie en de identiteitspoort (1,1 T) hingen aan de laatst geziene plek van die plaats, 6 s eerder. Die plek is na zo'n lange onderbreking verouderd (de boot is ten opzichte van het beeld opgeschoven). Plaats 3 (de derde van de vier) kwam ca. 0,2 s terug (15,8 s) terwijl de slag nog niet gevonden was, waardoor de plaatsmodel-poort (relatief aan de slag) nog niets weigerde; vervolgens was hij tot het einde kwijt (22,6% gedetecteerd). Met het herstel hieronder komt hij op hetzelfde moment terug als de andere plaatsen.

**Herstel (ploeg-model, geen globale-beweging-compensatie).** `PersonFollower.hint` + `CrewAnalyzer`: terwijl een plaats kwijt is, is de referentie voor de identiteitspoort en de herdetectie niet de laatst geziene plek, maar de verwachte plek volgens het stijve zitplaatsmodel: voor elke nog zichtbare plaats `j` de huidige plek plus de gemiddelde onderlinge afstand `rel[k][j]` (exponentieel gemiddelde alpha 0,05, bijgewerkt in beelden waarin beide gezien zijn), gemiddeld over de zichtbare plaatsen; poort 1,5 T (de buurman zit op >= 2,5 T). Zijn alle plaatsen kwijt, dan geldt de oude regel (laatst geziene plek). Dit is de "rigid seat model re-seeding" uit de opdracht; een aparte compensatie van camerabeweging was niet nodig omdat de overgebleven plaatsen die al meenemen.

**Dekking per plaats (J03, 4x, start 3 s, 928 beelden, emulator):**

| plaats | vóór (0.5.0) | na (0.5.1) |
|---|---|---|
| 1 (slag) | 80,2% | 80,3% |
| 2 | 80,4% | 80,7% |
| 3 | **22,6%** | **80,3%** |
| 4 | 79,5% | 79,7% |

De resterende ca. 19-20% is de echte afdekking door het riet (ca. 6,5 s van 31 s). Halen per plaats: 8 voor en na (de halen zijn dezelfde); wat verandert is dat plaats 3 nu meedoet: 5 halen voor de catch-sessie (was 0). Extractie 227 s (was 181 s; de plaats 3 die niet meer kwijt is kost rekentijd; geen extra kosten van het model zelf).
**Uitkomst voor de coach:** de oordelen blijven "onzeker" (voor alle drie de plaatsen: 8 halen waarvan 5 betrouwbaar voor de slag, de timing wisselt per haal met een spreiding van 24-83 ms, boven de grens van 40/50 ms). Plaats 3 geeft in catch een stellige sessie-mediaan (-175 ms, spreiding 62 ms): die wordt nu in de tekst als "mogelijk" en niet stellig gebracht omdat de spreiding boven de grens ligt (zie `CrewTexts.eventLine`), en het oordeel is "onzeker". Dit is één opname met een volledige afdekking van 6,5 s: geen conclusie over de roeiers.

### J08 (8+, 1080p, 44 s): wat er te zien is

Opname van de kant, 8 roeiers en een stuur, startkader met 8 plaatsen op 2 s (`debug_crew`, de slag is de roeier het dichtst bij het stuur). **Romplengte (schouder-heup) per plaats, mediaan:** slag 39,2 px, 2: 40,0, 3: 47,3, 4: 43,4, 5: 42,8, 6: 42,9, 7: 40,2, 8: 45,4. **Geen enkele plaats haalt 50 px** (hoogste 47,3 px). Plaatsafstand ca. 120 px (2,6-3,3 T), dus de identiteit is te bewaken: 0 geweigerde-volgorde-beelden.

| plaats | gedetecteerd | halen | SPM (gem.) | opmerking |
|---|---|---|---|---|
| 1 (slag) | 100% | 19 | 26,5 | |
| 2 | 91,9% | 18 | 28,1 | 1 verlies van 9,9-13,1 s |
| 3 | 100% | 18 | 28,2 | |
| 4 | **48,9%** | 8 | 29,0 | 472 kandidaten door het stijve plaatsmodel geweigerd (5 verliesperioden) |
| 5 | 100% | 18 | 23,8 | SPM wijkt 3-5 spm af van de rest: de haaldetectie op 43 px romp is ruw |
| 6 | 99,5% | 18 | 28,1 | |
| 7 | 98,3% | 19 | 25,7 | |
| 8 | 99,2% | 18 | 27,7 | |

**Ploeganalyse op de zichtbare plaatsen:** het volgen werkt (7 van 8 plaatsen >= 92%), maar de analyse levert **geen uitspraak**: van de 19 halen van de slag is er **1** betrouwbaar (bootreferentie en handvatbaan op 39 px romp), dus per plaats hooguit 0-1 halen met een catch-meting; alle oordelen "onzeker" en 0 stellige uitspraken (ook niet per segment). Dat is het goede gedrag (geen vals alarm op een clip waar de data het niet draagt), maar het is geen succes: een 8+ op deze afstand en resolutie is met de huidige aanpak niet te analyseren. Wat zou helpen: dichterbij filmen (romp >= 50 px; bij 4K de helft zo ver), of een tweede opname per helft van de boot. **Open:** plaats 4 (49%) en plaats 5 (afwijkende SPM) kunnen erop wijzen dat het stijve plaatsmodel (grens 1,7 T rond de mediane afstand tot de slag) in een 8+ te krap is (hypothese: de afstand tot een verre plaats varieert met de slide van beide roeiers; de oorzaak is niet onderzocht); niet aangepast zonder herhaalmeting op meer dan één 8+.

### J06 (slag + boeg): wat de nieuwe onderdelen laten zien (emulator, 0.5.1)

- **Regressie:** volgen slag 100% / boeg 99,9%, catch -39,6 ms (n = 10, sd 22,4), finish -28,8 ms (n = 11, sd 18,8): gelijk aan 0.5.0 (-38,3 / -26,0). Sessie en oordeel "binnen de meetmarge".
- **Verschillen per segment (boeg t.o.v. slag, mediaan [sd] ms, 8 halen met een betrouwbare haal bij beide):** benen: start drive -90 [54] mogelijk, piek drive -74 [95] mogelijk, start recover +56 [66], piek recover -16 [23]; rug: start drive -91 [81] mogelijk, piek drive -58 [30], start recover -20 [15], piek recover -44 [40]; armen: start drive +18 [31], piek drive -21 [52], start recover -16 [30], piek recover +10 [47]. Geen enkele stellig. **De spreiding per haal (15-95 ms) is groter dan bij de catch/finish-lag (sd 22 / 13-19 ms)**: een verschil van twee onafhankelijk bepaalde pieken is ruwer dan een kruiscorrelatie, en de pieken van benen en rug zijn breed. Daarom blijven segmentuitkomsten "binnen de meetmarge" of "mogelijk"; het "mogelijk" bij de benen (boeg 70-90 ms eerder in de drive) is bij deze ruis een aanwijzing, geen meting. In het scherm (reopen uit Room, Live-modus) zijn het 6 halen en iets andere getallen (benen -98 / -112, rug -87 / -57 voor start / piek drive).
- **O-diagram en web per roeier:** gemiddelde van 5 gekozen halen bij de slag en bij de boeg; de lussen liggen bijna op elkaar (handvat piek 5,1 T/s tegen 5,0 T/s), in het web liggen alle assen van de boeg op het oog tussen ca. 70% en 125% van de slag (afgelezen uit de grafiek, niet uitgeschreven).

### Controles (0.5.1)

- Lab: `npx vitest run` 281 tests groen (24 in `crew.test.ts`, waarvan 8 nieuw: segmentverschil, nooit-stellig, ploegmediaan, boordroeien zonder pols, plausibiliteit J06, uniforme boordploeg met ruis); `vue-tsc` schoon; plausibiliteit 70 pass / 8 warn / 0 fail (2 nieuwe rijen: "ploeg segmenten", "sweep geen alarm"; de 8 warn zijn de bestaande J03/J07).
- Kotlin :core volledig groen (193 tests; nieuw in `CrewTest`: pariteitstests met het lab voor segmentverschil, samenvatting, ploegmediaan, pols uit de timing, boordroeien; J06-pariteit op `expected.segments` van `J06-crew.json`; plausibiliteit J06-segmenten; uniforme boordploeg met 7 plaatsen). :app 68 tests groen via het Robolectric-script, inclusief `MigrationTest` (nieuw: 3 -> 4 houdt plaatsen en zet `oarSide` op "none"), `CrewResultTest` (nieuw) en de uitgebreide `CrewTextsTest`.
- Golden: `J06-crew.json` heeft nu `expected.segments` (en de boeg-frames hebben het bootkader van de slag); de enkelvoudige golden-bestanden zijn niet veranderd, het enkelvoudige pad draait ongewijzigd.
- Schermafdrukken (emulator Medium_Phone_API_37.0) in `scratchpad/fase5c/`: `01-highlight-2boeg`, `02a/02b-segment-table(-dots)`, `03a-odiagram-per-seat`, `03b-web-per-seat`, `04-curves-highlight`, `05a/b/c-reference-crew-*` (referentie ploeggemiddelde met uitgelichte plaats 3, J03), `06a/06b-j03-*` (J03 na het herstel: plaats 3 gevolgd na het riet), `07a/07b-sweep-side-selection*` (8+ met kant per plaats en een omgezette kant), `08a/08b-j08-8plus-*`; PDF-pagina's in `fase5c/pdf/` (`crew-pages-7-10.png`, pagina's `p1-p13`).

