# Fase 1e.3: een echt bootreferentiekader via romp-volgen (prototype, Python)

Probleem: de segmentgrafiek (benen/rug/armen) gebruikt als "boot" het heupgemiddelde over een slag. De camera draait glad mee terwijl de boot binnen elke slag schommelt (de roeier schuift, de boot schuift terug), dus dat gemiddelde is niet de boot: de benen (heup t.o.v. de vaste voetsteun) en het voetanker kloppen niet.
Doel: de eigen beweging van de boot per frame meten, zodat alles in een bootvast kader kan worden uitgedrukt.

Code: `lab/eval/py/roeipy/hull.py` (volgen), `hullcli.py`, `bootframe.py` (analyse en validatie), `hullsheet.py` (contactblad). Uitvoer (gitignored, `lab/eval/out/py/hull/`): `<clip>-boat.json` (transform per frame), `<clip>-boat.npz`, `<clip>-bootframe.json` (alle cijfers hieronder), `<clip>-boatcoords.npz` (gewrichten in bootcoördinaten, anker, segmenten), `<clip>-hullsheet.png`.

## Bronnen van de landmarks

- **J07** en **J03**: MediaPipe `roi`-exports `lab/eval/out/json/J07-roi.roei.json` en `J03-roi.roei.json` (persoon 0 = het slot dat de ROI van het manifest volgde; de identiteitskwestie van J03 is bekend: persoon 0 is de roeier dichtst bij de manifest-ROI, niet gegarandeerd het slagzitje).
- **J06**: volgens de wijziging van de coach de **slagroeier (rechts)**, uit mijn eigen RTMPose-halpe26-run over 26 s (`lab/eval/out/py/json/n06-full26-rtmpose-halpe26.roei.json`, persoon-slot 0 = heup mediaan x = 952 px, de rechter roeier; slot 1 = 752 px is de bootzetter). De nieuwe MediaPipe-export met slagzitje-ROI bestond nog niet (`J06-roi.roei.json` ontbrak in `out/json/`). Halpe26 geeft ook hiel en voorvoet; kniepunten zijn 17-punts COCO-conform. De score-drempel 0,3 voor de enkel komt uit halpe26, niet MediaPipe-visibility.

## Methode

1. **Masker.** Per frame een strook rond de heup: rijen `[heup_y - 0,3 T, heup_y + 0,75 T]`, kolommen `heup_x +- 6 T`, daarbinnen alleen de lichte (wit) pixels (percentiel 62 van de strook, 5x5 gedilateerd): dat is de romp zelf; water en riet bewegen met de wereld en zouden anders de schatting overnemen (een eerste versie volgde daardoor de achtergrond, tx liep weg naar duizenden pixels). Het kader om de lichaamspunten van de roeier (+0,45 T marge) wordt uit het masker gehaald; riemen en blad vallen als uitbijters weg.
2. **KLT.** Shi-Tomasi-kenmerken (tot 240, kwaliteit 0,004, afstand 6 px), `calcOpticalFlowPyrLK` (31x31, 3 niveaus) met voor-/achterwaartse controle (< 1,5 px).
3. **Transformatie per frame.** Elk punt draagt zijn bootcoördinaat. De bootverplaatsing `t` = robuuste mediaan van (beeldpositie - bootcoördinaat), twee tot drie rondes met een uitbijterdrempel van 2,5 px, **gepoort** binnen 80 px van de grove voorspelling (heupgemiddelde, 2,4 s boxcar) om achtergrondpunten te weren. Nieuwe punten (aanvulling tot 70% van het maximum) krijgen hun bootcoördinaat uit de dan geldende transformatie; zo is er geen frame-op-frame-optelling van fouten, alleen de keten van vervangingen.
4. **Gat.** Minder dan 4 inliers (riet voor de romp, gladde romp zonder kenmerken): `ok=false`, de verplaatsing wordt met het heupgemiddelde doorgeschoven en de punten worden opnieuw gezaaid. De analyse interpoleert zulke gaten lineair en rekent alleen slagen mee met >= 80% gemeten frames en een meting rond catch en finish.
5. **Geen schaal en rotatie.** De schaal (zoom) en rotatie zijn niet geschat: de eerste versie schatte een gelijkvormigheid (RANSAC `estimateAffinePartial2D`), maar die dreef onrealistisch af (schaal 0,48-1,18 in 25 s terwijl de roeier even groot bleef; de romp-strook is smal en bijna collineair, dus schaal en rotatie zijn slecht bepaald). De uitvoer heeft `s = 1`, `theta = 0` en is dus een zuivere verplaatsing; het formaat laat s en theta wel toe. Een zoomende camera wordt daarom niet gecorrigeerd (J07 zoomt langzaam).
6. **Boot-as** = de x-as van het bootkader (beeld van frame 0); niet apart geschat uit de romp (de camera staat in de clips ongeveer loodrecht).

