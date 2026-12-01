# Huisstijl Roei-coach

Gekozen richting: **voorstel 1, "Verfijnd klassiek"**, met als merkteken **roeiervariatie A, "Vangmoment met skelet"**: een gevulde blauwe roeiersilhouet bij de vangst
met witte botten, helderblauwe gewrichten en een bootlijn.

## Palet

| Rol | Hex | Gebruik |
|---|---|---|
| Marine (tegel, donkere vlakken) | `#0B2A4A` | icoonachtergrond, logo-tegel, gewrichtsranden |
| Primair | `#0B5CAD` | knoppen, links, titels in rapporten |
| Accent / secundair | `#5CC8FF` | bootlijn, gewrichten, streepje in het woordmerk, primair in het donkere thema |
| Silhouet | `#2872C4` | alleen in het merkteken |
| Oppervlak | `#FFFFFF` | kaarten |
| Achtergrond | `#F6F9FC` | schermachtergrond |
| Tekst | `#12202E` | lopende tekst, koppen |
| Gedempte tekst | `#475766` | uitleg, bijschriften |
| Tegel (lichte vlakken) | `#EAF1F8` | secundaire vlakken, chips |
| Lijn | `#D5DFEA` | randen van kaarten |
| OK (groen) | `#2E9E4F` | in orde (tekst: `#1E7A3A`) |
| Waarschuwing (rood) | `#B3261E` | waarschuwing, fout |
| Neutraal (grijs) | `#7A7A85` | onzeker, geen oordeel |

Contrast (WCAG 2.x): wit op primair 6,7:1, tekst op oppervlak 16,5:1, tekst op achtergrond 15,6:1; donker thema: marine op accent 7,7:1.
Donker thema (afgeleid, `ui/theme/Theme.kt`): achtergrond `#08182A`, oppervlak `#0F2236`, tekst `#E6EEF6`, primair `#5CC8FF` met marine tekst.
De app gebruikt geen dynamische (Material You) kleuren. Grafiekkleuren (benen blauw, romp oranje, armen rood, skeletlijnen, ploegplaatskleuren) zijn functioneel en geen merkkleuren.

## Merkteken

- Bron in de repo: `docs/huisstijl/roeier-merk.svg` (afgeronde tegel), `docs/huisstijl/roeier-icoon-vierkant.svg` (randloos vierkant, bron voor het Play-icoon),
  `docs/huisstijl/logo-woordmerk.svg` (merkteken plus woordmerk). Het woordmerk is live tekst (Ubuntu Sans 600, terugval Liberation Sans/Arial); voor drukwerk eerst naar contouren omzetten.
  Favicon (transparant, alleen de roeier met bootlijn, lichte en donkere tabbladen, zonder botten onder 24 px): `docs/huisstijl/roeier-favicon.svg` = `website/public/favicon.svg` (de `favicon.ico` met 16/32/48 is daaruit gerenderd; `apple-touch-icon.png` en `public/icon.svg` blijven op de marine tegel).
- In de app: `res/drawable/ic_launcher_foreground.xml` (adaptief icoon), `ic_launcher_monochrome.xml` (thema-icoon), `logo_merk.xml` (startscherm); voor PDF's tekent `ui/theme/BrandMark.kt` hetzelfde merkteken op een canvas.
  Wijzigt het merkteken, dan moeten SVG's, drawables en `BrandMark.kt` samen mee.
- **Veilige zone:** alle inhoud van het adaptieve icoon ligt binnen een cirkel met een diameter van 66% van het icoon (72 van 108 dp); het systeem snijdt daarbuiten af.
- **Schaal van het merkteken:** launcher- en Play-icoon (voorgrond, monochrome laag, `roeier-icoon-vierkant.svg`) tekenen de roeier op schaal 0,92 om (51; 55,5), zodat de tekening de veilige zone vult; de tegel-versies (`logo_merk.xml`, `BrandMark.kt`, `roeier-merk.svg`, `logo-woordmerk.svg`) gebruiken 0,86 zodat de roeier op kleine formaten niet tegen de rand loopt. (`website/public/icon.svg` en de feature graphic staan nog op 0,684.)
- **Minimale grootte:** 24 px (skelet en gewrichten blijven dan nog leesbaar); in een PDF-kop 26 pt. Onder 24 px alleen de silhouet en de bootlijn gebruiken.
- Vrije ruimte rond de tegel: minstens een kwart van de tegelbreedte.

## Lettertype

Websites en afbeeldingen: **Ubuntu Sans** (600 voor het woordmerk), terugval Liberation Sans of Arial. De website host Ubuntu Sans zelf (`website/public/fonts/`, WOFF2, met de licentietekst). De app gebruikt het systeemlettertype (Roboto) met de typeschaal uit `Theme.kt`.
Schrijfwijze: "Roei-coach" met koppelteken; het streepje mag in het accentblauw.

## Do's en don'ts

- Do: de tegel in marine laten, met het merkteken gecentreerd; accentblauw spaarzaam gebruiken voor details.
- Do: wit of marine tekst op primair blauw (nooit accentblauw met witte tekst: te weinig contrast).
- Do: groen, rood en grijs alleen voor hun betekenis (in orde, waarschuwing, onzeker).
- Don't: het merkteken uitrekken, draaien, van kleur veranderen of een schaduw geven.
- Don't: het merkteken kleiner dan 24 px of op een drukke foto zonder marine tegel.
- Don't: personen of herkenbare gezichten in de logo's of de feature graphic.
- Don't: nieuwe blauwtinten bedenken; gebruik het palet hierboven.

## Gegenereerde onderdelen

`docs/play-store/assets/icon-512.png` en `feature-graphic-1024x500.png` zijn met Chromium (Playwright) gerenderd uit `icon-512-bron.svg` en `feature-graphic-bron.svg` in dezelfde map.
De oorspronkelijke voorstellen (alle vijf, met generatoren) staan lokaal in `huisstijl-voorstellen/` (niet in git).
