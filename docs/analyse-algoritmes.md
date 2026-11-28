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

## 8. Analyse-framerate en tijdstempels

De video wordt niet afgespeeld maar gezocht (seek): frame `i` staat op `t = i / fps`, aantal frames `floor(duur * fps)`. MediaPipe krijgt tijdstempel `round(t * 1000)` ms. Hierdoor is de analyse onafhankelijk van afspeelsnelheid en het aantal frames dat de browser toont.

## 9. Resultaten op synthetische signalen (unit tests)

Handtrajecten met drive : recovery = 1 : 2, afgeronde keerpunten, ruis σ = 0,01 torso-lengte en weggevallen frames, 30 fps, 30 s, 18/24/32/40 SPM, drie seeds: catchtijd binnen 1 frame, SPM per haal binnen ±0,5. Bij ruis σ = 0,02 (dubbel) worden catch-tijden bij lage SPM tot ruim 2 frames onnauwkeurig: de top van de handbeweging is vlak, dus de tijdsbepaling is ruisgevoelig. Op echte beelden moet blijken of catch/finish nauwkeuriger uit andere signalen (bijv. verticale handbeweging) te bepalen zijn.