### Formaat `<clip>-boat.json` (voor de TS-port)

```json
{ "format": "roei-boat-transform", "version": 1, "clip": "J06", "video": "...mp4", "fps": 30,
  "model": "image = s * R(theta) * boat + (tx, ty) ...", "reference": 0,
  "frames": [ { "index": 0, "timeSec": 0.0, "s": 1.0, "theta": 0.0, "tx": 0.0, "ty": 0.0, "inliers": 0, "ok": true }, ... ] }
```
`boat = R(-theta) * (image - t) / s` (pixels van het volledige-resolutiebeeld, bootkader = beeld van `reference`). `ok = false` betekent: geen meting (waarde = doorgeschoven schatting); consumenten moeten over zulke gaten interpoleren. De ruwe verplaatsing is ruizig: smooth (Gauss, sigma ca. 0,2 s) voor gebruik; dat is wat `bootframe.py --smooth-s 0.2` doet. Het bootkader is een **keten**: over lange tijd kan het afdrijven, dus het voetanker wordt lokaal (mediaan binnen +-4 s) bepaald.

## Resultaten (sigma 0,2 s, alleen slagen met betrouwbare romp-meting)

| clip | romp ok % (frames) | slagen goed / totaal | mediane inliers |
|---|---|---|---|
| J07 (9 slagen) | 84 | **3 / 9** | 23 |
| J06 (11, slagroeier) | 91 | **11 / 11** | 55 |
| J03 (9, geannoteerd bereik) | 72 | 8 / 9 | 43 |

### Fysica-validatie

| meting | J07 (3 goede slagen) | J06 (11) | J03 (8) |
|---|---|---|---|
| heupverplaatsing per drive langs de boot, mediaan (min-max), in T | 1,19 (-0,05 tot 1,37) | **1,00 (0,85-1,21)** | **1,06 (0,56-1,47)** |
| aandeel van de drive-frames met de verwachte bewegingsrichting | 100% | 100% | 100% |
| kniehoek bij catch / bij finish (mediaan, IQR), met het lokale voetanker | 56 (40) / 137 (39) | 49 (13) / **170 (7)** | 60 (23) / **159 (13)** |
| knie-x min anker-x bij catch (T) | 0,13 (IQR 0,74) | **-0,05 (0,09)** | -0,05 (0,19) |
| enkel-spreiding binnen een slag (robuuste sd, x / y, T), heupgemiddelde-kader -> hull-kader | 0,36 / 0,07 -> 0,46 / 0,09 | 0,31 / 0,09 -> **0,22** / 0,07 | 0,45 / 0,19 -> 0,82 / 0,18 |

