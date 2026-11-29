# Blad-volgcamera (fase 1d, prototype)

> **Status (v2, na feedback van de coach):** de aparte blad-inset is gestopt; de coach kiest voor een bredere roeier-inset. Het riemmodel is vernieuwd (starre lijn door hand en dol, dol als vast draaipunt uit lijnsnijding, schacht uit een HSV-zwartheidskaart, hoek via Viterbi) en wordt gebruikt voor een blad-in/uit-signaal: zie `docs/fase-1d-bladsignaal.md`.
> Gemeten voor de gestopte framing op J07: sprong van het inset-midden 9,4 px/frame mediaan, 91 px/frame p95 (v1) tegen 1,0 / 3,6 met een bootvast venster; v2 niet opnieuw beoordeeld (J06/31 niet opnieuw gerenderd).
> De hieronder beschreven v1-methode (vrije schachtzoektocht vanaf de pols) bleek tijdens de aanvoer de hoek niet goed te volgen (de vrije zoektocht sprong); het v2-model hierboven is de basis.


Doel: naast de roeier een tweede, ingezoomde uitsnede die het **nabije blad** volgt, zodat de coach het blad bij de inpik (catch) en uitpik (finish) groot ziet.
Prototype in Python (`lab/eval/py/roeipy/blade.py`, `bladerender.py`, `bladecli.py`); resultaten en eerlijke beoordeling: `lab/eval/out/py/blade/report.md`.

## Methode in drie stappen

1. **Meetkundige voorspelling (grof).** Zijaanzicht: de riem is een hefboom om de dol (pin). De pols van de nabije zijde is het handvat, het blad zit aan het buitenste uiteinde:
   `blad = dol + r * (dol - hand)`, met `r` = buiten/binnen (skiff ca. 2.2-2.4). De dol wordt vastgezet ten opzichte van de enkel (voet) in romplengtes `T = |schouder - heup|`
   (`ox` langs de boot, `oy` verticaal); de parameters worden per clip gekalibreerd uit de eigen schachtmetingen (robuuste kleinste kwadraten).
   **Beperking:** een fout van de dol wordt met `(1 + r)` (ca. 3,3) in het blad vergroot. De poseschatting van de enkel wisselt ongeveer 25-40 px, dus de voorspelling is alleen goed voor +-100-150 px:
   genoeg als zoekgebied, niet voor de inset zelf.
2. **Visuele verfijning: de schacht als lijn vanaf de hand.** In een grijswaardenbeeld wordt het lokale contrast `|G_sigma(x) - x|` (sigma = 7 px) berekend (de schacht is een dunne, donkere of in de zon lichte lijn).
   Vanaf de pols worden rechte lijnen getest (hoek 16-164 graden naar beneden, stap 1 graad; loodrechte verschuiving -10..10 px) en de gemiddelde contrastwaarde langs de lijn is de score.
   De hoek van het vorige frame krijgt een lichte voorkeur (x 1.35, Gauss 12 graden), en horizontale lijnen (< 16 graden: de romp en de verre riem) zijn uitgesloten.
   Het blad staat aan het einde van de lijn: de lijn wordt doorgetrokken zolang er binnen 80 px weer contrast is (maximaal 5,5 T van de hand). Dit werkt ook bij een onderwater blad: het uiteinde van de schacht bij de spetter is dan het punt.
   Geen vaste bladsjabloon nodig (kleur en vorm van het blad verschillen per club).
3. **Stabiele inset.** Constante uitsnede van 6 T breed (beeldverhouding 640:270) rond het uiteinde, gladgestreken met een One Euro-filter (zelfde ontwerp als `oneEuro.ts`, beta omgerekend naar px/s).
   Bij een gat (geen geldige lijn) wordt het laatste goede punt maximaal 0,3 s vastgehouden en daarna naar de geometrische voorspelling teruggeleid.
   De roeier-inset gebruikt hetzelfde principe: vaste breedte 8,5 T rond het midden van de romp.

Een variant waarin de schachtzoektocht wordt beperkt tot lijnen waarvan het uiteinde binnen 3 T van de voorspelling ligt (poort, `--gate 3`) was **slechter** (zie rapport); de voorspelling is te onnauwkeurig om als poort te dienen.

## Kosten en overdracht naar de TS-kern en Android

Gemeten in Python op 1080p, op een zwaar belaste machine: ca. 75 ms per frame met de hele frame (contrastbeeld 1920x1080 + 745 lijnen x ca. 250 monsters). Dat is een ruwe bovengrens:
- Het contrastbeeld en de lijnmonsters zijn alleen nodig in een uitsnede van ca. 6 T x 6 T rond de hand (ca. 330 x 330 px bij een skiff op 1080p, minder bij kleinere roeiers). Dat is 15-20 keer minder pixels; de schatting is < 5 ms per frame in gewone TypeScript of Kotlin.
- Alles is eenvoudige rekenkunde: grijswaarden, een Gauss- of boxfilter, bilineair bemonsteren langs lijnen, een maximum. **OpenCV is niet nodig** (OpenCV.js zou ca. 8 MB wasm toevoegen); op Android is `RenderScript`/plain Kotlin of OpenCV beschikbaar maar niet vereist.
- Invoer uit de bestaande kern: pols (nabije zijde), schouder, heup, enkel/voet en `direction`; geen nieuw model.
- Voor het ROI/follow-cam-gedeelte (`docs/analyse-algoritmen.md`) geldt hetzelfde principe: een tweede kader met vaste grootte in torso-lengtes en een One Euro-gladgestreken midden. Het blad-kader kan als tweede element in `frames[].rois`
  (nieuwe `personIndex`-achtige rol, bijvoorbeeld `kind: "blade"`) worden opgeslagen; dat vergt een schema-uitbreiding en is hier niet gedaan.

## Bekende zwakke plekken

- Voorgrondriet en struiken (de lijn kan op stengels springen), bijna horizontale schacht in het herstel, spetter en onderwater blad (alleen het uiteinde van de schacht is zichtbaar), een verre riem die door de nabije lijn heen loopt.
- Pols-fout bij de catch: de lijn wordt vanaf de pols gestart met +-10 px loodrechte speling; een grotere polsfout verlaagt de score.
- Alleen de nabije zijde; bij 2x/4x/8+ moet de pols van het juiste zitje worden gebruikt (`personIndex`).
- Eén camerastandpunt: zijaanzicht ongeveer loodrecht op de boot.

## Observatie voor later (niet gebouwd)

Het moment waarop het blad het water raakt (catch) of verlaat (finish) is in de schachtlijn terug te zien (de lijn eindigt bij de spetter, daarna verdwijnt het blad). In de beoordeelde frames
bij de catch-markeringen van de coach lag het blad bij het markeringsmoment net in het water. Een signaal "uiteinde van de schacht onder de waterlijn / spetter" lijkt dus haalbaar als aanvullend haalsignaal,
maar is hier niet gemeten.
