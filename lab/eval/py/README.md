# lab/eval/py: modelvergelijking persoonsdetector + top-down pose (fase 1c-B)

Offline, Python in Docker (CPU). Detector RTMDet-m 640 -> ByteTrack-achtige tracker -> reflectiefilter -> pose (RTMPose-m body7, RTMPose-m halpe26,
ViTPose-B) -> JSON in schema v2 (`docs/keypoints-schema.md`) -> rapport. Modelkeuze en licenties: `docs/modelkeuze.md`.

## Draaien

```sh
cd lab
docker compose --profile eval-py build eval-py
docker compose --profile eval-py run --rm eval-py                      # alles: manifest-clips, coach-clips, Jos (n01-n09), groottereeks, WhatsApp-sim
docker compose --profile eval-py run --rm eval-py python -m roeipy.run --only 31,n06 --force      # deelverzameling
docker compose --profile eval-py run --rm eval-py python -m roeipy.run --report-only              # alleen rapport opnieuw
```

Bestaande resultaten (`stats/<clip>.json`) worden overgeslagen; `--force` doet alles opnieuw. Standaard: 5 s per clip, detectie elke 6e frame, 4 workers x 2 threads.
Opties: zie de docstring van `roeipy/run.py` (`--jobs`, `--max-seconds`, `--modes`, `--vit-seconds`, `--vit-clips`, `--tiles`, `--det-stride`, `--no-png`).
Gewichten worden bij de eerste run naar het volume `eval-py-cache` gedownload (SHA-256 in `/cache/*/meta.json` en in elk `raw.json`).

## Uitvoer (`lab/eval/out/py/`, gitignored)

| Pad | Inhoud |
|---|---|
| `json/<clip>-<modus>.roei.json` | schema v2; persoon 0 = roeier, daarna overige stabiele tracks. `.meta.json` ernaast: slot -> track-id |
| `raw/<clip>-<modus>.raw.json` | oorspronkelijke sleutelpunten in pixels (COCO-17 / Halpe-26), detectiekaders, track-id's (voor PCK) |
| `stats/<clip>.json` | alle statistiek per clip en modus (bron van het rapport) |
| `png/` | 6 overlays per clip per modus |
| `sweep/` | verkleinde en hercodeerde clips (+ `index.json`) |
| `report.md` | het rapport |

## Imports controleren met de TS-kern

`finalize.mjs` gebruikt de echte rekenkern (`lab/src/analysis`: smoothing, zijde/richting, signalen, haaldetectie, `serializeDocument`/`parseDocument`) via
Node 24 (`--experimental-transform-types` + `ts-loader.mjs`, zonder node_modules) en controleert bij elk bestand dat het door de importer komt.
Alles achteraf nalopen: `node --experimental-transform-types --no-warnings lab/eval/py/verify-import.mjs`.

## Afspraken in de JSON

- Het schema kent geen `null` per landmark: ontbrekende slots (bijv. hiel/voorvoet bij body7, vingers, gezicht-details) zijn `[0,0,0,0]` (visibility 0).
- `visibility` = score van het sleutelpunt (SimCC-/heatmap-maximum, 0..1), niet vergelijkbaar met MediaPipe-visibility. `params.signals.minVisibility` is daarom 0.3.
- Een persoon-slot dat in een frame ontbreekt, krijgt de laatst bekende pose met visibility 0 (rustig One Euro-filter); `persons` is `[]` als geen enkel slot aanwezig is.
- Halpe-grote teen -> `foot_index` (31/32); kleine teen heeft geen slot. COCO-oren/ogen/neus -> 7/8, 2/5, 0.
- `frames[].rois` = de uitsnede die naar het pose-model ging (detectiekader x 1.25).

## Blad-volgcamera (fase 1d, prototype)

Zie `docs/blade-tracking.md`. Draaien (in de eval-py-image, lab gemount op /app):
`python -m roeipy.bladecli --clip J07 --video /testdata/coaches/Jos/VID_20230910_115855.mp4 --landmarks /app/eval/out/json/J07-roi.roei.json --events /testdata/coaches/Jos/VID_20230910_115855.groundtruth.json --t1 14 --gate 0`
Uitvoer in `lab/eval/out/py/blade/` (`<clip>-blade.mp4`, platen in `sheets/`, statistiek). `--render-only [--beta 0.6]` rendert opnieuw uit `<clip>-track.npz`. Kalibratie per clip: `blade-cal/<clip>.json`.