- De **heupverplaatsing** (de schuifslag) is nu groot en monotoon (J06 en J03: ca. 1,0-1,1 T; omdat T hier 54 px is komt dat overeen met ca. 55-60 px en het verwachte bereik 0,6-0,7 m). In het heupgemiddelde-kader meet de eerste grafiek 0,3-0,6 T. In J07 gaf alleen de eerste twee slagen dit (1,37 en 1,19 T); een derde "goede" slag geeft -0,05 T (waarschijnlijk toch een verkeerde meting), de andere slagen zijn te vaak niet gemeten.
- **Benen komen vlak** bij de finish op J06 (kniehoek 170 graden, IQR 7) en J03 (159 graden): met het vaste anker in het bootkader strekken de benen dus wel, wat in de eerste grafiek niet lukte. Bij de catch staat de knie vrijwel recht boven de voeten (-0,05 T op J06 en J03: de coachregel "bij de catch zit de knie boven de voeten" klopt).
- **Enkel-spreiding**: alleen op J06 (stroke seat, 11 slagen, de beste romp-meting) kleiner in x (0,31 -> 0,22 T); op J07 en J03 groter. De spreiding mengt de ruis van de enkelschatting (MediaPipe 0,3-0,4 T, halpe26 iets minder) met de ruis van de romp-verplaatsing. Een strikt stationaire enkel in bootkader is dus niet aangetoond; wel de grote lijn (benen strekken, heup schuift 1 T).
- **Het voetanker** = mediaan van zekere enkelmetingen (score >= 0,3) binnen +-4 s in bootcoordinaten (`anchor_t`). Ook de vaste, eenmalige variant (mediaan over de hele clip) werd uitgerekend: die is door afdrijven van de keten onbruikbaar (kniehoek bij catch 20-40 graden), dus lokaal is de aanbevolen vorm. **Een-klik-anker** is ingebouwd (`--foot-click x,y,t`: een pixel op tijd t wordt naar bootcoordinaten omgerekend); op J06 getest met een willekeurige klik: de kniehoek bij finish 170 graden, dus de uitkomst hangt weinig van het precieze anker af zolang het in de buurt van de voeten ligt.

### Segmentdecompositie (langs de boot; legs = heup - anker, trunk = schouder - heup, arms = pols - schouder; pieksnelheid in % van de drive of de herstelfase; mediaan over slagen)

| clip | drive-aandeel | piek in drive (benen / romp / armen) | piek in herstel (armen / romp / benen) |
|---|---|---|---|
| J07, hull (3 slagen, onbetrouwbaar) | 38% | 77 / 58 / 79 | 36 / 40 / 62 |
| J07, heupgemiddelde-kader (eerste grafiek) | 38% | 76 / 55 / 88 | 31 / 41 / 76 |
| J06 slagroeier, hull (11) | 33% | **21 / 77 / 88** | **33 / 47 / 60** |
| J06, heupgemiddelde-kader (eerste grafiek, bootzetter/dichtbij) | 34% | 89 / 71 / 94 | 34 / 44 / 63 |
| J03, hull (8) | 29% | **47 / 82 / 100** | 42 / 52 / 67 |

Verwacht: drive benen -> romp -> armen; herstel armen/romp samen -> benen. J06 en J03 laten dat nu zien (benen eerst, dan romp, dan armen; in het herstel armen en romp eerst, benen laatst). J07 is te zwak om iets te zeggen.
**Let op de gevoeligheid:** de piektijd van de benen hangt van de gladstrijking van de bootverplaatsing af (J06: 9% bij sigma 0,08 s, 18% bij 0,15 s, 21% bij 0,2 s, 42% bij 0,3 s); de romp- en armpieken en de herstelpieken zijn stabiel (+-2-3 procentpunt). De absolute plaatsing van de beenpiek moet dus nog niet worden overgenomen; wel de volgorde. (De J06-rij links is bovendien de slagroeier, niet de roeier van de eerste grafiek, dus niet één op één vergelijkbaar.)

## Wanneer het volgen mislukt

- **J07 (84% frames, 3/9 slagen goed):** voorgrondriet (3,9-8 s e.v.) verbergt de romp, de witte romp heeft nauwelijks kenmerken (bijna alleen randen: horizontale randen leggen de x-verplaatsing niet vast, alleen letters, de dol-halsband en de gekleurde boeg doen dat), en het licht is hard. Dan vallen punten uit en zijn er te weinig inliers.
- **J03 (72%):** de quad-romp is lang en grijs; periodiek te weinig punten. Het volgen lijkt hier ook systematisch te driften (enkel-spreiding 0,82 T); de persoon-identiteit van het slagzitje is niet bevestigd.
- **Reflecties en water:** dit was de eerste faalwijze (punten op het water/riet). Het lichtmasker plus de poort van 80 px lost dat op, maar beperkt het volgen tot de romp en laat weinig marge.
- **Panning/bewegingsonscherpte** gaf geen zichtbare ontsporing bij J06; de camera volgt daar rustig.
- **Schaal/rotatie:** niet geschat (zie boven); een sterke zoom of kanteling wordt niet gecorrigeerd.

