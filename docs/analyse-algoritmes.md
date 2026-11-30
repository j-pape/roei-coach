# Analyse-algoritmes

Beschrijving van de rekenkern (`lab/src/analysis/`), zo precies dat hij in Kotlin is na te bouwen. De Kotlin-versie moet op
dezelfde invoer dezelfde uitvoer geven (binnen afrondingsverschillen) als de JSON in `docs/keypoints-schema.md`.
De standaardwaarden staan in `DEFAULT_PARAMS` (`types.ts`). Alles is deterministisch; er is geen toeval.

## 1. Invoer

Per frame `i` (tijd `t_i = i / fps`) per persoon-slot 33 landmarks `[x, y, z, v]` (genormaliseerd beeld, y omlaag).
Voor alle meetkunde wordt omgerekend naar pixels: `X = x * videoBreedte`, `Y = y * videoHoogte`.

## 2. One Euro-filter (smoothing)

Per persoon-slot, per landmark, per coördinaat (`x`, `y`, `z`) één filter, op de genormaliseerde waarden (niet pixels).
`v` wordt niet gefilterd. Parameters: `minCutoffHz = 1.5`, `beta = 20`, `dCutoffHz = 1.0`.

Voor elk filter, bij waarde `x` op tijd `t`, met vorige gefilterde waarde `xPrev`, vorige gefilterde afgeleide `dxPrev` en vorige tijd `tPrev`:

```
alpha(fc, dt) = 1 / (1 + tau/dt),  tau = 1 / (2*pi*fc)
eerste sample:           xHat = x, dxHat = 0
dt = t - tPrev; als dt <= 0: geef xPrev terug (niets bijwerken)
dx    = (x - xPrev) / dt
dxHat = alpha(dCutoffHz, dt) * dx + (1 - alpha(dCutoffHz, dt)) * dxPrev
fc    = minCutoffHz + beta * |dxHat|
xHat  = alpha(fc, dt) * x + (1 - alpha(fc, dt)) * xPrev
```

`dt` is het echte tijdsverschil tussen twee frames waarin die persoon is gezien. Frames zonder persoon werken het filter niet bij.
Is het gat tussen twee frames met persoon groter dan 0,5 s, dan worden alle filters van dat slot gereset (eerste sample geldt weer).
Het ruwe signaal blijft bewaard (`raw`); alle verdere berekeningen gebruiken `smoothed`.

## 3. Zijdekeuze

Per zijde (links: 11,13,15,23,25,27; rechts: 12,14,16,24,26,28 = schouder, elleboog, pols, heup, knie, enkel) het gemiddelde van de
`visibility` (ruw) over die zes punten, gemiddeld over alle frames waarin de persoon aanwezig is. De zijde met de hoogste score wordt
gekozen; bij gelijke stand links. Met `params.signals.side = left | right` is de keuze handmatig.

## 4. Richtingsdetectie

Doel: naar welke kant van het beeld wijzen de voeten (`direction = +1` naar rechts, `-1` naar links).
De bovenbenen wijzen in elke fase van de haal van de heup af naar de voeten. Daarom, over alle frames met persoon, voor beide zijden:
als `visibility(heup) >= minVisibility`, dan voor knie en enkel met `visibility >= minVisibility`:
`d = (X_punt - X_heup)`; `som += d`, `somAbs += |d|`.
`direction = som >= 0 ? +1 : -1`; `confidence = |som| / somAbs` (0 als `somAbs = 0`, dan `direction = +1`).
`minVisibility = 0.5`.

## 5. Hoeken en afgeleide signalen

Een punt is "geldig" als `visibility >= minVisibility`. Alles per frame, met de gekozen zijde en `direction`. Een signaal is `null` als een
benodigd punt ongeldig is of het frame geen persoon heeft.

- `angleAt(a, b, c)`: `acos( (a-b)·(c-b) / (|a-b| |c-b|) )` in graden, met de cosinus begrensd op [-1, 1]; `null` als een lengte 0 is.
- `kneeAngleDeg = angleAt(heup, knie, enkel)`
- `hipAngleDeg = angleAt(schouder, heup, knie)`
- `elbowAngleDeg = angleAt(schouder, elleboog, pols)`
- `trunkInclinationDeg = atan2(direction * (schouder.X - heup.X), heup.Y - schouder.Y)` in graden (omhoog is positief omdat Y omlaag wijst). 0 = rechtop, positief = voorover (naar de voeten).
- `handPosition = direction * (pols.X - heup.X) / |schouder - heup|` (torso-lengte in pixels van hetzelfde frame; `null` als die kleiner is dan 1e-6).

De bootas wordt benaderd door de horizontale beeldas (camera zijdelings, ongeveer waterpas). Een kantelende camera geeft daarom een
langzame drift in `handPosition`; de haaldetectie is daar tolerant voor omdat ze op zwaaien (hysterese) werkt, niet op een vaste drempel.

## 6. Haaldetectie

Invoer: tijden en `handPosition` van track 0. Parameters (standaard): `smoothingSigmaSec = 0.04`, `prominenceFraction = 0.3`,
`minProminence = 0.15`, `minStrokeSec = 1.0`, `maxStrokeSec = 6.0`, `rollingStrokes = 3`.

1. **Samples**: alleen frames met een niet-`null` waarde. Weggevallen frames worden dus overgeslagen (impliciet lineaire overbrugging); er wordt niet geïnterpoleerd. Minder dan 5 samples: geen resultaat.
2. **Gauss-gladstrijken (zero-fase)**: voor elk sample `i` het gewogen gemiddelde van alle samples `j` met `|t_j - t_i| <= 3*sigma`, gewicht `exp(-(t_j - t_i)^2 / (2 sigma^2))`, genormaliseerd op de som van de gewichten. Symmetrisch, dus zonder tijdsvertraging. Resultaat `S`.
3. **Drempel**: `bereik = P95(S) - P5(S)` (lineair geïnterpoleerde percentielen op het gesorteerde `S`), `thr = max(minProminence, prominenceFraction * bereik)`.
4. **Zigzag met hysterese**: loop over `S`; houd een kandidaat-maximum en kandidaat-minimum bij (index van de hoogste/laagste waarde sinds de laatste bevestiging). Een kandidaat-maximum wordt bevestigd zodra de waarde meer dan `thr` onder dat maximum zakt; een kandidaat-minimum zodra de waarde meer dan `thr` erboven stijgt. Na een bevestigd maximum zoekt het algoritme een minimum, en omgekeerd; er ontstaat dus een strikt afwisselende reeks maxima en minima. In het begin (nog geen richting bekend) geldt wat het eerst gebeurt. Een kandidaat op het allereerste sample wordt niet bevestigd (randeffect); het laatste, niet-bevestigde extremum wordt niet gerapporteerd.
5. **Minimale haalduur**: zolang twee opeenvolgende maxima (catches) minder dan `minStrokeSec` uit elkaar liggen (tijd van de `S`-samples), vervalt de laagste van de twee samen met het minimum ertussen. Herhalen tot er niets meer verandert.
6. **Lokalisatie**: een symmetrische Gauss verschuift een asymmetrische top (drive : recovery is ongeveer 1 : 2) naar de vlakkere kant. Daarom wordt het tijdstip bepaald op een lichter gladgestreken signaal `L` (Gauss met `sigma/2`): zoek binnen ±0,15 s rond het tijdstip van het extremum in `S` het hoogste (catch) of laagste (finish) sample van `L` en verfijn met de top van de parabool door dat sample en zijn twee buren (alleen als de top tussen die buren ligt; anders het sampletijdstip). `value` is de `L`-waarde van dat sample.
7. **Catch en finish**: de maxima zijn catches (handen het verst naar voren, naar de voeten), de minima finishes (handen het dichtst bij het lichaam).
8. **Halen**: voor elke twee opeenvolgende catches `c_k`, `c_{k+1}` met `d = c_{k+1} - c_k` en precies de finish ertussen: de haal telt alleen mee als `minStrokeSec <= d <= maxStrokeSec` (anders wordt de reeks voor het voortschrijdend gemiddelde onderbroken). `spm = 60 / d`; `driveDuration = finish - c_k`; `recoveryDuration = c_{k+1} - finish`.
9. **Voortschrijdende SPM**: `rollingSpm = 60 / gemiddelde(d van deze haal en de voorgaande aaneengesloten halen, maximaal rollingStrokes in totaal)`. Dat is dus de harmonische middeling van de SPM; de eerste haal heeft alleen zichzelf.

Aanname en beperking: dit werkt op de horizontale handbeweging bij zijaanzicht. Bij een ander camerastandpunt (`cameraView = "top"`) is dit niet geldig.

## 7. Vergelijking met referentie

Per type (catch, finish) wordt elke referentie, op tijd gesorteerd, gekoppeld aan de dichtstbijzijnde nog niet gekoppelde detectie binnen 0,4 s. `diffMs = (gedetecteerd - referentie) * 1000`. Referenties zonder koppeling zijn "gemist"; detecties zonder koppeling "extra". SPM-fout: voor twee opeenvolgende referentie-catches met verschil `dt` (0 < `dt` <= 6 s) is `refSpm = 60/dt`; de gedetecteerde SPM is die van de haal die begint bij de gekoppelde detectie; fout = gedetecteerd - referentie.

## 8a. ROI-uitsnede en volgen

Het model detecteert slecht op kleine personen. Met een kader (ROI) om de roeier wordt per frame die uitsnede uit het videoframe geknipt, opgeschaald naar `longSidePx` (standaard 512) op de lange zijde en aan het model gegeven. De teruggegeven landmarks (0..1 in de uitsnede) worden afgebeeld op het volledige frame: `x = roi.x + x' * roi.w`, `y = roi.y + y' * roi.h`, `z = z' * roi.w`; `visibility` blijft. Alle volgende stappen werken op de teruggezette coördinaten en zijn dus ongewijzigd.

Kader volgen (`RoiTracker`, volgcamera). Positie en grootte zijn ontkoppeld, omdat de omlijning van alle landmarks tijdens de haal wisselt (armen strekken, benen vouwen, een verkeerde pols) terwijl het lichaam zelf even groot blijft. Parameters staan in `DEFAULT_ROI_PARAMS` (`roi.ts`); tijdsconstanten zijn gegeven voor de analyse-framerate (`fps`) en beeldafmetingen in pixels.

- **Meting per frame**: gemiddelde van de zichtbare schouders (`visibility >= minVisibility`, 0.4) en van de zichtbare heupen; beide nodig. Midden van de torso = gemiddelde van die twee punten; torso-lengte `T` = hun afstand in pixels. Polsen, ellebogen, knieën en voeten doen niet mee.
- **Grootte**: `T` van de laatste `scaleWindowSec` (2.5 s, minstens 5 samples) wordt gemedianeerd. Zodra er 5 samples zijn, wordt de grootte eenmalig overgenomen (voordien geldt de grootte van het startkader); daarna volgt ze de mediaan exponentieel met tijdconstante `sizeTimeConstantSec` (2 s): `S += (1 - exp(-1/(fps * tau))) * (mediaan - S)`. Kader in pixels: breedte `roiWidthTorsos * S` (6), hoogte `roiHeightTorsos * S` (4). Alleen een echte afstandsverandering (boot dichterbij of verder, zoom) verandert de grootte; een stapverandering van 50% is na ongeveer 7 s voor 80% bijgesteld, zonder overshoot.
- **Positie**: alfa-bèta-filter (constante snelheid) op het midden van de torso, per frame: voorspelling `p- = p + v`; bij meting `r = z - p-`, `p = p- + alpha * r`, `v += beta * r` (alpha 0.3, beta 0.04). De eerste meting initialiseert `p` en zet `v = 0`.
- **Uitschieters**: een meting meer dan `gateTorsos` (2.5) torso-lengtes van de voorspelling wordt genegeerd (behandeld als gemist, zonder het kader te laten groeien); na `relockAfter` (5) opeenvolgende genegeerde metingen vertrouwen we de nieuwe positie weer.
- **Gemiste frames**: het midden schuift met de laatste snelheid door; het kader groeit `growthPerMiss` (4%) per frame tot `maxGrow` (2.5) keer de normale grootte (zoeken) en krimpt weer zodra er metingen zijn. Na `resetAfterMisses` (90) opeenvolgende gemiste frames terug naar het startkader (grootte en positie), daarna begint het zoeken opnieuw.
- Het kader wordt in het beeld gehouden (verschuiven, niet verkleinen) en is minimaal 4% van het beeld.
- Hetzelfde gladgestreken kader wordt voor de analyse-uitsnede én voor de inset in de overlay-video gebruikt: constante zoom, roeier gecentreerd. Zonder ROI draait de inset dezelfde tracker over de reeks.

