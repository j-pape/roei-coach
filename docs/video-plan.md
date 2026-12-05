# Videoplan: vier uitlegvideo's voor roei-coach.nl en YouTube

Status: **fase 1 (scripts, storyboard en voice-over ter beoordeling)**. Nog geen beeld opgenomen of gerenderd, nog niets op de website.

## Afspraken

- **Taal en stem:** Nederlands, stem `nl-NL-FennaNeural` (edge-tts, tempo +5%), dezelfde aanpak als bij Sport-Planner. Ondertitels zijn een apart VTT-bestand dat in de speler aan en uit te zetten is; ze zitten niet in het beeld.
- **Toon:** vriendelijk, concreet, van coach tot coach, korte zinnen, geen hype.
- **Woorden (besluit):** we volgen de app: *haal* = de hele cyclus ("Haal 5", "tempo per haal"); het trekken heet *stuwfase* (de app zegt stuwtijd en drive; "drive" wordt slecht uitgesproken); *recover* is het terugschuiven; *slag* alleen in "slagen per minuut" en *slagroeier*. Verder: inpik, uitpik, handvat, krachtbron.
- **Uitspraak:** leenwoorden en merknamen staan in `tools/video/lib/pronunciation.json` (alleen voor de stem; de ondertitels houden de gewone spelling). Luister `tools/video/out/vo/uitspraakproef.mp3` voor de lastige termen.
- **Beeldbronnen per scène:** **a** schermopname van de app op de Android-emulator (debug-intents: `debug_video`, `debug_session_play`, `debug_erg`, `debug_erg_attach`, `debug_crew_open`, `debug_render_pdf`); **b** bestaande roeibeelden uit `testdata/` (**alle gezichten vervagen**, de rest mag zichtbaar blijven); **c** geanimeerde uitleg (HTML/canvas of SVG, gerenderd met Playwright) in huisstijl A (primair #0B5CAD, accent #5CC8FF, marine #0B2A4A, Ubuntu Sans); **d** schermafbeelding van de website. Geen nieuwe opnames.
- **Eerlijk over de grenzen:** de cijfers zijn een schatting uit video; krachtbron is beweging, geen kracht; armen worden vaak onderschat; de boordroeien-aanname is nog niet getoetst. Dat staat in de teksten.
- **Merknamen:** Concept2, PM5 en WaterRower worden alleen als tekst genoemd (geen logo's). De app is niet verbonden aan Concept2 of WaterRower (zie YouTube-beschrijvingen).

## Lengtes (gemeten aan de voice-over, inclusief pauzes)


| Video | Titel | Doel | Gemeten |
|---|---|---|---|
| 1 | Roei-coach in het kort | 0:30 tot 0:45 | **0:45** (45 s) |
| 2 | Een opname analyseren, stap voor stap | 2:00 tot 3:00 | **2:43** (163 s) |
| 3 | Het O-diagram lezen | 1:30 tot 2:00 | **1:49** (109 s) |
| 4 | Onder de motorkap: hoe Roei-coach rekent | 3:00 tot 4:00 | **3:45** (225 s) |

De tijden in de tabellen hieronder komen uit `tools/video/out/vo/<video>.timing.json`: begin en einde van de voice-over per scène. In fase 2 komt er per scène minstens zoveel beeld als de tekst duurt; waar het beeld meer tijd nodig heeft, wordt een stilte (pauze) aan de scène toegevoegd en schuiven de tijden mee.

## Video 1: Roei-coach in het kort

- **Doel:** Promo voor de website en YouTube: in minder dan 45 seconden laten zien wat Roei-coach doet en dat het gratis is en op de telefoon blijft.
- **Voor wie:** Roeicoaches die de app nog niet kennen.
- **Formaat:** 16:9, ondertitels aan/uit.
- **Lengte:** 0:45 (doel 0:30 tot 0:45)

| Scène | Tijd | Tekst (voice-over en ondertitel) | Beeld |
|---|---|---|---|
| 1.1 | 0:00 tot 0:06 | Je ziet vanaf de kant dat er iets niet klopt in de slag. Maar wat? | **b, roeibeeld, gezichten vervagen:** Roeier in zijaanzicht voorbij de camera, rustig beeld, korte clip (3 tot 4 s); lichte zoom op de roeier. Gezichten vervagen. *Bron: testdata/coaches/Jos/VID_20220525_182749.mp4 (J06, 2x) of een skiff-clip uit docs/golden-data.md.* |
| 1.2 | 0:06 tot 0:11 | Roei-coach legt een skelet over de roeier. Met alleen je telefoon. | **a, schermopname app:** Dezelfde clip, nu in de speler van de app: skelet over de roeier, volgcamera, handspoor. Bij het woord telefoon schuift een telefoonkader om het beeld. *Bron: emulator: debug_video met J06, daarna speler (debug_session_play).* |
| 1.3 | 0:12 tot 0:17 | Live, tijdens de training: skelet, slagen per minuut en split. | **a, schermopname app:** Live-scherm in landschap: skelet, slagfrequentie en gps-split in beeld boven een filmpje van een roeier. *Bron: emulator: Live-stand met testvideo als camerabron (of schermafbeelding website 'live').* |
| 1.4 | 0:17 tot 0:21 | Of achteraf: kies een opname en tik op de roeier. | **a, schermopname app:** Startscherm, tik op Opname analyseren, video kiezen, tik op de roeier (gestippeld kader), voortgang van de analyse. *Bron: emulator: startscherm, galerij, kiesbeeld.* |
| 1.5 | 0:22 tot 0:31 | Op de ergometer? Verbind een PM5 of WaterRower. Bij de PM5 loopt de krachtcurve mee. | **a, schermopname app:** Ergometer-stand: demo-PM5 verbonden, speler met krachtcurve die meeloopt met de roeier op de erg. Korte inblend van de twee ergometer-namen als tekst (geen logo's). *Bron: emulator: debug_erg pm5demo en debug_erg_attach.* |
| 1.6 | 0:31 tot 0:36 | Cijfers per slag, het O-diagram, een rapport om te delen. | **a, schermopname app:** Snelle montage: kerngetallen, O-diagram (kleurlus), PDF-rapport (eerste pagina) met deelmenu. *Bron: emulator: Analyse-overzicht, debug_render_pdf voor de PDF-pagina.* |
| 1.7 | 0:36 tot 0:44 | Roei-coach is gratis. Alles blijft op je telefoon. Kijk op roei-coach.nl. | **c, animatie:** Eindkaart in huisstijl A: merkteken (roeier met skelet), woordmerk, 'Gratis · Alles blijft op je telefoon', roei-coach.nl groot. Marine achtergrond #0B2A4A, accent #5CC8FF. *Bron: docs/huisstijl/logo-woordmerk.svg.* |

## Video 2: Een opname analyseren, stap voor stap

- **Doel:** Uitleg van de hele weg van opname naar rapport: opname kiezen, roeier aantikken, speler, krachtbron, kerngetallen, volgorde en pdf.
- **Voor wie:** Coaches die de app gaan gebruiken.
- **Formaat:** 16:9; schermopnames als 9:16 telefoonbeeld in een kader, de animaties vullen de rest.
- **Lengte:** 2:43 (doel 2:00 tot 3:00)

| Scène | Tijd | Tekst (voice-over en ondertitel) | Beeld |
|---|---|---|---|
| 2.1 | 0:00 tot 0:09 | In deze video analyseer je een opname, stap voor stap. Eerst de opname zelf: de kwaliteit hangt vooral af van het beeld. | **c, animatie:** Titelkaart met merkteken, daarna een korte animatie: een vinkje bij 'goed beeld' en een kruisje bij 'schuin beeld'. *Bron: huisstijl A.* |
| 2.2 | 0:10 tot 0:21 | Film van opzij, loodrecht op de vaarrichting. Telefoon liggend, dichtbij en stabiel. Houd minstens tien slagen achter elkaar de roeier in beeld. | **c, animatie:** Bovenaanzicht-animatie: boot op het water, telefoon op de kant onder 90 graden met de vaarrichting; kijkhoek als lichtblauwe waaier; daarna drie pictogrammen (liggend, dichtbij, stabiel). Daarna 3 s echt beeld van een goed opgenomen clip. *Bron: eigen SVG/HTML-animatie; clip testdata/coaches/Jos/VID_20230910_115855.mp4 (J07) of een andere zijaanzichtclip.* |
| 2.3 | 0:22 tot 0:27 | Kies op het startscherm Opname analyseren, en dan een video uit je galerij. | **a, schermopname app:** Startscherm 'Kies een stand' met Live, Opname analyseren, Analyse en Ergometer; tik op Opname analyseren; galerijkiezer met de testvideo. *Bron: emulator: startscherm en galerij.* |
| 2.4 | 0:27 tot 0:42 | Je ziet een stilstaand beeld. Schuif naar een moment waarop de roeier goed zichtbaar is, en tik op de roeier. Het gestippelde kader is het startkader van de volgcamera. Bij een ploeg tik je ze allemaal aan. | **a, schermopname app:** Kiesbeeld: schuifbalk, tik op de roeier, gestippeld kader verschijnt. Korte inblend: keuze 2x of 4x bij een ploeg. *Bron: emulator: galerij, kiesbeeld (J03 voor een skiff, J06 voor het tweetal).* |
| 2.5 | 0:42 tot 0:51 | Optioneel: tik op Voetenbord aanwijzen en dan op de plek waar de voeten staan. Overslaan mag, de app zoekt het zelf. | **a, schermopname app:** Knop Voetenbord aanwijzen, tik op de voeten, blauwe markering. *Bron: emulator: kiesbeeld met voetenbord.* |
| 2.6 | 0:51 tot 0:59 | Start de analyse. De app rekent op je telefoon, beeld voor beeld. Er gaat niets naar internet. | **a, schermopname app:** Voortgangsbalk van de analyse met teller; daarbij een klein slotje-pictogram met 'op je telefoon'. *Bron: emulator: analyse loopt.* |
| 2.7 | 1:00 tot 1:11 | In de speler houdt de volgcamera de roeier in beeld, ook als de boot door het beeld vaart. Het skelet ligt over de roeier, en het spoor laat zien waar de hand of de rug heen gaat. | **a, schermopname app:** Speler: volgcamera, skelet, daarna het spoor wisselen tussen Normaal, Hand en Rug (instelling Spoor). *Bron: emulator: debug_session_play.* |
| 2.8 | 1:11 tot 1:27 | Onder het beeld staat de krachtbron: waar komt de snelheid van het handvat vandaan? Van de benen, de rug of de armen. Let op: dit is geen kracht. Uit video kun je geen kracht meten, alleen beweging. | **a, schermopname app:** Inzoomen op de krachtbron-balk onder de speler met blauw (benen), oranje (rug), rood (armen). Tekstlabels 'benen', 'rug', 'armen' verschijnen om beurt. *Bron: emulator: speler, krachtbron.* |
| 2.9 | 1:27 tot 1:36 | Het grijze deel is niet toegewezen: beweging die de app niet betrouwbaar aan benen of rug kan toewijzen, nadat de benen gestrekt zijn. | **a, schermopname app:** Dezelfde balk, grijs deel met bijschrift 'niet toegewezen' en markering 'benen gestrekt'. *Bron: emulator: speler, krachtbron na het strekmoment.* |
| 2.10 | 1:36 tot 1:46 | In het overzicht staat bovenaan het tempo per slag. Een open, grijze stip is een onzekere slag, en telt niet mee in het gemiddelde. | **a, schermopname app:** Analyse-lijst, open een sessie; tempo-grafiek met stippen, een open grijze stip in beeld gebracht. *Bron: emulator: Analyse-stand, overzicht, Tempo en snelheid.* |
| 2.11 | 1:46 tot 2:00 | De kerngetallen: tempo, stuwtijd, recovertijd, ritme, haallengte en het aandeel van benen, rug en armen. Een getal met een golfteken ervoor is indicatief: gebruik het als richting. | **a, schermopname app:** Kerntabel (kerngetallen) scrollt; de regels met ≈ krijgen even een markering. *Bron: emulator: Analyse-overzicht, Kentallen.* |
| 2.12 | 2:01 tot 2:16 | Dan de volgorde. In de haal verwacht je eerst de benen, dan de rug, dan de armen. De app toont per slag het verschil in milliseconden. Onder 50 milliseconden telt niet, tussen 50 en 100 staat er mogelijk. | **a, schermopname app:** Kaart 'Volgorde in de haal' met de tijden per slag en de samenvatting; de drempels 50 en 100 ms als bijschrift. *Bron: emulator: Analyse-overzicht, Volgorde in de haal.* |
| 2.13 | 2:17 tot 2:21 | Het O-diagram leggen we uit in een aparte video. | **a, schermopname app:** Scroll naar het O-diagram (kleurlus) en laat het even staan; verwijskaart naar video 3. *Bron: emulator: Analyse-overzicht, O-diagram.* |
| 2.14 | 2:21 tot 2:34 | Tot slot het rapport. Tik op Rapport delen en je krijgt een pdf met kerngetallen, conclusies en een bijlage met bronnen. Delen kan via het deelmenu, en alleen als jij dat kiest. | **a, schermopname app:** Knop Rapport delen, 'Rapport maken…', deelmenu; daarna twee pagina's van de pdf (kerngetallen en conclusies, bijlage). *Bron: emulator: Rapport delen; debug_render_pdf voor de pagina's.* |
| 2.15 | 2:34 tot 2:42 | Roei-coach is een hulpmiddel voor de coach, geen vervanging van je oog. Meer op roei-coach.nl. | **c, animatie:** Eindkaart: merkteken, 'Een hulpmiddel voor de coach', roei-coach.nl, verwijzing naar video 3 (O-diagram) en 4 (onder de motorkap). *Bron: huisstijl A.* |

## Video 3: Het O-diagram lezen

- **Doel:** Het O-diagram leren lezen: de assen, hoe de lus ontstaat, de kleuren, de volgorde en de vergelijking binnen een ploeg.
- **Voor wie:** Coaches die de analyse willen gebruiken in het nagesprek met een roeier.
- **Formaat:** 16:9. De schematische voorbeelden zijn getekend, niet gemeten, en krijgen het bijschrift 'schematisch voorbeeld'.
- **Lengte:** 1:49 (doel 1:30 tot 2:00)

| Scène | Tijd | Tekst (voice-over en ondertitel) | Beeld |
|---|---|---|---|
| 3.1 | 0:00 tot 0:06 | Het O-diagram laat zien wie wanneer werk doet: benen, rug of armen. | **a, schermopname app:** Het O-diagram uit de app, volledig in beeld (gemiddelde van vijf slagen), rustig inzoomen. *Bron: emulator: Analyse-overzicht, O-diagram; of schermafbeelding website 'odiagram'.* |
| 3.2 | 0:06 tot 0:19 | Horizontaal staat waar het handvat is: nul procent bij de inpik, het meest voorwaartse punt, honderd procent bij de uitpik, het meest achterwaartse punt. Verticaal staat de snelheid. | **c, animatie:** Lege assen in huisstijl. De x-as vult zich met 0% (Inpik) en 100% (Uitpik); een zijaanzicht-silhouet van de roeier onder de x-as met een handvat-stip die van inpik naar uitpik schuift. Daarna de y-as: 'snelheid'. *Bron: eigen SVG/canvas, kleuren zoals de app (zwart, blauw, oranje, rood, grijs).* |
| 3.3 | 0:20 tot 0:31 | Volg het handvat door één slag. Bij de inpik staat het stil. Dan versnelt het en vertraagt het weer tot de uitpik. Dat is de haal, boven de nul. | **c, animatie:** Animatie: handvat-stip beweegt in de haal, tegelijk tekent de zwarte lijn zich boven de nul; stilstand bij 0% en 100% gemarkeerd; achtergrondtint voor de haal. *Bron: eigen SVG/canvas; schematisch gemaakte curve (geen echte meetdata, met bijschrift 'schematisch').* |
| 3.4 | 0:32 tot 0:43 | Dan de recover: het handvat gaat terug, dus de lijn loopt onder de nul, van honderd terug naar nul procent. Haal en recover samen vormen een lus: de O. | **c, animatie:** Vervolg: handvat-stip gaat terug, de lijn tekent zich onder de nul van 100% naar 0%; de lus sluit zich; label 'Recover'. *Bron: eigen SVG/canvas.* |
| 3.5 | 0:43 tot 0:56 | Zwart is het handvat. Daaronder zitten blauw voor de benen, oranje voor de rug en rood voor de armen. Opgeteld geven ze de zwarte lijn. Grijs is niet toegewezen. | **c, animatie:** De zwarte lijn splitst zich in blauw, oranje en rood die opgeteld weer de zwarte lijn vormen; grijs deel verschijnt na het strekmoment van de benen. *Bron: eigen SVG/canvas; daarna dezelfde kleuren in de echte app-grafiek (a).* |
| 3.6 | 0:56 tot 1:03 | In de haal verwacht je eerst de benen, dan de rug, dan de armen: dus blauw, oranje, rood. | **c, animatie:** Drie piekmarkeringen verschijnen achter elkaar op de drie kleurlijnen, met 1, 2, 3. *Bron: eigen SVG/canvas, schematisch.* |
| 3.7 | 1:04 tot 1:14 | Komt rood voor blauw, dan buigen de armen te vroeg. Komt oranje voor blauw, dan opent de rug te vroeg. In de recover komen de benen als laatste. | **c, animatie:** Twee naast elkaar: links 'volgorde klopt' (blauw, oranje, rood), rechts 'rug te vroeg' (oranje piek vóór blauw) met rode pijl. Beide duidelijk gemerkt 'schematisch voorbeeld'. Daarna een korte recover-inzet. *Bron: eigen SVG/canvas; optioneel echt voorbeeld uit app: J06 (volgorde klopt in 11 van 11 slagen).* |
| 3.8 | 1:15 tot 1:26 | Je kiest wat je ziet: het gemiddelde van de vijf meest gelijke slagen, één slag, of alle slagen over elkaar. Liggen ze dicht bij elkaar, dan is de roeier regelmatig. | **a, schermopname app:** Schakelaar Gemiddeld, Gekozen haal, Alle halen in de app; 'Alle halen' eerst met een rustig, dan met een rommelig voorbeeld naast elkaar. *Bron: emulator: Analyse-overzicht, O-diagram met de drie weergaven.* |
| 3.9 | 1:27 tot 1:37 | Bij een ploeg heeft elke plaats een eigen O-diagram, met de slag in grijs erachter. Zo zie je of een roeier zijn werk anders verdeelt dan de slag. | **a, schermopname app:** Ploegscherm met het O-diagram per roeier: gekozen plaats in kleur, de slag grijs; wisselen tussen Handvat, Benen, Rug en Armen. *Bron: emulator: debug_crew_open met de J06-ploegsessie.* |
| 3.10 | 1:37 tot 1:48 | Het blijft een schatting uit video. Armen worden vaak onderschat. Gebruik het O-diagram als gespreksstof met de roeier, niet als meetinstrument. | **c, animatie:** Eindkaart met de drie kernpunten (assen, kleuren, volgorde) als samenvatting en roei-coach.nl. *Bron: huisstijl A.* |

## Video 4: Onder de motorkap: hoe Roei-coach rekent

- **Doel:** Hoe de app rekent, in gewone taal: houdingsherkenning, hoeken, slagen, snelheden van benen, rug en armen, de boot als referentie, boordroeien, de ergometer-koppeling en privacy.
- **Voor wie:** Coaches (en geïnteresseerden) die willen weten waar de cijfers vandaan komen en hoe ver je ze kunt vertrouwen.
- **Formaat:** 16:9; een stroomschema van vijf blokken loopt als rode draad door de hele video.
- **Lengte:** 3:45 (doel 3:00 tot 4:00)

| Scène | Tijd | Tekst (voice-over en ondertitel) | Beeld |
|---|---|---|---|
| 4.1 | 0:00 tot 0:08 | Hoe komt Roei-coach van een video naar een O-diagram? We kijken onder de motorkap, en laten ook de grenzen zien. | **c, animatie:** Titelkaart; daarna een stroomschema in huisstijl met vijf blokken (Video, Skelet, Slagen, Snelheden, Cijfers) dat zich stap voor stap opbouwt en door de rest van de video als voortgangsbalk blijft staan. *Bron: eigen SVG/HTML.* |
| 4.2 | 0:09 tot 0:31 | Stap een: de houding. Elk beeld gaat langs MediaPipe, een houdingsherkenner van Google. Die geeft drieëndertig punten van de roeier terug: schouders, ellebogen, polsen, heupen, knieën, enkels. Dat is het skelet. Het draait op je telefoon. Een filter strijkt het trillen eruit. | **b, roeibeeld, gezichten vervagen:** Eén stilstaand beeld van de roeier, daarover verschijnen de 33 punten één voor één en verbinden zich tot het skelet; bij 'schouders', 'heupen', 'knieën' lichten die punten op. Gezichten vervagen (ook de gezichtspunten van het model niet tonen). Daarna twee lijntjes naast elkaar voor één polspunt over de tijd: ruw (trillend) en gladgestreken (het filter). *Bron: testdata/coaches/Jos/VID_20220525_182749.mp4 (J06) met vooraf berekende punten uit het zijspoor of golden; stroomschema: blok Skelet; ruwe en gladde reeks uit het golden-bestand (J06).* |
| 4.3 | 0:31 tot 0:43 | De app kiest de best zichtbare kant en rekent hoeken uit: knie, heup, elleboog en de stand van de romp. De positie van de hand meet ze in romplengtes, van schouder tot heup. | **c, animatie:** Skelet in zijaanzicht met hoekbogen bij knie, heup en elleboog en een meetlijntje 'romplengte' (schouder tot heup); een pijl voor de richting van de voeten. *Bron: eigen SVG, op een stilstaand beeld van J06 (b) als achtergrond.* |
| 4.4 | 0:43 tot 0:59 | Het handvat beweegt heen en weer, en daaruit haalt de app de slagen. Handen het dichtst bij de voeten: inpik. Het dichtst bij het lichaam: uitpik. Slagen per minuut is zestig gedeeld door de duur van de slag. | **c, animatie:** Golvende lijn van de handpositie met inpik-markeringen (boven) en uitpik-markeringen (onder); de tijd tussen twee inpikken wordt gemeten en 'slagen per minuut' verschijnt. *Bron: echte handpositie-reeks van J06 uit het golden-bestand, getekend als lijn.* |
| 4.5 | 0:59 tot 1:08 | Het beeld loopt een fractie achter: inpik en uitpik liggen tot 0,3 seconde te laat. De app corrigeert dat. | **c, animatie:** Dezelfde lijn met twee markeringen: 'gevonden' en 'coach', een pijltje van 0,3 s ertussen, daarna het venster dat naar links schuift. *Bron: eigen SVG; cijfers uit docs/analyse-algoritmes.md 16.1b.* |
| 4.6 | 1:08 tot 1:26 | Nu de kern: hoe snel beweegt het handvat ten opzichte van de boot? Dat is de som van drie bewegingen. Benen: de heup ten opzichte van het voetenbord. Rug: de schouder ten opzichte van de heup. Armen: de pols ten opzichte van de schouder. | **c, animatie:** Skelet met drie gekleurde stukjes: blauw (voetenbord naar heup), oranje (heup naar schouder), rood (schouder naar pols); onder elkaar drie snelheidscurves die optellen tot de zwarte handvatlijn. *Bron: eigen SVG; echte curves van J06 uit het golden-bestand.* |
| 4.7 | 1:27 tot 1:36 | Dat zijn de blauwe, oranje en rode lijnen. De benen tellen alleen tot ze gestrekt zijn. De rest heet niet toegewezen. | **a, schermopname app:** O-diagram uit de app met de drie kleuren en het grijze deel; bij het woord 'gestrekt' een markering op het moment dat de benen stoppen. *Bron: emulator: Analyse-overzicht, O-diagram; schermafbeelding website 'odiagram'.* |
| 4.8 | 1:36 tot 1:55 | Daarvoor moet de app weten waar de boot is. De voeten staan vast in de boot, maar de boot vaart en de camera beweegt mee. Daarom volgt de app puntjes op de romp van de boot en rekent die beweging eruit. Lukt dat niet, dan valt ze terug op het gemiddelde van de heup, een benadering. | **b, roeibeeld, gezichten vervagen:** Beeld van de boot met een paar volgpuntjes op de romp die meebewegen terwijl de roeier heen en weer gaat; het getikte voetenbord als blauw punt. Daarna een korte inblend van de melding 'Bootreferentie: heupgemiddelde (benadering)'. *Bron: J06 met puntjes uit het romp-volgen (lab/eval/out/hull1e4c, niet in git) of nagetekend in SVG; melding uit de app (a).* |
| 4.9 | 1:55 tot 2:07 | De volgcamera is een kader dat de roeier volgt. Het spoor van hand of rug wordt in dat kader vastgelegd, zodat het klopt ten opzichte van roeier en boot, ook als de camera meedraait. | **a, schermopname app:** Speler: volgkader zichtbaar maken (kader dat meeloopt), spoor Hand en daarna Rug; camera draait mee. *Bron: emulator: debug_session_play met een clip waarin de camera meebeweegt (J03 of J07).* |
| 4.10 | 2:08 tot 2:20 | Bij boordroeien kijkt de camera naar één kant van de boot. Roeiers met de riem aan de andere kant worden apart vergeleken, alleen op heup en romp. Die aanname hebben we nog niet getoetst. | **a, schermopname app:** Ploegscherm: de kaart 'Kant van de riem per plaats' met Bakboord en Stuurboord; camera-kant aangegeven. *Bron: emulator: debug_crew_open (J06 2x).* |
| 4.11 | 2:21 tot 2:33 | Elke slag wordt gecontroleerd op ritme, volgorde en handvatspoor. Wat er niet door komt, telt niet mee. Het O-diagram toont de vijf slagen die het meest op elkaar lijken. | **a, schermopname app:** Slagenlijst met onzekere slagen tussen haakjes, tempo-grafiek met open grijze stippen; de vijf gekozen slagen lichten op. *Bron: emulator: Analyse-overzicht, Haaloverzicht en Tempo.* |
| 4.12 | 2:34 tot 2:47 | Op de ergometer leest de app via Bluetooth mee. Bij de PM5: krachtcurve, vermogen en tempo per slag. Bij de WaterRower: vermogen, split en tempo per slag. | **a, schermopname app:** Ergometer-stand: apparaat kiezen en verbinden (demo), daarna twee korte schermen: PM5 met krachtcurve, WaterRower zonder krachtcurve maar met vermogen, split en tempo. *Bron: emulator: debug_erg pm5demo, debug_erg wrdemo.* |
| 4.13 | 2:48 tot 3:04 | Het lastige is de tijd: ergometer, telefoon en camera hebben elk een eigen klok. Bij de PM5 rekent de app de klok om naar videotijd en legt elke krachtcurve op de inpik van die slag. Zo loopt de curve exact mee. | **c, animatie:** Drie tijdlijnen (ergometer, telefoon, video) die tot één lijn worden samengebracht; de krachtcurve schuift op de inpik van de roeier. Dan het schuifje uit de speler (a, kort). *Bron: eigen SVG; schuif uit de speler: emulator, debug_erg_attach.* |
| 4.14 | 3:04 tot 3:12 | Een WaterRower meldt alleen na elke slag iets: de koppeling is per slag, ongeveer een seconde nauwkeurig. | **c, animatie:** Tijdlijn met per slag één blokje van de WaterRower en de inpikken in de video eronder; een marge van 'ongeveer 1 s' als haakje. *Bron: eigen SVG.* |
| 4.15 | 3:12 tot 3:25 | De app heeft geen toestemming om het internet op te gaan. Video, skelet en cijfers blijven op je telefoon en gaan alleen weg als jij ze deelt. Bluetooth is alleen voor de ergometer. | **c, animatie:** Telefoonsilhouet met video, skelet en cijfers erin; een doorgestreept wolk-/internetpictogram; Bluetooth-pictogram alleen naar de ergometer. Kort bijschrift 'Geen internettoestemming in de app'. *Bron: huisstijl A; feit: AndroidManifest.xml verwijdert INTERNET en ACCESS_NETWORK_STATE.* |
| 4.16 | 3:25 tot 3:32 | Let op: een rapport van een ergometer-sessie bevat stilstaande beelden uit de video, niet vervaagd. | **a, schermopname app:** Pdf-pagina van een ergometer-rapport met een stilstaand beeld, met een tekstbalk 'niet vervaagd'. *Bron: emulator: debug_render_pdf van een ergometer-sessie.* |
| 4.17 | 3:33 tot 3:44 | Kortom: een schatting uit video, met controles. Goed genoeg voor het gesprek met je roeier, geen meetinstrument. Meer op roei-coach.nl. | **c, animatie:** Eindkaart met het stroomschema van vijf blokken volledig gevuld, daaronder roei-coach.nl. *Bron: huisstijl A.* |

## YouTube

Per video een voorstel voor titel, beschrijving (Nederlands, met link en waar relevant de disclaimer) en tags. Hoofdstuktijden komen uit de voice-over en schuiven mee zodra het beeld in fase 2 pauzes krijgt; stel ze dan opnieuw af. Upload de VTT als Nederlandse ondertitel (`tools/video/out/vo/<video>.nl.vtt`, in fase 2 naast de MP4). De video's staan niet 'voor kinderen'. Playlist: *Roei-coach uitleg*, volgorde 1 tot en met 4.

### Video 1

**Titel:** Roei-coach: roeitechniek analyseren met je telefoon (gratis)

**Beschrijving:**

```text
Roei-coach is een gratis Android-app voor roeicoaches. Film de roeier, tik hem aan en zie het skelet, de slagen per minuut, de bewegingsvolgorde van benen, rug en armen en het O-diagram. Ook op de ergometer: koppel een Concept2 PM5 of een WaterRower en de gegevens komen naast de video.

Gratis, zonder account en zonder advertenties. Alles blijft op je telefoon: de app heeft geen toestemming om het internet op te gaan.
Meer informatie, hulp en privacyverklaring: https://roei-coach.nl
De cijfers zijn een schatting uit video: een hulpmiddel voor de coach, geen vervanging van je oog.

Roei-coach is niet verbonden aan Concept2 of WaterRower. De namen worden alleen gebruikt om aan te geven met welke ergometers de app samenwerkt.

#roeien #roeicoach #roeitechniek
```

**Tags:** roeien, roeicoach, roeitechniek, roeitraining, videoanalyse roeien, technieksanalyse, roei-coach, Android app, gratis app, ergometer, Concept2 PM5, WaterRower, slagfrequentie, O-diagram, roeivereniging, skiff

### Video 2

**Titel:** Roei-coach: een opname analyseren, stap voor stap

**Beschrijving:**

```text
Zo analyseer je een roeivideo met Roei-coach: een opname kiezen, de roeier aantikken, de speler met skelet en spoor, de krachtbron (benen, rug, armen), kerngetallen, de volgorde in de haal en het pdf-rapport.

Hoofdstukken:
0:00 Inleiding en een goed beeld
0:22 Een opname kiezen
0:27 De roeier aantikken
0:51 De analyse start
1:00 De speler: skelet en spoor
1:11 Krachtbron
1:36 Overzicht en kerngetallen
2:01 Volgorde in de haal
2:21 Het pdf-rapport

Volgende video: het O-diagram lezen. Daarna: onder de motorkap.

Gratis, zonder account en zonder advertenties. Alles blijft op je telefoon: de app heeft geen toestemming om het internet op te gaan.
Meer informatie, hulp en privacyverklaring: https://roei-coach.nl
De cijfers zijn een schatting uit video: een hulpmiddel voor de coach, geen vervanging van je oog.
```

**Tags:** roei-coach, roeivideo analyseren, roeitechniek, roeicoach, videoanalyse, skelet, krachtbron, benen rug armen, kerngetallen, slagfrequentie, handleiding, Android app, roeien, pdf-rapport

### Video 3

**Titel:** Het O-diagram lezen: wie doet wanneer werk in de roeislag?

**Beschrijving:**

```text
Het O-diagram in Roei-coach laat zien hoe de snelheid van het handvat is opgebouwd uit benen, rug en armen. In deze video: de assen, hoe de lus ontstaat (haal en recover), wat de kleuren betekenen, welke volgorde je verwacht, en hoe je een ploeg vergelijkt. De voorbeelden met schema's zijn getekend, niet gemeten.

Hoofdstukken:
0:00 Waar kijk je naar?
0:06 De assen
0:20 Hoe de lus ontstaat
0:43 De kleuren
0:56 De volgorde in de haal
1:15 Gemiddeld of alle slagen
1:27 Een ploeg vergelijken
1:37 Let op: een schatting

Gratis, zonder account en zonder advertenties. Alles blijft op je telefoon: de app heeft geen toestemming om het internet op te gaan.
Meer informatie, hulp en privacyverklaring: https://roei-coach.nl
De cijfers zijn een schatting uit video: een hulpmiddel voor de coach, geen vervanging van je oog.
```

**Tags:** O-diagram, roeien, roeitechniek, roeicoach, handvatsnelheid, benen rug armen, bewegingsvolgorde, roeislag, haal en recover, Roei-coach, ploeganalyse, videoanalyse

### Video 4

**Titel:** Onder de motorkap van Roei-coach: hoe de app van video naar cijfers komt

**Beschrijving:**

```text
Hoe rekent Roei-coach? Van houdingsherkenning (MediaPipe) via hoeken en slagdetectie naar de snelheden van benen, rug en armen. Ook: de boot als referentie, boordroeien, de koppeling met een Concept2 PM5 en een WaterRower, en wat er wel en niet met je video gebeurt. In gewone taal, met de grenzen erbij.

Hoofdstukken:
0:00 Inleiding
0:09 Het skelet (MediaPipe)
0:43 Slagen vinden
1:08 Snelheid van benen, rug en armen
1:36 De boot als referentie
2:08 Boordroeien
2:34 Ergometer koppelen (PM5 en WaterRower)
3:12 Privacy

Gratis, zonder account en zonder advertenties. Alles blijft op je telefoon: de app heeft geen toestemming om het internet op te gaan.
Meer informatie, hulp en privacyverklaring: https://roei-coach.nl
De cijfers zijn een schatting uit video: een hulpmiddel voor de coach, geen vervanging van je oog.

Roei-coach is niet verbonden aan Concept2 of WaterRower. De namen worden alleen gebruikt om aan te geven met welke ergometers de app samenwerkt.
```

**Tags:** Roei-coach, roeitechniek, houdingsherkenning, MediaPipe, videoanalyse, roeien, ergometer, Concept2 PM5, WaterRower, privacy, on-device, boordroeien, O-diagram, slagdetectie

## Fase 2: productie (gedaan, ter beoordeling)

- **Uitvoer:** `tools/video/out/final/<slug>.mp4` (1920x1080, 30 fps, H.264 ca. 3,2 Mb/s, AAC 128 kb/s, faststart), `<slug>-poster.jpg`, `<slug>.nl.vtt` en `<slug>.nl.srt` (ondertitels apart, niet ingebrand). Kopie voor de website in `website/public/video/`; de MP4's staan daar in `.gitignore` (te groot voor git, 8 tot 41 MB); de Docker-build neemt ze mee uit de lokale map. Slugs: roei-coach-in-het-kort, opname-analyseren, o-diagram-lezen, onder-de-motorkap.
- **Review-set:** `tools/video/out/review/` (MP4's en contactvellen).
- **Gezichten:** alle roeibeelden zijn J06 (tweetal). `tools/video/blur-faces.py` maakt een kopie met onscherpe hoofden (positie uit de pose-landmarks van beide roeiers, elk beeld, met marge); alle beelden en alle schermopnames komen van die kopie. De app analyseert eerst het originele bestand (met onscherpe hoofden valt de herkenning terug van 11 naar 0 betrouwbare halen); daarna is het bestand vervangen door de onscherpe kopie en is de thumbnail vervangen. De speler toont dus de echte analyse op onscherpe beelden.
- **Schermopnames:** Android-emulator (Pixel 10, API 37, eigen instantie op poort 5580; nooit een telefoon), debug-build 0.7.0, demo-modus voor de statusbalk, daarna statusbalk en navigatiebalk weggesneden. Ergometer-beelden zijn demo-data en zeggen dat (`(demo)` in de app, aangevuld met een bijschrift).
- **Animaties:** `tools/video/anim/` (HTML-canvas, huisstijl A), gerenderd met Playwright. Data: echte uitvoer van de rekenkern op J06 (handpositie, snelheden, haalmarkeringen; het O-diagram is afgelezen uit een app-schermafdruk). Schematisch zijn: de volgorde-voorbeelden in video 3 (gemerkt), de boot, de klokken, de WaterRower-koppeling, privacy en de rapportnotitie in video 4.

## Opnieuw maken (fase 2)

```sh
node tools/video/build.mjs vo                   # voice-over, VTT en tijdlijn
node tools/video/build.mjs render [video-id]    # beeld per scene, samenvoegen en coderen
ONLY=2.3,3.2 node tools/video/build.mjs render video-2 video-3   # alleen die segmenten opnieuw
```

Beeldplan per scene: `tools/video/lib/plan.mjs`. Schermopnames staan (niet in git) in `tools/video/out/work/rec`.

## Opnieuw maken (fase 1)

```sh
node tools/video/build.mjs vo            # alle video's: MP3, VTT en timing.json in tools/video/out/vo/
node tools/video/build.mjs vo video-3    # één video
node tools/video/build.mjs check         # alleen de duur per video
node tools/video/build.mjs proef         # uitspraakproef (zonder en met uitspraakregel)
```

De Python-venv met edge-tts (`tools/video/.venv`), de TTS-cache (`tools/video/.cache`) en de uitvoer (`tools/video/out`) staan in `.gitignore`. Een venv maken vereist `python3-venv` (Debian/Ubuntu: `apt install python3-venv`) en internet voor `pip install edge-tts` en de stem (Microsoft Edge online). Teksten wijzig je in `tools/video/scenes.json`, uitspraak in `tools/video/lib/pronunciation.json`.

## Open punten voor de beoordeling

- **PM5 en krachtcurve (besluit: noemen, met demo-beelden):** de teksten zeggen (zoals de app-hulp) dat de krachtcurve van de PM5 exact meeloopt met de video. Bevestigd op een echt toestel is tot nu toe alleen de WaterRower S4 (docs/analyse-algoritmes.md 20.13); voor de PM5 zijn er de spec en de demo-bron. Opnames met de demo zijn voor de video prima, maar de claim in video 1 en 4 hoort pas publiek zodra een echte PM5-opname het bevestigt, of moet "volgens de spec" krijgen.
- **Play Store:** de website zegt nog "Binnenkort in de Play Store". De video's zeggen alleen "gratis" en noemen Android in de eindkaart; er staat geen downloadknop of beloofde datum in.
- **Haal en slag:** zie Afspraken. Alternatief is de app-terminologie ("per haal" voor de hele cyclus) overnemen en de drive "stuw" noemen; dat past beter bij de schermen maar minder bij het roeivocabulaire.
- **Stem:** `app` is ongewijzigd gelaten (zie `pronunciation.json` en de uitspraakproef); luister of "app" goed klinkt, anders staat 'èp' klaar.