## Port-notities (TS/Kotlin)

- Kosten in Python op 1080p: 65 ms per frame inclusief decoderen (alleen een strook van ca. 12 x 1,05 T wordt verwerkt). Het KLT-deel is ca. 5-10 ms bij 100-240 punten; de rest is decoderen en kenmerken zoeken.
- Pure TS/Kotlin KLT is haalbaar: een piramide-LK met 31x31-vensters op 100-250 punten is eenvoudig (Sobel, 2x2-normaalvergelijking, 3 niveaus); OpenCV (Android) heeft `calcOpticalFlowPyrLK` direct. Voor de browser kan dezelfde stap met een bescheiden TS-implementatie op een gedownscaled strookbeeld (bijvoorbeeld de strook op halve resolutie); dat kost naar schatting < 10 ms per frame, niet gemeten.
- Wat nodig is: de heup- en lichaamspunten (masker, poort), grijswaardenbeeld van de romp-strook, een lijst punten met bootcoordinaat, mediaan-consensus (geen RANSAC nodig bij alleen verplaatsing).
- Verbeterpunten: (a) betere punten op de romp (bijv. de dol-halsband en rigger-delen boven de romp; die staan nu deels in het lichaamsmasker), (b) een oppervlakte-/randdetectie om x vast te leggen als de romp kenmerkloos is, (c) schaal en rotatie schatten met strengere voorwaarden (een Kalman-voorspelling, of schaal uit de roeierhoogte), (d) een toets op ankerstabiliteit per slag (spreiding) als kwaliteitsvlag.

## Samenvatting voor de beslissing

De heup schuift in het hull-kader ca. 1 T (waar de eerste grafiek 0,3-0,6 T gaf), de benen strekken tot 160-170 graden, de knie staat bij de catch boven de voeten, en de drive-volgorde wordt benen -> romp -> armen op J06 en J03. De kwaliteit hangt sterk van de romp-meting af: op J06 (slagroeier, 91% gemeten, 11/11 slagen) is het overtuigend; op J03 redelijk (met een mogelijke afdrift); op J07 is het volgen onvoldoende (3 van 9 slagen). De enkelspreiding verbetert alleen op J06. Aanbeveling: de hull-vol-aanpak gebruiken met een kwaliteitsvlag per slag, en eerst J07/J03-volgen verbeteren (kenmerken boven de romp, schaal/rotatie) voordat de segmentgrafiek hier definitief op leunt.

---

# Fase 1e.5: robuuster bootkader met meerdere schatters, vertrouwen en fusie

Code: `lab/eval/py/roeipy/boat.py`, `boatcli.py` (naast `hull.py`/`hullcli.py` van 1e.3, die ongewijzigd blijven); analyse en cijfers via `bootframe.py` (nu met `--boat <npz> --tag`). Uitvoer: `lab/eval/out/py/hull/<clip>_F-boat.json` (formaat versie 2), `<clip>_F-boat.npz`, `<clip>_F-bootframe.json`. Instellingen per clip: J07 = hull+rigger+pin+marker, J06 = hull+rigger+marker (stroke seat, landmarks als in 1e.3), J03 = hull+rigger+pin (zonder marker: die maakte J03 slechter).

## Architectuur: losse schatters + fusie (past op `Estimate {value, confidence, source}`)

Elke schatter levert per frame een verplaatsing (tx, ty) en een vertrouwen 0..1 in hetzelfde bootkader (translatie; s = 1, theta = 0):