Detectiedrempel: `minPoseDetectionConfidence`, `minPosePresenceConfidence` en `minTrackingConfidence` van MediaPipe staan standaard op 0.5; een lagere waarde (0.25) vindt meer kleine roeiers maar ook meer foute detecties.

Let op: in `VIDEO`-modus gebruikt MediaPipe de landmarks van het vorige frame om te volgen; als de uitsnede tussen frames verschuift, klopt dat niet meer helemaal. De modus `IMAGE` detecteert elk frame los en heeft dat probleem niet (zie het evaluatierapport voor de vergelijking).

## 8. Analyse-framerate en tijdstempels

De video wordt niet afgespeeld maar gezocht (seek): frame `i` staat op `t = i / fps`, aantal frames `floor(duur * fps)`. MediaPipe krijgt tijdstempel `round(t * 1000)` ms. Hierdoor is de analyse onafhankelijk van afspeelsnelheid en het aantal frames dat de browser toont. De werkelijke mediatijd van het getoonde frame (`requestVideoFrameCallback`, `mediaTime`) wordt per frame opgeslagen als `timeSec`; bij variabele framerate is dat het tijdstip waarop het videoframe echt hoort, en daarmee betrouwbaarder voor SPM dan de rastertijd. Het seekdoel is `t + 3 ms`: een bronframe met pts precies op het raster (k/30) werd anders bij een afrondingsfout als het vorige frame getoond (dubbele frames); met de marge verdwijnt dat. Een tijdsbereik (in-/uitpunt) analyseert alleen de rasterframes in `[startSec, endSec)`.

## 9. Resultaten op synthetische signalen (unit tests)

Handtrajecten met drive : recovery = 1 : 2, afgeronde keerpunten, ruis σ = 0,01 torso-lengte en weggevallen frames, 30 fps, 30 s, 18/24/32/40 SPM, drie seeds: catchtijd binnen 1 frame, SPM per haal binnen ±0,5. Bij ruis σ = 0,02 (dubbel) worden catch-tijden bij lage SPM tot ruim 2 frames onnauwkeurig: de top van de handbeweging is vlak, dus de tijdsbepaling is ruisgevoelig. Op echte beelden moet blijken of catch/finish nauwkeuriger uit andere signalen (bijv. verticale handbeweging) te bepalen zijn.

## 10. Haaldetectie met heup- en kniehoek (`method: 'cycle'`)

Naast de handpositie-methode (hoofdstuk 6) staat een tweede methode in `src/analysis/cycle.ts`, te kiezen met `params.strokes.method = 'cycle'` (standaard blijft `'hand'`). Reden: de pols is bij de catch onbetrouwbaar (valt op de knie) en `handPosition` is gevoelig voor een kantelende camera. Heup- en kniehoek zijn hoeken tussen punten van hetzelfde lichaam en dus ongevoelig voor pannen en zoomen. Parameters: `params.strokes.cycle` (`CycleParams`, standaardwaarden in `DEFAULT_PARAMS`).

1. **Invoerreeksen per frame** (gladgestreken landmarks, zijde en richting uit hoofdstuk 3 en 4, pixelruimte): heuphoek `angleAt(schouder, heup, knie)`, kniehoek `angleAt(heup, knie, enkel)`, ellebooghoek `angleAt(schouder, elleboog, pols)` en `wristShoulder = richting * (pols.x - schouder.x) / torso`. **Pols-plausibiliteitspoort** (`wristPlausible`, `gates.ts`): een pols wordt alleen verworpen bij (a) een **sprong**: meer dan `wristJumpTorsos` (0,5 romplengte) van de mediaan van de ±2 buurframes, of (b) een pols **onder de kniehoogte** (meer dan `wristBelowKneeTorsos` = 0,15 romplengte lager in beeld dan de knie). Handen dicht bij de knie bij de catch zijn gewoon geldig (een eerdere poort "pols binnen 0,5 T van de knie" verwijderde echte polsen). Een verworpen pols maakt ellebooghoek en `wristShoulder` `null`. Punten onder `minVisibility` zijn `null`.
2. **Gefuseerd cyclussignaal** `F`: per reeks (heup, knie) normaliseren: `(x - mediaan) / (P95 - P5)` (reeks met minder dan 8 waarden of bereik < 1e-6 doet niet mee). `F = (hipWeight * H' + w_k * K') / (hipWeight + w_k)` met `w_k = max(kneeWeight * clamp((zichtbaarheid_enkel - minVisibility)/(1 - minVisibility), 0, 1), 0.05 * kneeWeight)`: de knie telt dus alleen volledig mee als de enkel goed zichtbaar is. `F` is minimaal bij de catch (beide hoeken zijn dan het kleinst).
3. **Periodeschatting**: `F` wordt op een raster van 30 Hz gezet (lineaire interpolatie over gaten van hoogstens 0,25 s; grotere gaten blijven leeg). Per venster van `periodWindowSec` (12 s) met stap `periodHopSec` (3 s), waarin minstens 40% van de samples bestaat, wordt een gemaskeerde genormaliseerde autocorrelatie `R(L)` berekend voor lags die `maxSpm`..`minSpm` (50..14 SPM) beslaan, alleen over paren waarvan beide samples bestaan (minstens 30% van het venster). Is het maximum kleiner dan `minAutocorr` (0.3), dan geeft dat venster geen periode. De periode is de **eerste lokale top** met `R >= 0.85 * maximum` (om dubbele perioden te vermijden), verfijnd met een parabool. De periode per tijdstip wordt lineair geïnterpoleerd tussen vensters.
4. **Catch-kandidaten**: `F` Gauss-gladgestreken (`smoothingSigmaSec`, 0.05 s); lokale minima met prominentie (hoogte tot de laagste omringende top aan beide kanten). Reeks kiezen: begin met het diepste minimum met prominentie >= `minProminence` (0.2), ga daarna vooruit en achteruit naar het beste minimum binnen `(1 ± spacingTolerance)` (0.3) keer de periode van de vorige catch (score = waarde + 0.3 * afwijking van de periode / periode). Ontbreekt een minimum, dan wordt de verwachte positie overgeslagen en gaat de reeks door; na `maxMissedBeats` (2) opeenvolgende gemiste slagen stopt het die kant op. Herhaal met het diepste nog ongebruikte minimum dat verder dan `(1 + spacingTolerance)` perioden van elke bestaande catch ligt (een plek die geen bestaande reeks kon bereiken), zodat een gat of uitval de reeks niet breekt maar er ook geen tussenliggende fasen worden toegevoegd.
5. **Catch-tijd**: in ±0,15 periode rond de kandidaat de kniehoek- en de heuphoekreeks apart gladstrijken (sigma `max(0.02, 0.6 * smoothingSigmaSec)`), minimum met parabolische verfijning. Liggen die binnen 0,1 periode van elkaar, dan het gewogen gemiddelde (knie- en heupgewicht), anders het kniemimimum; ontbreekt er een, dan de andere. Daarna `+ catchOffsetSec`.
6. **Finish**: zoekvenster `[catch + finishWindowStart * T, catch + finishWindowEnd * T]` (0.15..0.7; `T` = afstand tot de volgende catch, anders de geschatte periode). Primair het minimum van de ellebooghoek, gemiddeld met het minimum van `wristShoulder` als die binnen 0,1 periode ligt (anders de ellebooghoek); is er geen van beide betrouwbaar (te weinig samples of een top aan de rand van het venster), dan het **maximum van de heuphoek** (achteroverlig).
7. **Halen en SPM**: `assembleStrokes` (hetzelfde als bij de handmethode).

**Catch-offset (kalibratie).** Het minimum van knie- en heuphoek valt (in de ground truth van fase 1c-A) systematisch vroeger dan het moment dat een mens "catch" markeert (blad in het water, handen het verst voor). `catchOffsetSec` verschuift de catch-tijden met een vaste waarde; standaard 0. De waarde wordt in het scoringsrapport berekend als min de mediaan van (gedetecteerd min referentie) over alle gematchte catches; dat is een globale, niet per clip afgestelde kalibratie, maar in-sample bepaald op dezelfde clips (dus optimistisch voor de offset zelf). Een nieuwe vaststelling hoort bij nieuwe ground truth van de coach.

## 11. Bijdrage van benen, rug en armen aan de handvatsnelheid

Doel (wens van de coach): zien waar de snelheid van het handvat tijdens de drive vandaan komt. **Uit video is geen kracht te meten.** We gebruiken de gebruikelijke proxy (segmentsnelheden, zoals bij Kleshnev): de snelheid van het handvat ten opzichte van de boot is de som van drie termen, de bewegingen van de segmenten langs de bootas. Code: `src/analysis/segments.ts`, parameters `SegmentParams` (`DEFAULT_SEGMENT_PARAMS`).

Per frame, gladgestreken landmarks, zijde en richting uit hoofdstuk 3-4, alleen de x-component in pixels (bootas = horizontale beeldas, zie de beperking in hoofdstuk 5):