| schatter | wat | hoe |
|---|---|---|
| `hull` | witte rompstrook | KLT op kenmerken in de strook; vertrouwen = min(1, n_inliers/15) * exp(-mad/2 px) |
| `rigger` | donkere neutrale structuur rond de roeier (dolhalsband, rigger, rails) | idem op een tweede puntenset met een ander masker |
| `pin` | dol uit de riemlijnen | snijding van de riemlijnen (hand -> schachteinde, ronde-1-lijnen) over een venster van +-6 frames; vertrouwen uit de hoekdiversiteit en restfout; boot-coordinaat van de dol = lopende mediaan van (beeld - gefuseerde verplaatsing). Zwak en schaars (3-12% van de frames), niet beschikbaar voor J06 (de lijnen horen bij de andere roeier) |
| `marker` | **gekleurde markering op de romp** (boegstreep, bal, letters) | grootste verzadigde kleurblob in de rompstrook buiten het lichaam; wordt gevolgd via zijn bootcoordinaat (gate 60 px, groeit met 1,5 px per verloren frame tot 130) en de tint van de eerste waarneming. Zonder textuurprobleem, 7 ms per frame |

**Fusie (hierarchisch, met herverankering):**
1. Elke schatter krijgt een betrouwbaarheidsprior (marker 1,0; hull 0,6; rigger 0,5; pin 0,4) en kandidaten met vertrouwen <= 0,15 vallen af.
2. Is de marker aanwezig met vertrouwen > 0,3, dan is de gefuseerde verplaatsing die van de marker; de KLT-sets die meer dan 6 px afwijken worden **herverankerd** (hun bootcoordinaten worden uit de gefuseerde verplaatsing herberekend). Zo delen alle schatters een kader en driften ze niet uit elkaar.
3. Zonder marker: gewogen gemiddelde van de kandidaten binnen 12 px van de sterkste kandidaat.
4. Geen kandidaat: vasthouden met de beweging van het heupgemiddelde, `ok = false`.
Nieuwe KLT-punten krijgen hun bootcoordinaat uit de gefuseerde verplaatsing.

**Formaat v2** (`<clip>_F-boat.json`): zelfde velden als v1 (`index, timeSec, s, theta, tx, ty, inliers, ok`) plus per frame `conf` (gefuseerd), `source` (bijv. `marker+hull`, `hull+rigger`, `hold`) en `estimators: { hull|rigger|pin|marker: {tx, ty, conf} }`. Een v1-lezer die alleen `tx, ty, ok` gebruikt werkt ongewijzigd.

## Algoritme-wijzigingen die de port moet overnemen

1. **Rijen van het rompmasker (bugfix t.o.v. mijn eerste 1e.5-poging, en let op in de TS-poort):** de rompstrook is `[heup_y + 0,3 T, heup_y + 0,75 T]`, niet erboven. Rijen boven de romp (zitting, lichaam, achtergrond) lijken met de camera mee te bewegen en laten de schatting het heupgemiddelde volgen.
2. **Kleurfilter:** alleen lichte (percentiel 62 van de strook) en *laag verzadigde* pixels (S < 60 in HSV): groen/bruin riet en gekleurd water vallen af.
3. **Strengere LK:** `minEigThreshold` 0,003-0,01 (kwaliteit 0,01-0,02) in plaats van de standaard; randpunten schuiven langs de witte randen en geven geen betrouwbare x.
4. **Banken voor herverankering:** per KLT-set een bank van 25x25-fragmenten met hun bootcoordinaat (tot 150, elke 8 frames aangevuld); bij verlies wordt `matchTemplate` (NCC >= 0,8, zoekgebied +-75 px rond de voorspelling) gebruikt om dezelfde punten terug te vinden; consensus op de verplaatsing.
5. **Marker-schatter** (hierboven) en de **hierarchische fusie**.
6. Lichaamsmasker: bbox van alle lichaamspunten (schouder, elleboog, pols, heup, knie, enkel, voet, hiel) + 0,45 T. Alleen het onderlichaam gebruiken (eerste proef) liet armen/romp in de strook en gaf een verkeerde verplaatsing.
7. Schaal/rotatie blijven achterwege (zie 1e.3); een twee-puntsbasis langs de romp is niet geprobeerd, de strook levert te weinig betrouwbare puntclusters.

## Resultaten (sigma 0,2 s)

| clip (configuratie) | frames ok | slagen >= 80% ok | heupverplaatsing per drive, per slag (T) | enkel-spreiding binnen slag x (T): heupgemiddelde -> boot | kniehoek catch/finish | piek in drive (benen/romp/armen) |
|---|---|---|---|---|---|---|
| J07 (alle vier) | 98% | **9 / 9** | 0,98 0,79 2,58 0,31 0,30 1,39 -0,98 0,97 0,99 | 0,30 -> 0,27 | 42 / 164 | 59 / 58 / 89 |
| J06 stroke seat (hull+rigger+marker) | 97% | 11 / 11 | 0,8-1,24 (mediaan 1,09) | 0,35 -> **0,21** | 53 / 172 | 23 / 77 / 88 |
| J03 (hull+rigger+pin) | 67% | 6 / 9 | 0,95-1,33 | 0,42 -> 0,69 | n.v.t. | n.v.t. |

Ter vergelijking (1e.3): J07 84% / 3 van 9; J06 91% / 11 van 11 (spreiding 0,31 -> 0,22); J03 72% / 8 van 9 (0,45 -> 0,82).

**Aandeel per schatter (frames waarin de schatter meedeed in de gefuseerde verplaatsing):**
- J07: marker 66%, rigger 47%, hull 42%, pin 1%; alleen marker 30%, alleen KLT (hull/rigger) 22%; vasthouden 1,3%.
- J06: hull 86%, rigger 78%, marker 34%; vasthouden 2,8%.
- J03 (zonder marker): hull+rigger 59%, alleen hull 4%, pin 2%; vasthouden **33%**.

## Eerlijke conclusie

- **Dekking is gehaald, juistheid nog niet overal.** J07 haalt nu 98% en 9/9 slagen op het criterium "frames ok", maar de heupverplaatsing per slag (fysica: ca. 1,0-1,3 T) klopt maar in 5 van de 9 slagen (0,79-1,39), de rest is 0,3 of 2,6 of negatief: het bootkader is daar fout hoewel `ok` waar is. De volgorde benen -> romp -> armen is nog niet duidelijk (59 / 58 / 89). Een run met de marker alleen (zeven slagen, 7 ms per frame) gaf 0,78-1,07 T, een kniehoek 47/165 graden, en in één variant benen 35 -> romp 58 -> armen 93, maar de resultaten wisselden sterk met kleine parameterwijzigingen (de marker verliest en hervindt een verkeerde blob); dat is dus niet stabiel genoeg om als "opgelost" te melden.
- **J03 doel niet gehaald:** de enkel-spreiding in x is in het bootkader groter (0,69 T) dan in het heupgemiddelde-kader (0,42 T), terwijl de heupverplaatsing wel klopt (0,95-1,33 T) en de dekking 67% is. De marker maakt J03 slechter (ok 70%, heupverplaatsing foutief), dus uit. De spreiding mengt enkelruis (de MediaPipe-enkel van persoon 0 in de quad) met bootruis; de y-spreiding is wel lager (0,15 tegen 0,18).
- **J06 niet verslechterd** (juist de spreiding 0,31 -> 0,21 en dekking 97%).
- **Marker:** een gekleurde romp-markering is een veel beter anker dan randen op een witte romp (J07: heupverplaatsing per slag dan 0,9-1,1 T), maar werkt alleen als de romp zo'n markering heeft, kan op bladen/kleding grijpen, en verliest hem bij voorgrondriet (J07 6,7-7,9 s en 12,7-13,2 s).
- **Pin-schatter:** weinig bijdrage (1-3% van de frames): de riemlijnen veranderen te langzaam van hoek rond catch/finish, juist waar de romp-KLT uitvalt.
- Kosten in Python: 100-165 ms per frame met alle schatters (de marker alleen 7 ms; de KLT-sets met matchTemplate-banken zijn de duurste delen). De port kan beginnen met marker + hull-KLT en de bank weglaten.

## Voorstel voor een vervolg

1. Per-slag-kwaliteitsvlag op basis van de heupverplaatsing (> 0,7 T) in het bootkader en op `ok`, zodat foute slagen niet in de segmentgrafiek komen.
2. De marker robuuster maken: tint en vorm bewaren, blob alleen binnen de romprijen, meerdere markers (bijv. boeg en hek) en de afstand daartussen als controle (dat geeft ook de schaal).
3. Offline tweede ronde: de marker-track met een gladde baan (Kalman/RTS) laten vullen i.p.v. vasthouden.