- **Benen** = `d/dt (heup.x - voet_ref.x)`, **rug** = `d/dt (schouder.x - heup.x)`, **armen** = `d/dt (pols.x - schouder.x)`. Som = `d/dt (pols.x - voet_ref.x)` = handvatsnelheid t.o.v. de voetenplank.
- **Voetreferentie** (`reference`): de voetenplank zit vast in de boot, dus het enige wat in de voetpositie overblijft is de beweging van boot en camera. `'foot'` (standaard): enkel (anders hiel, anders voorvoet) met `visibility >= minVisibility`, zwaar gladgestreken (Gauss, `footSigmaSec` = 0,5 s) en op het frameraster geïnterpoleerd. `'hipMean'` (standaard sinds 1e.2; dit is de formulering met een vast voetpunt, zie hoofdstuk 13: `d/dt(heup - anker)` = `d/dt(heup - boatreferentie)` omdat het anker een constante is): het schuivend gemiddelde van de heup over `boatWindowSec` (2,4 s, ongeveer één haal): middelt de periodieke beenbeweging weg, hoeft geen voetpunt (nuttig als de voetpunten onbetrouwbaar zijn).
- **Pols-poort**: dezelfde als in hoofdstuk 10 (sprong of onder kniehoogte; `gates.ts`). Ontbreekt de pols, dan ontbreekt de armterm (en dus ook de som) in die frames; er wordt niets bijgeschat. Gaten tot `maxGapSec` (0,3 s) in de relatieve posities worden lineair overbrugd.
- **Differentiëren**: Gauss (`smoothingSigmaSec` = 0,06 s) op de relatieve posities, daarna een centrale differentie; vermenigvuldigd met `-richting / romplengte` met de romplengte (schouder-heup) als mediaan in pixels over de clip. Eenheid: **romplengtes per seconde**; positief = in de richting van de drive (handen weg van de voeten, naar het lichaam). Een romplengte is ongeveer 0,5 m: voor m/s te vermenigvuldigen met een aangenomen romplengte.
- **Per drive** (catch tot finish, uit `drivesFromEvents` van de coach-markeringen of uit de gedetecteerde halen): de curves worden op 101 punten (0-100% van de drive) gesampled en licht gladgestreken (5 punten). Een segment is geldig bij minstens 70% geldige samples. Een profiel is geldig als benen en rug aanwezig zijn; ontbreken de armen, dan blijft het profiel staan zonder armcurve.
- **Piektijd** per segment: het fasepunt (% van de drive) van de hoogste snelheid, alleen als die boven 10% van de maximale benen-, rug- of handvatsnelheid ligt. De volgorde benen → rug → armen is het patroon dat we verwachten; "armen te vroeg" = piek armen vóór piek rug.
- **Hele slagcyclus** (sinds 1e.2): de grafiek loopt over catch → finish → volgende catch (`cyclesFromEvents`, `cycleProfiles`, 201 punten, **echte tijdsverhoudingen**: de drive beslaat dus ongeveer 35-40% van de x-as). De curves van de drie segmenten worden over de hele cyclus gesampled en licht gladgestreken (7 punten); een segment is geldig bij minstens 70% geldige samples.
- **Representatie (gekozen: a, gesigneerd)**: positieve snelheid = in de richting van de drive, negatieve = terug (recover); positieve bijdragen stapelen omhoog, negatieve omlaag, met dezelfde kleuren in drive en recover. Reden: de richting wordt eerlijk getoond (een segment dat in de recover terugbeweegt is negatief) en optelling blijft kloppen: boven en onder nul vormen elk een gestapeld vlak, de som (netto handvatsnelheid) is het verschil. Een "magnitude"-weergave (b) zou het teken verbergen. In de weergave **aandeel (%)** wordt per fase genormaliseerd: in de drive de positieve delen op 100% omhoog, in de recover de negatieve delen op 100% omlaag.
- **Catch en finish**: doorgetrokken verticale lijnen met label op 0%/100% (catch) en bij de finish; achtergrondtint onderscheidt drive en recover.
- **Piektijden**: in de drive per segment het fasepunt (% van de **drive**) van de hoogste positieve snelheid; in de recover het fasepunt (% van de **recover**) van de meest negatieve snelheid (het segment beweegt dan het snelst terug). Drempel: 10% van de maximale snelheid in de drive. Verwachte volgorde (coach): drive benen → rug → armen; recover armen en rug door elkaar, de benen (slide) laatst. `sequenceChecks` (regels van de coach): drive "armen buigen te vroeg" als de armenpiek vóór de benenpiek valt, "rug opent te vroeg" als de rugpiek vóór de benenpiek valt; recover alleen "slide te vroeg" als de benenpiek vóór de armen- of rugpiek valt (de onderlinge volgorde van armen en rug in de recover wordt niet beoordeeld).
- **Weergave**: lab-paneel en rechtsonder in de overlay-video; gemiddelde van de laatste 5 slagen als gestippelde stapelgrenzen; de lopende slag wordt gaandeweg opgebouwd, met cursor.

**Beperkingen** (bevindingen op de testvideo's, zie het rapport): de uitkomst hangt volledig af van de kwaliteit van heup, schouder, pols en voetpunt. Bij kleine of deels afgedekte roeiers ontbreken de armen vaak (pols-poort) en zijn voet en enkel onbetrouwbaar; de bootas is de horizontale beeldas (kantelende camera of schuin aanzicht geeft een verkeerde verdeling).

## 12. Brede weergave-uitsnede "roeier + blad" (video-inzet)

Alleen voor het tonen (inzet linksonder in de overlay-video; de pose-analyse gebruikt het strakke ROI uit hoofdstuk 8a). `wideWindow` in `src/analysis/roi.ts`, parameters `WideFrameParams` (`DEFAULT_WIDE_FRAME`): venster van 16 x 9 romplengtes (T), het midden van het volgkader verschoven 0,5 T in de richting van de voeten en 2,0 T omlaag, zodat de hele riem tot aan het water in beeld is. Grootte en positie volgen het volgkader (schaal = mediaan romplengte, midden gladgestreken), zodat de zoom constant is; het venster wordt in het beeld geschoven (niet verkleind). Gemeten op de catch- en finishmarkeringen van de coach: zie het rapport van fase 1c-C.


## 13. Beperkt beenmodel: één vast voetpunt, constante lengtes, 2-link inverse kinematica

Aanleiding (coach): alleen heup-knie-voet telt, de voeten staan vast in de boot en de lengte knie-voet is constant. Code: `src/analysis/legs.ts` (`legModel`, `solveKnee`, `robustAnchor`), parameters `LegModelParams`.

1. **Bootreferentie** `R(t)`: de heup (x en y, pixels) gemiddeld over `boatWindowSec` (2,4 s, ongeveer één haal; boxcar over geldige heupen). Dat middelt de periodieke beenbeweging weg en laat de beweging van boot en camera (pannen) over. Aan de randen van de clip is het venster korter dan een haal: het anker is daar minder nauwkeurig.
2. **Voetanker** `a`: de enkel (alleen de enkel; hiel en voorvoet worden niet gebruikt) t.o.v. `R(t)` in romplengtes `T`, per frame de **robuuste mediaan** (`robustAnchor`: mediaan, daarna samples verder dan 3 MAD per as weggooien, opnieuw mediaan) over alle betrouwbare samples binnen ±`anchorWindowSec` (8 s): zo stelt het anker zich langzaam bij als zoom of afstand verandert. Voetpunt per frame = `R(t) + a*T`: constant t.o.v. de boot.
2b. **Catch-geometrie (coach)**: bij de catch staat de knie vrijwel boven de voeten en is het onderbeen ongeveer verticaal; daarna blijven de voeten in x en y op dezelfde plek. Voor elke catch (coach of gedetecteerd) geeft dat een tweede ankerschatting: voet = gemeten knie + onderbeenlengte recht omlaag, t.o.v. `R(t)` in romplengtes, robuust gemedianeerd over de catches. Verschillen beide schattingen meer dan `anchorDisagreeTorsos` (0,3 T), dan wint de catch-geometrie (`anchorInfo.used = 'catch'`), anders is het anker het gemiddelde. Gemeten: verschil 0,24 T (J07) en 0,28 T (J06), dus 'both'.
3. **Segmentlengtes**: dij = mediaan |heup-knie|, onderbeen = mediaan |knie-enkel|, beide in romplengtes, over frames met betrouwbare punten (`visibility >= minVisibility`).
4. **Knie per frame** uit heup `H` en voet `F` met afstand `d = |F-H|`: `a = (L1^2 - L2^2 + d^2)/(2d)`, `h = sqrt(L1^2 - a^2)`; twee oplossingen aan weerszijden van de lijn heup-voet, gekozen wordt de **knie omhoog** (kleinste y). Te ver (`d > L1+L2`): been gestrekt, knie op de lijn op dijlengte. Te dichtbij (`d < |L1-L2|`): afstand begrensd op `|L1-L2|`. Spiegelsymmetrisch voor beide roeirichtingen.
5. **Mix met de gemeten knie**: `knie = IK + w (gemeten - IK)` met `w = maxKneeBlend (0,5) * zekerheid * exp(-(afstand/(blendScaleTorsos*T))^2)`: alleen als de gemeten knie betrouwbaar is en dicht bij de IK-knie ligt; de IK-knie domineert altijd (w <= 0,5).
6. **Gebruik**: overlay (heup-knie-voet met de beperkte knie en één vaste voetdot, instelling "Benen tekenen"; secundaire zijde en andere punten ongewijzigd), de kniehoek voor de cyclusmethode (`strokes.cycle.legModel = 'constrained'`, standaard `'detected'`) en de benenbijdrage (hoofdstuk 11).

**Harde plausibiliteit, ankerlimiet en terugval (fase 1e.7, `legs.ts`, `strokeAssess.ts`)**. Aanleiding (coach, J07): de voeten kwamen soms bij de heup terecht en schoven veel; J06 (slagroeier) was goed en mocht niet veranderen.

*Root cause (gemeten, `eval/legs-anchor.mjs`).* Het voetpunt is `R(t) + a*T` met `R` = het hull-bootkader. Het anker `a` ligt per constructie stil in dat kader, maar op J07 is het kader zelf fout: de romp-verplaatsing schommelt in tegenfase met de heup (heup -75 px, kader +77 px in één drive, vertrouwen 1,0 en 95% "ok"), waardoor de heup in het kader 3,3 T schuift (verwacht ca. 1 T). Het voetpunt volgt dat foute kader en de heup-voet-afstand loopt van 0,04 T (voet op de heup) tot 2,25 T (J07: been 1,50 T), terwijl de afstand in het heupgemiddelde-kader van J07 netjes tussen 0,22 en 0,99 maal de beenlengte blijft. De enkel-detectie zelf was niet de oorzaak (enkelsamples liggen ook in het foute kader: het lokale anker liep 1,0 tot 1,4 T per haal, J06 0,1 tot 0,2 T). De terugval bestond alleen op slagniveau voor de grafiek (`assessedProfiles`); het beenmodel gebruikte altijd het hull-kader.

*Regels:*
1. **Harde grenzen** (`clampReach`, na de keuze van het voetpunt, vóór de IK): heup-voet-afstand >= `minReachFrac` (0,25) x (dij + onderbeen) en <= `maxReachFactor` (1,3) x (dij + onderbeen), langs de lijn heup-voet; bij afstand nul de laatste richting. Onderbouwing ondergrens: J06 (goed kader) heeft bij de catch minimaal 0,55 T (0,35 x been) en over alle frames 0,43 T (0,27 x been) behalve aan de clip-rand; daaronder is de voet bij de heup. Bovengrens: strikt 1,0 x been trok de voet in J06 bij 44% van de frames tot 0,6 T naar de heup, omdat het hull-kader de slide met ca. 30% overschat (1,29 T tegen ca. 1,0 T; heup-voet bij de finish 2,0 T tegen been 1,59 T); 1,3 laat J06 vrijwel ongemoeid (10% van de frames bijgesteld, max 0,34 T) en begrenst J07 (max 2,25 -> 1,96 T) en J03 (8,1 -> 2,3 T). Strikt 1,0 vraagt dus een betere slide-schatting, geen ander anker.
2. **Ankerbewegingslimiet** (`slewLimit`, `anchorRateTPerSec` 0,3 T/s, ca. 0,75 T per haal): het lokale anker mag niet sneller verschuiven; grotere sprongen worden vastgehouden (het anker begint bij het globale anker). Een limiet van 0,12 T/s liet J06 slag 7 achterlopen (kniehoek catch 5 graden); 0,2 T/s ook (24); 0,3 T/s laat J06 ongewijzigd behalve de al afgekeurde slag 6.
3. **Terugval per slag** (patroon van hoofdstuk 15): voor elke bootreferentie (hull, heupgemiddelde) wordt een voetpunt berekend; per slag (catch tot volgende catch) is een referentie onplausibel als meer dan `strokeMaxViolation` (15%) van de frames buiten [`minReachFrac`, `strokeMaxReachFactor` (1,5)] x been valt. Hull wint als hij plausibel is, anders het heupgemiddelde; is geen van beide plausibel dan wint de minst slechte en is de slag `uncertain` (voetvertrouwen 0,2, voetpunt in de overlay in de laag-kleur). Randslagen korter dan 8 frames nemen de buurslag over. Bij een wissel vloeien de twee voetpunten over `switchBlendSec` (0,5 s) in elkaar, zodat het voetpunt niet springt. Per frame: `LegModel.ref`, `footConfidence`; per slag: `LegModel.strokes`; verschuiving t.o.v. het globale anker: `footRel`.
4. **UI/kwaliteit**: `assessedProfiles` levert `legs` en zet `quality.legs = { source, uncertain }` per slag. Staat het voetanker op de terugval dan toont de segmenttabel in de kolom Boot "(voeten: heupgem.)"; onzeker (geen enkel kader plausibel) maakt de slag onzeker met de reden `legsUncertain` ("voeten onzeker (been onmogelijk in elk kader)"). De hull-toets van `strokePlausibility` draait op het zuivere hull-anker (`allowFallback = false`), zodat de terugval de controle niet maskeert.

*Resultaat (hull1e4c-exports, coach-cycli; voor = gedrag van vóór 1e.7 via `eval/legs-anchor.mjs --old`)*:

| clip | heup-voet-afstand in T (min-max) voor -> na | ankerverschuiving per haal (p95 / max, T) voor -> na | slagen betrouwbaar | drive-volgorde ok | voeten op terugval |
|---|---|---|---|---|---|
| J07 (been 1,50 T) | 0,25-2,25 -> **0,47-1,96** | 1,19 / 1,38 -> **0,50 / 0,54** | 1/9 -> 1/9 | 2/9 -> 2/9 | 3 slagen (4 van 11 segmenten) |
| J06 (been 1,59 T) | 0,31-2,23 -> 0,40-2,07 | 0,18 / 0,78 -> 0,20 / 0,47 | 10/11 -> 10/11 | 11/11 -> 11/11 | 0 |
| J03 (been 1,77 T) | 0,20-8,14 -> 0,44-2,30 | 0,99 / 2,37 -> 0,78 / 4,05 (lange gat-slag) | 2/9 -> 2/9 | 7 -> 7 | 3 slagen, 1 onzeker |

J06: kniehoek catch 45,0 en finish 178,0 graden mediaan, ongewijzigd. J07: de mediane kniehoek bij de finish daalt van 159 naar 116 graden: de oude 159 kwam door het foute kader (afstand ver boven het been, dus gestrekt), nu is de afstand eerlijk en blijkt dat de gemeten heupslide van J07 (ca. 0,5 T in het heupgemiddelde-kader) het been niet laat strekken; die slagen blijven onzeker met `legsNotExtended`. Het hull-kader van J07 is daarmee niet verbeterd, alleen het been is niet meer onmogelijk.

**Meetresultaat (fase 1e.2, MediaPipe-exports)**: de kniehoek-jitter (mediaan |tweede verschil|) daalt 3 tot 6 maal (bijv. 4,1 → 0,7 graden/frame^2 op J03-full); bij RTMPose/ViTPose 1,3 tot 2 maal. De benenbijdrage wordt er niet gladder van (de curve is `d/dt(heup - referentie)` en hangt dus niet van de voet af), en de cyclusmethode scoort met de beperkte knie niet beter (J07: SPM-fout 0,8 → 2,9; J03 iets beter), daarom staat die op `'detected'`. Het model is dus vooral een **weergave-/stabiliteitsmiddel**. Beperking: de IK-knie volgt alleen uit de afstand heup-voet; zij bevat geen informatie die niet al in de heup zit.

**Controle op het verwachte beenpatroon (fase 1e.2, `eval/leg-pattern.mjs`, coach-drives)**: bij de catch ligt het onderbeen 10-12 graden van verticaal (gemeten enkel: J07 3, J06 39 graden); in de drive gaat de IK-knie naar achteren (+0,25 T) en omlaag (+0,25 T) en is op zijn laagst bij de finish (100% van de drive), dus de richting klopt. De **amplitude is te klein** en de benen worden niet plat: kniehoek bij de finish 90-122 graden (verwacht 170-180; de gemeten knie haalt op J07 163). Oorzaak: de heup-landmark beweegt in de drive maar ca. 0,3-0,6 romplengte t.o.v. de boot; het been kan dan met vaste lengtes en vast voetpunt niet strekken. Visuele controle (`eval/out/legcheck/`, 12 frames per clip): het onderbeen ligt in ongeveer de helft van de frames binnen ca. 0,2 T op het echte onderbeen (goed bij catch en de eerste helft van de drive, te kort bij de finish en recover). Daarom staat "Benen tekenen" standaard op "Gemeten punten"; het beperkte model is een optie.

## 14. Bootkader uit romp-volgen (hull-KLT), fase 1e.4

Aanleiding: het heupgemiddelde als bootreferentie (hoofdstuk 13) volgt de beweging van de boot niet, want de heup beweegt zelf in de haal. Gevolg: de benenbijdrage piekt in de drive te laat (rond 90% van de drive) en de volgorde benen → rug → armen komt niet uit de meting. De andere ontwikkelaar (Python, `eval/py/roeipy/boat.py`) volgt daarom de **romp van de boot** (een heldere strook rond de heup, lichaam uitgemaskerd) met Lucas-Kanade; die beweegt wel mee met de boot. Die aanpak is hier **zuiver in TypeScript** nagebouwd (`src/analysis/hull.ts`, `boat.ts`, `src/pose/hullStep.ts`), alleen **translatie** (geen schaal en rotatie).

**Meting per frame** (`HullTracker.update`):
1. Uitsnede (`cropRegion`): kolommen `heup.x ± half·T + pad`, rijen `heup.y − up·T … heup.y + down·T` (T = romplengte in pixels; `up` 0,3, `down` 0,75, `half` 6, `pad` 80 px), uit het videoframe in grijswaarden (`hullStep.ts`, canvas `getImageData`; het filmpje wordt dus niet geschaald).
2. Masker: alleen de **lichtere** pixels in de strook (percentiel 0,62; de witte romp tegen donker water en riet), met het lichaam (omlijning van de landmarks plus `bodyMargin` 0,45 T) uitgesloten.
3. Punten: Shi-Tomasi-hoeken (`detectCorners`, max 150, minimale afstand 6 px). Ze worden eenmalig in het bootkader opgeslagen (boot = beeld − t) en per frame heen en terug gevolgd (**pyramidale LK**, 4 niveaus, venster 15 px, `trackPoints`); een punt blijft alleen als heen-en-terug binnen `fbPx` (1,5 px) terugkomt.
4. Consensus met een **absolute poort**: de verplaatsing van een punt (beeld − bootpositie) t.o.v. het eerste frame moet binnen `max(80 px, 1,5 T)` liggen van de verplaatsing van het **causale** heupgemiddelde (venster 2,4 s) t.o.v. het eerste frame. Een poort rond de vorige meting liet de schatting wegdrijven (J07: 6000 px) en is daarom niet gebruikt. Daarna de mediaan van de verplaatsingen met uitbijterdrempel `inlierPx` (2,5 px) in `rounds` (3) rondes. `ok = true` als er minstens `minInliers` (4) inliers zijn **en** het vertrouwen `min(1, inliers/15) · exp(-mad/2) > minConf` (0,15; mad = mediane afwijking van de inliers in px). Anders wordt de laatste schatting doorgeschoven (`ok = false`); is die na een lang gat (roeier uit beeld) meer dan een halve poort van de absolute voorspelling verwijderd, dan wordt de absolute voorspelling gebruikt, zodat opnieuw gezaaide punten binnen de poort blijven en het volgen herstelt (J03: 32% → 81% gemeten). Verloren punten worden aangevuld met nieuwe hoeken.

Er is niets met het geluid- of ruisniveau afgeregeld op de testclips; de parameters zijn de waarden van de Python-versie.

**Bootkader** (`buildBoatFrame`): uit de ruwe metingen `frames[].boat` (`tx`, `ty`, `ok`, `inliers`):
- genoeg gemeten frames (`minCoverage` ≥ 0,5): bron `hull`. Gaten tot `maxBridgeSec` (1,0 s) worden lineair overbrugd (`hull-interp`, vertrouwen 0,5); langere gaten volgen de beweging van het heupgemiddelde vanaf de laatste meting (`hipMean-bridge`, vertrouwen 0,2). Het geheel wordt gladgestreken met een Gauss, **σ = `smoothingSigmaSec` (standaard 0,2 s, instelbaar in de instellingen onder "Bootreferentie")**. De σ bepaalt hoeveel van de boot-snelheidsschommelingen tijdens de haal worden meegenomen: een grotere σ glad de schommeling weg (dan telt de ruis minder, maar de benenpiek verschuift). **De volgorde van de bewegingen is betrouwbaar, de exacte piekpercentages van de benen zijn bij benadering**; die tekst staat ook in het segmentpaneel.
- te weinig meting of geen romp-volgen: bron `hipMean` (het heupgemiddelde, hoofdstuk 13), vertrouwen 0,2. De UI toont dat als "bootreferentie: heupgemiddelde".

**Foot-anker en benen in het bootkader**: `anker_x(i)` = mediaan van de zekere enkels in bootcoördinaten (`enkel.x − offset.x`) binnen ±`anchorWindowSec` (4 s), daarna Gauss-gladgestreken (0,5 s); het voetpunt van het been-IK-model is `offset + anker` (hoofdstuk 13). Het anker wordt in `legModel` samengevoegd met de catch-regel via `fuse` (hoofdstuk 15). De benenbijdrage in het segmentdiagram is `d/dt(heup.x − offset.x − anker_x)` (`segmentSeries(..., boat)`), rug en armen zijn ongewijzigd (relatief ten opzichte van heup, schouder).

**Kwaliteit per slag** (`strokeQuality`): aandeel gemeten (niet overbrugde) frames in catch → volgende catch; slag is **betrouwbaar** bij ≥ `minStrokeOkFraction` (0,8) en een meting binnen `nearEventFrames` (3) frames van zowel catch als finish. Niet-betrouwbare slagen worden in de grafiek **grijs** getekend met "bootreferentie onzeker", in de tabel gedimd, en hun piekpercentages zijn niet als waarheid te lezen. Bij de bron `hipMean` (geen romp-volgen) staat in plaats daarvan "bootreferentie: heupgemiddelde".

**Export** (additief, schemaversie blijft 2): `frames[].boat`, `analysis.hull`, `analysis.params.boat`; zie `docs/keypoints-schema.md`. Het gladgestreken kader wordt bij het laden berekend, dus de σ is achteraf instelbaar zonder opnieuw te analyseren.

**Validatie (fase 1e.4, MediaPipe-run met ROI, coach-slagen; `eval/boat-compare.mjs`, uitvoer `eval/out/hull1e4c/`)**. Pieken in % van de drive (benen/rug/armen) en van de recover (armen/rug/benen), mediaan over de slagen; "voor" = heupgemiddelde, "na" = hull-kader; "Python" = cijfers van de andere ontwikkelaar (RTMPose, vergelijkbaar maar niet identiek):

| Clip | Drive voor | Drive na | Drive Python | Recover voor | Recover na | Recover Python |
|---|---|---|---|---|---|---|
| J06 (slag, 11 slagen, 11 betrouwbaar) | 94/80/100 | 30/80/100 | 21/77/88 | 32/48/69 | 32/48/61 | 33/47/60 |
| J03 (9 slagen, 9 betrouwbaar) | 27/81/100 | 21/81/100 | 47/82/100 | 42/52/74 | 41/52/70 | 42/52/67 |
| J07 (9 slagen, 9 betrouwbaar volgens de regel) | 76/55/88 | 71/55/88 | – | 31/41/76 | 31/41/69 | – |

Bootverplaatsing t.o.v. Python (translatie): J06 mediaan |dx| 13,8 px, |dy| 3,0 px; J03 14,0 en 4,7 px (p95 |dx| 104 px); J07 24,4 en 13,1 px. Aandeel gemeten frames: J06 99,9% (Python 90,9%), J03 81,0% (72,4%), J07 95,4% (83,7%). Heupverplaatsing in de boot per drive: J06 1,29 T, J03 1,04 T (Python ongeveer 1 T); kniehoek bij de finish (IK, boot-kader) 178 en 158 graden (verwacht 160-170). Afstand van het IK-been tot onze handmatige klikpunten (`eval/legcheck-num.mjs`, J06, 16 frames): knie 0,28 → 0,21 T mediaan, voet 0,49 → 0,20 T (100% binnen 0,5 T, was 63%). **J07 blijft onbetrouwbaar**: de drive-volgorde klopt niet (benen pieken op 71%, heupverplaatsing 0,55 T, kniehoek bij de finish 117 graden) en de voet-IK wordt er slechter van (0,40 → 0,58 T). De betrouwbaarheidsregel (ok-aandeel) vangt dat niet af (0 van 9 slagen gemarkeerd), omdat het volgen wel "ok" meldt maar mogelijk op de verkeerde structuur (water, riet). Beter te beoordelen is de volgorde, niet de exacte percentages: de volgorde benen → rug → armen komt op J06 en J03 uit de meting, op J07 niet. Op J06 hebben 4 van 11 slagen geen armdata (de pols valt buiten de poort), dan toont de tabel "geen armdata" in plaats van een volgorde.

**Plausibiliteit per slag (fase 1e.6, `src/analysis/strokeAssess.ts`)**. Het volgen kan met overtuiging fout zitten (J07: 95% "ok" maar heupverplaatsing 0,55 T en kniehoek 117 graden bij de finish). Daarom wordt elke slag, los van de ok-vlag, getoetst op fysica (`strokePlausibility`); de drempels zijn parameters in `BoatParams` (ook in `analysis.params.boat` geëxporteerd):

| Controle (code) | Drempel (standaard) | Reden |
|---|---|---|
| Slide: heupverplaatsing in de boot in de drive, in romplengtes (`slideShort`, `slideLong`) | 0,8 tot 1,7 T | Een roeier schuift ongeveer één romplengte (Python-meting 1,0 T; J06 0,96 tot 1,23 T). Veel korter betekent dat de boot-offset de heup meebeweegt (verkeerd gelockt op het lichaam), veel langer dat hij wegdrijft. |
| Kniehoek bij de finish (`legsNotExtended`) | minstens 150 graden (IK-been) | Bij de finish zijn de benen vrijwel gestrekt (coach: 160-170 graden). |
| Kniehoek bij de catch (`catchTooOpen`) | hoogstens 75 graden | Bij de catch zijn de benen gebogen. |
| Monotone heupbeweging in de drive (`hipNotMonotonic`) | minstens 80% van de stappen in de driverichting (heup gladgestreken, Gauss 0,1 s) | In de drive gaat de heup niet heen en weer; een fout kader laat dat wel zien. |
| Stilstaand voetpunt (`anchorMoves`) | robuuste spreiding (1,4826 · MAD) van de zekere enkels in bootcoördinaten onder 0,8 T, alleen met minstens 10 zekere enkelframes | Het voetpunt staat vast in de boot. De MediaPipe-enkel is zelf ruw (J06, goed kader: 0,28 tot 0,67 T); een drempel van 0,4 T keurde daarom 10 van 11 goede J06-slagen af. Dit is dus een grove controle. |

Fusie per slag (patroon van hoofdstuk 15): het hull-kader wordt getoetst (ok-aandeel plus de controles hierboven). Haalt het alles, dan is de bron `hull`. Faalt het en haalt het **heupgemiddelde-kader** (zelfde controles met het heupgemiddelde als boot) alles, dan wordt het profiel van die slag uit het heupgemiddelde genomen (bron `hipMean`, in de tabel "heupgem. (hull onwaarschijnlijk)"). Falen beide, dan blijft het hull-profiel staan maar is de slag **onzeker** (grijs, met de gefaalde controles in het Nederlands in de tabel, bijv. "slide te kort voor plausibel", "benen niet gestrekt bij finish"). Bij een clip zonder bruikbaar hull-kader blijft het hele kader het heupgemiddelde (zonder controles).

Uitkomst (zelfde runs als hierboven, `eval/boat-compare.mjs`): **J06** 10 van 11 slagen betrouwbaar (slag 6: slide 0,48 T, onzeker), drive 30/80/100 ongewijzigd. **J07** 8 van 9 slagen onzeker (meest `slideShort` en `hipNotMonotonic`, soms `legsNotExtended`); alleen slag 5 slaagt. **J03** 2 van 9 betrouwbaar: de slagen rond het gat waarin de roeier uit beeld is (slag 2, 4, 5) falen op slide, monotonie en enkelspreiding, en slagen 3, 6, 8, 9 op de kniehoek bij de finish (113 tot 143 graden) of een korte slide. In het heupgemiddelde-kader slaagde geen enkele afgekeurde slag, dus er is niets naar `hipMean` omgeschakeld; dat pad is alleen met synthetische data getest (`tests/strokeAssess.test.ts`). De pieken over alle slagen (ook de onzekere) staan in de tabel hierboven; de gemiddelden van de betrouwbare slagen alleen zijn bij J03 en J07 gebaseerd op te weinig slagen om iets te zeggen.

**Pols: onderarmtoets en terugval (fase 1e.6, `gates.ts`)**. Op J06 hadden 4 van 11 slagen geen armdata. Oorzaak (gecontroleerd met een contactvel, `eval/out/wrist-J06-polspoort.png`): de gemeten pols zit gewoon op de hand, maar de pols-poort verwierp ruim 20% van de frames omdat de pols onder de kniehoogte lag: het MediaPipe-kniepunt ligt bij de gebogen knie hoog, terwijl de hand bij de catch op de handgreep (lagere hoogte) zit. Daardoor lag de dekking van de armen op 0,69 tot 0,71, vlak onder de grens van 0,70 per slag voor een geldig segment; 4 slagen vielen er net onder. Oplossing: de regel "onder de knie" is voor de segmentberekening vervangen door een **identiteitstoets via de onderarm** (`forearmCheck`): de pols moet op 0,6 tot 1,5 maal de mediane onderarmlengte van de elleboog liggen (zonder zichtbare elleboog geldt de oude regel); de sprongtoets blijft. Daarnaast levert `wristTrack` een terugval: een verworpen of ontbrekende pols wordt, tot 0,4 s van een geldig frame, afgeleid uit elleboog + onderarmlengte langs de laatste bekende onderarmrichting, en per slag staat het afgeleide aandeel in `CycleProfile.armsDerivedFraction` (de tabel meldt "pols voor N% afgeleid" boven 20%). De haaldetectie op de handpositie (`cycle.ts`) gebruikt nog de oude strikte poort, om de scoringsresultaten niet te veranderen.

Armdekking per slag op J06 (voor/na): 0,70 0,00 0,71 0,70 0,00 0,70 0,00 0,70 0,00 0,70 0,70 -> 1,00 voor alle 11 slagen (afgeleid aandeel 0: de onderarmtoets alleen was voldoende); volgorde drive ok bij 11 van 11 slagen (was 7, 4 zonder oordeel), drive-pieken 30/80/100 (armen 89 tot 100 per slag). J03: armdekking 0,73-1,00 -> 1,00 voor alle slagen; de drive-armpiek zakt van 100 naar 92 omdat er nu frames bij komen die eerst verworpen werden, en één slag meer krijgt "armen en rug te vroeg". J07: alle slagen dekking 0,71-0,99 -> 1,00.

**Beperking**: alleen translatie; bij veel camerazoom of rotatie (kantelen) is de bootverplaatsing een benadering. Clips met matig contrast of veel bewegend water (J07) geven een kader dat wel ok meldt maar niet klopt; de kwaliteitsvlag per slag vangt dat nog niet af (zie validatie).


**Getikt bootpunt en pixelstap in de app (fase 2c)**. Dezelfde `HullTracker` draait nu ook op een getikt bootpunt (voetenbord of boeg): `new HullTracker(DEFAULT_TAP_TRACK, tap)`. In plaats van de romp-strook zoekt hij hoeken in een schijf van `tapRadiusT` (0,8) romplengtes rond het punt (voorspelde plek = tik + huidige verplaatsing; het lichaam wordt niet uitgemaskerd), met 60 punten en een marge van 48 px. Poort, consensus en vertrouwen zijn die van de romp. Eén verschil: na een mislukte meting (een riem of been bedekt even de schijf) wordt de doorgeschoven verplaatsing pas na `absFallbackAfterSec` (1,5 s) vervangen door de absolute voorspelling uit het heupgemiddelde; direct terugvallen gaf op J06 een sprong van 78 px die nooit meer herstelde (het heupgemiddelde wijkt tientallen pixels af van de boot). Uitkomst per frame in `Frame.tap` (zelfde vorm als `Frame.boat`); `buildBoatFrame(..., 'tap')` geeft daar een bootkader van (bron `tap`, `tap-interp`).

Bootkader per slag met drie technieken (`assessedProfiles`, prioriteit romp, getikt punt, heupgemiddelde): het eerste gemeten kader dat de fysische controles (tabel hierboven) en het ok-aandeel haalt wint (bron `hull` of `tap`); haalt geen enkel gemeten kader ze maar het heupgemiddelde wel, dan `hipMean`; anders is de slag onzeker. Het beenmodel (`legModel`) kiest op dezelfde manier per slag de eerste referentie die een mogelijk been geeft (`LegStrokeInfo.hull/tap/hipMean`), en vloeit tussen slagen over (gewichten per bron). Het getikte punt is ook een schatter voor het voetanker (`tik`, vertrouwen 0,35, in `legModel` via `fuse`), maar alleen als enkels en catch-regel niets opleveren: het voetenbord en de MediaPipe-enkel liggen enkele tienden romplengte uit elkaar, dus bij onenigheid zou de tik de goede schatters alleen onterecht afstraffen.

Tik per clip (`lab/eval/manifest.json`, `footTap`, genormaliseerd in het volledige beeld op het beginframe): J06 (0,6594; 0,4491) op de schoen van de slagroeier net voor de hiel, J07 (0,6615; 0,5704) op de schoen onder het onderbeen, J03 (0,2448; 0,4963) op het einde van het blauwe onderbeen van de slagroeier (deels door riet bedekt). Gekozen op het beginframe (`ffmpeg`, 6x uitgezoomd bekeken); de precisie is enkele pixels, een goede tik hoeft niet nauwkeurig te zijn.

**Pixelstap op de telefoon**: `core/Hull.kt` is een 1:1 Kotlin-port (zelfde rekenvolgorde, Float32 waar het lab Float32Array gebruikt) met herbruikbare buffers; de luma (Y-plane) van het gedecodeerde frame is de grijswaardenafbeelding, de uitsnede wordt 1:1 uit de Y-plane geknipt (`LumaCrop`, met videorotatie). Geen OpenCV: het zou calcOpticalFlowPyrLK en goodFeaturesToTrack leveren, maar de uitkomst zou van het lab afwijken (andere gradiënt, ander venster), de golden-pariteit van de gate-, vertrouwens- en hold-logica zou alleen statistisch te toetsen zijn en de APK groeit met tientallen MB native code. Pariteit: `HullTest` en `lab/eval/golden.mjs` (blok `hull-synthetic.json`): op een synthetische reeks met uitval en herstel is de afwijking Kotlin tegen TypeScript 7e-10 px, met identieke ok-vlag en inlier-aantallen. Voor de snelheid heeft `HullParams` twee knoppen: `pyramidLevels` (4 in het lab, 2 in `APP_HULL`) en `predictMotion` (startschatting per punt = de laatste verplaatsing van de boot). Op J06 geeft dat dezelfde 10 van 11 betrouwbare halen (verschil met de lab-standaard in tx/ty: mediaan 0,7 px, p95 2,7 px).


## 15. Ontwerppatroon: meerdere schatters met vertrouwen en een fusiestap (PLAN.md §3b)

Elke kernmeting kan uit meerdere onafhankelijke technieken komen. Code: `src/analysis/estimate.ts`.

- `Estimate<T> = { value, confidence (0..1), source }`; een schatter levert een `Candidate<T>` (waarde of `null`, vertrouwen, bronnaam). De volgorde van de kandidaten is de prioriteit.
- `fuse(kandidaten, { agree, blend, minConfidence, disagreementPenalty, onDisagree })`: de eerste bruikbare kandidaat is primair; kandidaten die het eens zijn worden vertrouwensgewogen gecombineerd (de bron wordt dan `a+b`); bij onenigheid daalt het vertrouwen met `disagreementPenalty` en kan `onDisagree` een andere winnaar kiezen (de bron krijgt `(oneens: x)`). Valt de primaire weg, dan wordt de volgende vanzelf primair. `pointFuse(tol)` geeft `agree`/`blend` voor punten in pixels.
- De gebruikte bron en het vertrouwen worden bewaard (`BoatFrame.estimate[i]`, `LegModel.anchorInfo.estimate`) en getoond: het segmentpaneel noemt de bootreferentie en markeert onzekere slagen.

**Nu volgens het patroon**:

| Meting | Schatters (prioriteit) | Stand |
|---|---|---|
| Bootkader | romp-volgen (hull-KLT) → getikt bootpunt (KLT, fase 2c) → [later: dol/rigger volgen] → heupgemiddelde | Per frame bron `hull`/`tap`, `hull-interp`/`tap-interp`, `hipMean-bridge`, of heel de clip `hipMean`; de overgangen volgen vaste regels in `buildBoatFrame` (dekking, overbruggingsduur) |
| Bootkader per slag | hull-kader → getikt-punt-kader (ok-aandeel + fysische controles) → heupgemiddelde-kader (zelfde controles) → onzeker | `assessedProfiles` (hoofdstuk 14); de controles zijn een onafhankelijke vertrouwensbron |
| Pols | gemeten pols (sprong- en onderarmtoets) → elleboog + onderarm | `wristTrack` met bron per frame (hoofdstuk 14) |
| Voetanker | zekere enkels in het bootkader → catch-regel → getikt voetpunt (alleen als beide ontbreken) | `fuse` in `legModel`: 'enkels', 'catchregel', 'tik'; de catch-regel wint bij onenigheid |

**Nog te migreren** (niet in deze fase gedaan, bewust geen grote ombouw):
1. **Catch/finish**: nu een instelling `strokes.method` ('hand' of 'cycle'); moet worden: lichaamshoeken, handpositie, riemhoek, blad in/uit water en coach-markering als schatters met vertrouwen per haal.
2. **SPM**: nu uit de haalperiode; moet worden: periode van het signaal, catch-tot-catch, (live) GPS-snelheidsschommeling.
3. **Zijdekeuze en richting** (hoofdstukken 3 en 4): nu één regel met een zekerheid; kan worden samengevoegd uit meerdere signalen (neus/schouder, beweging, bootvorm).
4. **Roeier volgen** (ROI-volgkader): nu alleen torso-volgen; later persoonsdetector + tracker en zitplaatsvolgorde.
5. **Kniepositie**: gemeten knie en IK-knie worden nu met een vaste menging gecombineerd (`maxKneeBlend`); kan een `fuse` met vertrouwen worden.
6. **Pols-poort** (`gates.ts`): de segmentberekening gebruikt nu `wristTrack`, maar de haaldetectie op de handpositie (`cycle.ts`) gebruikt nog de harde strikte poort; die kan een vertrouwen per pols worden.
7. **Bootkader**: dol/rigger-volgen en de één-tik-voetenbord als echte kandidaten in `fuse` in plaats van vaste regels in `buildBoatFrame`.

## 16. Volgorde in ms, kentallen per haal, O-diagram, web (fase 4)

Code: `lab/src/analysis/segments.ts` (`sequenceTiming`) en `lab/src/analysis/strokeMetrics.ts`; Kotlin: `android/core/.../Segments.kt` en `StrokeMetrics.kt`. Alles pure functies, in lab en kern gelijk (golden: `scn.*.kentallen`, `O-diagram`, `volgorde-timing`) en met eigen unit-tests (`lab/tests/sequence.test.ts`, `strokeMetrics.test.ts`, `StrokeMetricsTest.kt`). Wat elk kental betekent en hoe betrouwbaar het is staat in [`fase-4-notities.md`](fase-4-notities.md).

### 16.1 Volgorde en timing in ms (`sequenceTiming`)

Invoer: het cyclusprofiel van één haal (hoofdstuk 11: piektijden, curven op 201 punten, kwaliteit). Uitvoer: per segment de **piektijd in ms** (drive vanaf de catch, recover vanaf de finish), de **starttijd** (eerste moment waarop de curve 20% van de eigen piek bereikt), de afwijkingen met hun voorsprong in ms, en een oordeel.

- **Drive (benen -> rug -> armen):** `trunkBeforeLegs` (rug opent te vroeg) als de rugpiek minstens `marginMs` vóór de benenpiek valt; `armsBeforeLegs` (armen buigen te vroeg) idem voor de armen. Dat zijn dezelfde regels als `sequenceChecks` (hoofdstuk 11), met een marge.
- **Recover (armen en rug eerst, benen laatst):** `legsBeforeArms` / `legsBeforeTrunk` (slide te vroeg) als de benen minstens `marginMs` vóór de armen respectievelijk de rug hun (negatieve) piek hebben. De onderlinge volgorde van armen en rug wordt niet beoordeeld.
- **Marge en stelligheid:** een verschil kleiner dan `marginMs` = 50 ms telt als "klopt" (de ms blijven zichtbaar). Van 50 tot `firmMs` = 100 ms is een afwijking alleen "mogelijk" (`firm = false`, zwakkere tekst); vanaf 100 ms mag ze stellig gemeld worden. Onderbouwing: (1) het profielraster is ~12 ms, de piekkeuze op een afgevlakte curve ruist ~25 ms; (2) een venster dat de catch 0,15 s te laat neemt verschuift het verschil tussen rug- en benenpiek tot 45 ms (p90, J06 met coach-halen) en kan de benenpiek ineens laten verdwijnen; een venster dat te vroeg begint verschuift het nauwelijks (maximaal 11 ms bij 0,3 s vroeger); (3) de gedetecteerde catch heeft binnen een clip een spreiding van 0,06 s (J06) tot 0,19 s (J07). Dus onder 50 ms is niets te zeggen, tussen 50 en 100 ms "mogelijk", daarboven stellig; de verhoudingen blijven afhankelijk van een goede bootreferentie (zie hieronder).
- **Oordeel:** `ok` (geen afwijking), `early` (een of meer afwijkingen), `unknown` (een van de drie pieken ontbreekt; geen uitspraak).
- **Zekerheid `statement`:** `firm` als de haal betrouwbaar is, de armen gemeten zijn (afgeleid aandeel <= 50%) **en** de bootreferentie gemeten is (romp of voetenbord, niet het heupgemiddelde: dat is een benadering en gaf op J06 de enige afwijkingen die het lab met coach-halen niet ziet); `tentative` in alle andere gevallen met pieken (de app toont dan "onzekere haal: geen uitspraak over de volgorde", de ms blijven in de database); `none` als er niets te zeggen valt of het profiel ongeldig is.
- Alleen deze uitspraken worden gedaan: wat de data betrouwbaar toont (piekvolgorde en -verschil bij een zeker bootkader). Er wordt niets over kracht gezegd.

### 16.1b Fasecalibratie van de haalmarkeringen (waarom het O-diagram eerst "scheef" was)

De gedetecteerde catch en finish liggen systematisch **later** dan de markeringen van de coach (blad in/uit het water). Mediaan van (gedetecteerd min coach), per clip: handmethode catch +0,29 / +0,29 / -0,12 s en finish +0,31 / +0,28 / +0,29 s (J03 / J06 / J07); cyclusmethode catch +0,06 / +0,08 / -0,16 s en finish +0,28 / +0,26 / +0,24 s. Bij een drive van 0,7 s is 0,3 s zo'n 40% van de haal. Een O-diagram, een profiel of een volgorde-uitspraak op het gedetecteerde venster kijkt dus naar de verkeerde 40% van de haal: de benen lijken de hele drive vlak, de armen beginnen al na 5% en de rug piekt halverwege. Met de coach-markeringen is de volgorde benen < rug < armen in **10 van 10** geldige halen van J06; met de gedetecteerde halen maar in 5 van 11; met het gedetecteerde venster 0,29 s vroeger (`calibrateCycle`, `PHASE_CALIBRATION`) weer in 10 van 10 (J06) en 3 van 3 (J03). Het was dus een venster-/definitieverschil, geen fout in de resampling, de smoothing of de segmentdefinities (de som van de drie segmenten is exact het handvat, getest). De kentallen, het O-diagram en de volgorde-analyse gebruiken daarom het gecalibreerde venster; de markeringen in de speler, de SPM en de betrouwbaarheidscontroles (afgesteld op de gedetecteerde markeringen) blijven ongewijzigd. De calibratie is in-sample bepaald op drie clips en de catch per clip kan tot 0,4 s afwijken (J07 handmethode); een venster dat te vroeg begint kost weinig (zie 16.1), een venster dat te laat begint verliest de benenpiek.

### 16.2 Handvatbaan en kentallen (`strokeKpis`)

Per haal (catch `c`, finish `f`, volgende catch `n`) worden de segmentsnelheden uit hoofdstuk 11 (de reeks van de gekozen bron per haal: `AssessedStrokes.series`) gebruikt, in **T/s** (T = romplengte schouder-heup). Die snelheden komen uit een Gauss (sigma 0,06 s, symmetrisch) en een centrale differentie: samen **zero-phase** (geen vertraging), wat bij een analyse achteraf de juiste keuze is; het kost wel wat scherpte bij snelle keerpunten (de piek van een snelle keer wordt iets afgevlakt).

1. **Knooppunten:** `c`, elk beeld tussen `c` en `n`, `f` en `n`; snelheden lineair geïnterpoleerd. Elk segment heeft minstens 90% meetpunten nodig en gaten tot 0,3 s worden lineair overbrugd, anders is de haal ongeldig (`coverage`).
2. **Handvatsnelheid** `v_h = v_benen + v_rug + v_armen`; **positie** `p(t) = ∫ v_h dt` (trapezium) vanaf de catch. **Haallengte** `L = p(f)`, minimaal 0,3 T (anders `length`).
3. **Lus sluiten:** de handvatbaan hoort na de recover terug te zijn bij het beginpunt. De rest `p(n)` (drift van de bootreferentie) wordt in de recover lineair weggehaald; is `|p(n)|/L` > 25%, dan is de haal onbetrouwbaar voor de vorm (`drift`). Dit is ook de kwaliteitsmaat van de bootreferentie.
4. **Positie als % van de haal:** `x = p/L` (0 = catch, 100% = finish).
5. **Haal:** lengte `L` (T, of m), **maximale snelheid** `max v_h` in de drive, **positie van het maximum** (`x` op dat moment), **gemiddelde snelheid** `L / stuwtijd`.
6. **Ritme:** tempo `60/(n-c)`, stuwtijd `f-c`, recovertijd `n-f`, **ritme** = recovertijd als % van de stuwtijd.
7. **Drukopbouw:** de plek `x` waar `v_h` voor het eerst 70% van het maximum haalt; **drukafbouw:** de plek waar `v_h` voor het laatst nog 90% van het maximum heeft (de definities van de coach; interpolatie tussen knooppunten).
8. **Keersnelheid** (afstand `d` = 0,10 m, in T gerekend: `d/T`; zonder lengte van de roeier 0,2 T): inpik = de tijd die het handvat nodig heeft voor de laatste `d` vóór de catch (in de recover) en voor de eerste `d` ná de catch (in de drive). **Voor** = tijd als % van de recovertijd, **na** = tijd als % van de stuwtijd, **complete inpik** = (voor + na) / (stuwtijd + recovertijd). Uitpik: spiegelbeeld rond de finish (voor = laatste `d` van de drive, % stuwtijd; na = eerste `d` van de recover, % recovertijd). Hoe lager, hoe compacter de keer.
9. **Aandeel benen/rug/armen:** de netto verplaatsing per segment over de drive (`∫ v_s dt`) gedeeld door de som (de som is de haallengte), in %. Per segment ook **lengte**, **maximale snelheid**, **positie van het maximum** (in % van de handvatpositie) en **gemiddelde snelheid** (lengte / stuwtijd).
10. **O-diagram:** de vier snelheden (handvat, benen, rug, armen) als functie van de handvatpositie `x` op 101 punten (0..100%), apart voor de drive (positief) en de recover (negatief; `x` loopt dan terug van 100% naar 0%). Een lopend maximum/minimum van `x` maakt de abscis monotoon; tussen knooppunten wordt lineair geïnterpoleerd. Samen vormen drive en recover een gesloten "O".
11. **Samenvatting:** gemiddelde en standaarddeviatie per kental, gemiddeld O-diagram, alleen over **betrouwbare halen met een geldige handvatbaan** (onzekere halen kun je expliciet kiezen en worden gemarkeerd, maar tellen niet mee).

### 16.3 Eenheden, kwaliteit, web en vergelijking

- **T naar meter:** `T = 0,29 x lichaamslengte` (schouder op 0,818 en heup op 0,530 van de lengte, Drillis & Contini, dus 0,288; afgerond 0,29). De spreiding tussen personen is ca. ±7% (bouw), en bij een schuin camerastandpunt of een gedraaide romp lijkt T korter. Een kental in m of m/s heeft dus een systematische onzekerheid van ca. 7% bovenop de meetruis; verhoudingen (%, aandelen, posities) zijn daarvan vrij. Zonder lengte worden T en T/s getoond; de keersnelheid-afstand is dan 0,2 T (aangenomen T = 0,5 m).
- **Kwaliteitsindicatie** per sessie: romplengte in beeldpixels, beelden per seconde en een **geschatte** positiefout (aangenomen 2 pixels ruis per punt, gedeeld door de romplengte in pixels; niet gemeten tegen een referentie).
- **Web:** tien assen (haallengte ↑, inpiksnelheid ↓, drukopbouw ↓, positie van de benenpiek ↓, rugpiek =, armpiek ↑, drukafbouw ↑, uitpiksnelheid ↓, recovertijd ↑, positie van de handvatpiek ↑), elke as = kental / kental van de referentie x 100%. De pijlen zijn de richtlijn uit de roei-literatuur (zie notities), geen wet.
- **Vergelijking** (`compareKpis`): verschil in % van de referentie; binnen 10% neutraal, daarbuiten goed of slecht volgens de richting van "beter" (bij "gelijk" altijd slecht).
- **Hoeken in de tijd:** een hoeksignaal (knie, heup/romp, elleboog) wordt per haal op 101 punten van catch tot volgende catch gesampled (echte tijd); de band is p25-p50-p75 per punt over de betrouwbare halen (minstens 3 waarden per punt).

### 16.4 O-diagram v0.4.1: keerpunten, benen uit de kniehoek, gemiddelde van de beste halen

Aanleiding (coach, vergelijking met een rapport van een andere aanbieder): het O-diagram was niet "strak" (benen bleven ~1,8 T/s tot het einde, de handvatlus sloot niet bij 100% (4,8 T/s), het gemiddelde was ruizig) en hij wilde **het gemiddelde van 5 goede halen**. Code: `strokeMetrics.ts` (`turningCycle`, `strokeOdiagram`, `selectStrokes`), `segments.ts` (`kneeLegVelocity`, `withKneeLegs`); Kotlin: `StrokeMetrics.kt`, `Segments.kt`; golden `odSummary`; tests `odiagram.test.ts`, `OdiagramTurnTest.kt`.

**1. Lus sluiten: venster van keerpunt tot keerpunt (`turningCycle`).** Handvatpositie `p(t) = integraal van de handvatsnelheid`. Catch = het minimum van `p` (meest voorwaarts), finish = het maximum (meest achterwaarts), volgende catch = het volgende minimum, elk gezocht binnen +-0,45 s rond de gecalibreerde markering (`TurnParams`), verfijnd met een parabool door de drie punten rond het extreem. Ligt het extreem op de rand van het zoekvenster of buiten de data, dan is er geen keerpunt (reden `turning`, de haal telt niet mee). De snelheid is daar per constructie ~0, dus het O-diagram begint en eindigt op nul. Zoekvenster-onafhankelijk: op J06 geven de coach-markeringen en de gedetecteerde+gecalibreerde markeringen **exact dezelfde** keerpunten (alle 11 halen). De keerpunten liggen 0,15-0,3 s vóór de coach-catch en ca. 0,26 s ná de coach-finish (het blad is dan al uit het water, het handvat gaat nog even door): zo werkt ook de x-as van het voorbeeld-rapport.

**2. Benen uit de kniehoek (`kneeLegVelocity`): getest en verworpen, zie 16.4b.** Hypothese: `benen = d/dt(heup - voetanker)` neemt elke heupbeweging mee (zwaai van de heup met de romp, fout in de bootreferentie). Alternatief: per beeld de kniehoek (heup-knie-enkel, zichtbaarheid >= 0,3) en de vaste lengtes dij `a` en onderbeen `b` (mediaan over de clip) geven de afstand heup-enkel `d = sqrt(a^2 + b^2 - 2ab cos(hoek))`; horizontaal `sqrt(d^2 - dy^2)` met `dy` het hoogteverschil heup-enkel; dezelfde Gauss (0,06 s) en differentie. Bij een gestrekt been is `d(d)/d(hoek)` ~0: de benen dragen dan niets meer bij. **Rest:** armen = pols - schouder en het handvat (gemeten) blijven; `romp = handvat - benen - armen`, dus de som is exact het handvat (1e-15). Wat de benen niet doen maar de heup wel (zwaai met de romp, referentiefout) komt zo bij de romp, waar het bij hoort.
Poort: de kniehoek-methode geldt alleen als minstens 60% van de beelden heup, knie en enkel heeft en minstens 35% van de beelden een kniehoek van 140 graden of meer (het been strekt in elke haal); anders blijft de heup-definitie. In-sample: J06 0,47, J03 0,61, J07 0,25 (J07: enkel maar 53% zichtbaar, mediane kniehoek 90 graden).

**Historisch (eerste versie van 0.4.1, door 16.4b vervangen: de laatste rij met kniebenen is niet wat de app nu doet).** Gemeten (golden-invoer, coach-halen; "betrouwbaar" = betrouwbaar en geldige handvatbaan; piekplaats = % van de haal; O-diagram-gemiddelde):

| J06 | halen | h bij 0% / 100% (T/s) | benen 60-100% / 80-100% (T/s) | piek benen / rug / armen (% van de haal) | piekwaarden benen / rug / armen |
|---|---|---|---|---|---|
| 0.4.0 (gecalibreerd venster, heupbenen, alle betrouwbare) | 10 | 0,74 / **4,52** | 1,49 / 1,45 | 10 / 62 / 100 | 2,02 / 2,07 / 1,91 |
| keerpunten + heupbenen | 10 | 0,05 / 0,01 | 0,97 / 0,53 | 11 / 49 / 79 | 2,02 / 2,08 / 1,92 |
| gecalibreerd venster + kniebenen | 10 | 0,74 / 4,52 | 0,05 / -0,05 | 14 / 68 / 100 | 1,91 / 3,39 / 1,91 |
| keerpunten + kniebenen, alle betrouwbare | 10 | 0,05 / 0,01 | -0,04 / -0,05 | 14 / 52 / 79 | 1,84 / 3,42 / 1,92 |
| **0.4.1: keerpunten + kniebenen, 5 beste (halen 3, 5, 7, 9, 10)** | 5 | **0,00 / -0,00** (recover -0,05 / -0,00) | **-0,03 / -0,08** | **16 / 51 / 74** | 1,83 / 3,38 / 1,98 |

Gedetecteerde halen (handmethode, gecalibreerd) geven voor J06 dezelfde 5 halen en dezelfde uitkomst. De volgorde benen < rug < armen klopt per haal in 10 van 10 (alle betrouwbare) en 11 van 11 (alle geldige). **Kanttekening:** de rug-piek wordt 3,4 T/s (was 2,1): het deel van de heupbeweging dat de benen volgens de kniehoek niet doen, is nu rug. Dat is de consequentie van de definitie, geen verbetering van de meting; de fysieke betekenis (zwaai van de romp met de heup) is aannemelijk maar niet gevalideerd. De benen leveren nu ca. 61% van de haallengte (was ca. 45%) en zijn na ca. 48% van de haal uitgewerkt.
J07: de poort laat de kniehoek niet toe (0,25), dus heupbenen zoals voorheen (geen verslechtering; zonder poort daalde de volgorde van 3 van 6 naar 1 van 5). Met coach-halen blijft 1 betrouwbare haal met gemeten bootreferentie over (h 0,00 / -0,03 T/s, benen 60-100% 1,04), met gedetecteerde halen geen. J03: kniebenen toegestaan, maar geen haal haalt de selectie (de keerpunten van de meeste halen liggen aan de rand van het zoekvenster of de bootreferentie drift >25%); eerder was er 1 haal met h(100%) = 4,3 T/s.

**Venster voor kentallen en volgorde: ongewijzigd.** Gemeten (drive-volgorde ok / early / unknown, alle halen met coach-markeringen): J06 gecalibreerd 11/0/0, keerpunten 11/0/0 (heupbenen), met kniebenen 10/1/0; J03 gecalibreerd 7/1/1, keerpunten 5/1/3, gecalibreerd+kniebenen 5/3/1; J07 beide 2/7/0. De keerpunten en de kniebenen zijn voor de volgorde dus niet beter (J03 slechter), en de tijd-kentallen (stuwtijd, ritme, keersnelheid) zijn per definitie op de markeringen van catch en finish gebaseerd (de drive tussen keerpunten is 1,2 s tegen 0,75 s). Kentallen, volgorde en de tijdgrafiek blijven dus op het gecalibreerde venster met de heupdefinitie; alleen het O-diagram gebruikt de keerpunten en de kniebenen. Gevolg: de benenkentallen (aandeel, piek) in de tabel zijn heupgebaseerd en kunnen iets afwijken van de O-diagram-vormen.

**3. Beoordeling op het gecalibreerde venster (app).** De controles op de bootreferentie (slide, kniehoek, monotonie) horen bij de echte drive. Op het (te late) gedetecteerde venster viel de referentie bij 6 van de 11 J06-halen terug op het heupgemiddelde (alleen 2 halen met gemeten bootreferentie); op het gecalibreerde venster zijn dat er 10 (lab: 10 van 10 geldige halen, ook met de coach-halen). Het sessie-overzicht beoordeelt de halen daarom op het gecalibreerde venster (`AnalysisResult.calibratedAssessed`); de speler gebruikt nog de beoordeling op het gedetecteerde venster.

**4. De 5 beste halen (`selectStrokes`).** In aanmerking: betrouwbaar, gemeten bootreferentie (romp of voetenbord, niet het heupgemiddelde), geldige kentallen (gecalibreerd venster) en een geldig O-diagram (keerpunten). Daaruit de `n = 5` die het meest op elkaar lijken: voor elke haal `score = RMS(h_i - h_mediaan) / RMS(h_mediaan) + |stuwtijd - mediaan| / mediaan + |haallengte - mediaan| / mediaan`, met `h` het handvatsnelheidsprofiel in de drive op 101 punten, stuwtijd en haallengte op het keerpuntvenster. De 5 laagste scores winnen (gelijk: laagste index). Zijn er minder dan 5 in aanmerking, dan zijn het er allemaal; minder dan 3 geeft een waarschuwing (`MIN_GOOD_STROKES`). De coach kan haal voor haal in- en uitsluiten (alleen halen die in aanmerking komen); de keuze staat per sessie in Room (`selectionJson`, schema 2) en geldt voor het O-diagram, het gemiddelde en de spreiding van de kentallen en het web. Waarom deze criteria: het handvatprofiel is onafhankelijk van de benen/rug-definitie en van de bootbron; stuwtijd en haallengte houden halen met een afwijkend ritme of een afgekapte slag eruit. Niet onderbouwd met coach-gegevens: er is geen "goede haal"-label; "goed" betekent hier "representatief en technisch bruikbaar".

**5. Rapport en scherm.** Kerngetallen (A.1-A.9) en conclusies (B.1-B.6) komen uit `ReportModel` (`buildReport`); scherm en PDF tonen dezelfde tekst. De bijlagen geven bron en onderbouwing per nummer, de halen met bootbron en markeringen (C), marges en indicatieve kentallen (D), T en versies (E).

### 16.4b Herziening na toetsing (v0.4.1): benen blijven heupgebaseerd, één definitie per rapport

De eerste versie van 16.4 liet de benen uit de kniehoek komen. De toets tegen de literatuur (Kleshnev e.a.: benen ca. 45-60% van de handvatverplaatsing, rug 25-35%, armen 15-25%; benenpiek in het eerste derde van de drive; de rug mag in het eerste derde de benen niet overtreffen; in de recover dragen de benen het laatste deel vóór de catch) liet zien dat dat fout was: de benen kregen 11% van de haal en de rug 60%, en in de recover bewogen de benen minder dan de rug. De kniehoek is op het water (verborgen enkel, ruis) te klein om als slide te dienen en het restant ging naar de rug. Gemeten op J06 (coach-halen, keerpuntvenster, 10 halen; aandeel = verplaatsing over de haal):

| definitie | aandeel benen / rug / armen | benen 60-100% van de haal (T/s) | rug in het eerste derde (T/s) vs benen | recover 0-40% van de positie: benen / rug (T/s) | rugpiek (T/s) |
|---|---|---|---|---|---|
| (a) heupbenen, keerpuntvenster | 37 / 33 / 30 | 0,95 | 0,54 < 1,63 ja | -2,33 / -0,81 | 2,1 |
| (b) kniebenen | 10 / 60 / 30 | -0,04 | 1,27 > 0,90 nee | -0,60 / -2,54 | 3,4 |
| (c) heupbenen x kniehoek-slot (160-175 graden), restant bij de rug | 30 / 40 / 30 | 0,50 | 0,54 < 1,63 ja | -2,33 / -0,81 | 2,5 |
| (c) slot 150-170 graden | 22 / 48 / 30 | 0,16 | ja | -2,33 / -0,81 | 3,2 |

Hoe minder de benen in de laatste 40% doen, hoe verder het aandeel van de benen onder de literatuur zakt en de rug erboven komt: "benen naar 0 na gestrekte benen" en "benen 45-60% van de haal" sluiten elkaar met deze videometing uit. Gekozen: **(a) heupbenen** (past het best op de literatuur: aandeel op de 5 gekozen halen 53 / 29 / 18%, benen eerst, recover benen vooral het laatste deel). De wens van de coach dat de benen na het strekken naar nul gaan wordt dus niet volledig gehaald: benen 60-100% van de haal 0,97 T/s tegen 1,49 voorheen (80-100%: 0,53 tegen 1,45), voornamelijk door het keerpuntvenster; de rest van de heupbeweging in dat deel is door de meting niet van de romp te scheiden. De kniehoek-code is uit de kern verwijderd (de proefscripts staan niet in de repo).

**Eén definitie per rapport.** Handvat- en segmentkentallen (haallengte, snelheden, posities, aandelen, keersnelheden, drukopbouw/-afbouw) en het O-diagram komen uit het keerpuntvenster (`strokeOdiagram`): de handvatbaan tussen de keerpunten is de echte haal (J06 ca. 3,0 T = 1,5 m; op het gecalibreerde venster was dat 2,1 T). Tijdkentallen (tempo, stuwtijd, recovertijd, ritme) blijven op de gecalibreerde catch/finish. De volgorde-uitspraken houden hun eigen, eerder getoetste definitie (heupbenen op het gecalibreerde venster; op de keerpunten klopte de volgorde minder vaak, J03 5 tegen 7 halen) en dat staat in bijlage B.2.

**Eén beoordeling (betrouwbaar/onzeker).** De controles op de bootreferentie (slide, kniehoek, monotonie) horen bij de echte drive; ze worden nu overal op het gecalibreerde venster gedaan (`AnalysisResult.compute`, dus ook in de speler). Gemeten (golden-invoer, betrouwbaar / met gemeten bootreferentie):

| clip | coach-markeringen | gedetecteerd, ongecalibreerd | gedetecteerd + gecalibreerd |
|---|---|---|---|
| J06 | 10 / 10 | 7 / 2 (hullcontrole `slideShort` faalt bij 9 van 11) | 10 / 10 |
| J07 | 1 / 1 | 1 / 1 | 1 / 1 |
| J03 | 2 / 2 | 0 / 0 | 1 / 1 |

De gecalibreerde beoordeling volgt dus de beoordeling met coach-markeringen (de waarheid) en is niet soepeler: J07 en J03 blijven onzeker (J03 haalt er zelfs 1 minder dan met coach-markeringen). Het ongecalibreerde venster kapt de slide af (de drive begint 0,3 s te laat) en keurde daarmee ten onrechte af. (De eerdere notitie "slideShort 4 -> 8 bij verschuiven" ging over het verschuiven van een al juist venster in de andere richting.) "Betrouwbaar" betekent nu: controles gehaald **én** geldige handvatbaan (keerpunten gevonden, drift onder 25%), zodat de teller, de halenlijst en het gemiddelde dezelfde halen bedoelen.

### 16.5 Plausibiliteitstoets (`npm run plausibility`, `PlausibilityTest.kt`)

Elke analysewijziging moet deze toets halen voordat ze bij de coach komt (PLAN.md). De toets draait de pijplijn van de app (beoordeling op het gecalibreerde venster, O-diagram op de keerpunten, 5 beste halen) over J03, J06 en J07, met coach-markeringen en met gedetecteerde markeringen, en geeft per toets PASS / WARN / FAIL met de gevonden waarde. FAIL breekt de Kotlin-test; WARN is informatief. Videometing is een benadering van de werkelijkheid; de literatuurgrenzen zijn daarom WARN, de interne consistentie en de natuurkundige hoofdlijnen FAIL.

| toets | grens | bron / redenering | ernst |
|---|---|---|---|
| som = handvat | 1e-6 | definitie: benen + rug + armen is het handvat | FAIL |
| lus sluit | handvat bij 0% en 100% <= 0,5 T/s | keerpunten: het handvat staat daar stil; 0,5 T/s is ca. 10% van de piek (eis coach) | FAIL |
| aandelen | benen 40-65, rug 20-40, armen 10-30 % | Kleshnev e.a.: benen 45-60, rug 25-35, armen 15-25; marge voor video | WARN |
| eerste derde | benen >= rug | literatuur: de rug mag de benen in het eerste derde niet overtreffen (benen openen eerst) | FAIL |
| benen laat | gemiddelde benen in de laatste 30% van de drive <= 50% van de benenpiek | de benen zijn dan (bijna) gestrekt; 50% is gekozen als "duidelijk lager dan de piek", gemeten J06 43%, J07 39% / 14% (geen kunstmatige grens: de kniebenen haalden 0%, de heupbenen 43%) | FAIL |
| volgorde pieken | benen < rug < armen | eis van de coach (drive-volgorde) | FAIL |
| haallengte | 2,4-3,6 T | skiff/twee: handvatbaan 1,2-1,8 m bij T = 0,5 m | FAIL |
| ritme | recover 100-300% van de stuwtijd | roeien: recover langer dan drive; 136% (ergometer-voorbeeld) tot ca. 200% op het water | FAIL |
| stuwtijd | 0,6-1,2 s | 18-35 slagen/min bij ritme 1,0-2,5 | FAIL |
| tempo | kental, markeringen en detectie binnen 0,5 spm (waarschuwing) en 1,5 spm (fout) | drie berekeningen van hetzelfde moeten overeenkomen | FAIL |
| volgorde-halen | aantal halen met een volgorde-uitspraak <= aantal betrouwbare halen, en geen uitspraak bij een onbetrouwbare haal | één beoordeling: een haal zonder geldige handvatbaan is onzeker en krijgt geen volgorde-uitspraak | FAIL |
| samenvatting | betrouwbaar-teller = halenlijst, gemiddelde = gemiddelde van de gekozen halen, selectie in aanmerking, aandelen tellen op tot 100 | één bron voor scherm en rapport; de app-test `ReportConsistencyTest` toetst dit op het echte `SessionDerived` en het rapportmodel (tegels, conclusies, bijlagen) | FAIL |

Per clip mogen toetsen die de clip legitiem niet haalt een WARN zijn, met reden in de uitvoer. Nu: **J07** (onbetrouwbare bootreferentie, hoofdstuk 14): eerste derde, benen laat, volgorde pieken, haallengte en aandelen; en voor stuwtijd en ritme op J07 met gedetecteerde markeringen de te late finish-detectie (stuwtijd 1,25 s tegen 0,96 s volgens de coach). Geen drempel is aangepast om een clip te laten slagen. **J03** heeft geen enkele haal met betrouwbare bootreferentie en geldige handvatbaan: er is geen gemiddelde en dus alleen een WARN.

Uitvoer bij v0.4.1 (lab en Kotlin identiek): 46 pass, 8 warn, 0 fail. WARN's: J03 (geen geschikte halen, coach en gedetecteerd), J07 coach (volgorde pieken 48%/38%/90%, haallengte 2,38 T), J07 gedetecteerd (1 geschikte haal, aandelen armen 35%, haallengte 2,11 T, stuwtijd 1,25 s).
