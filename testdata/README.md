# Testdata

Hier komen de testvideo's en de bijbehorende exports (`*.roei.json`). Alles in deze map behalve dit bestand staat in `.gitignore`
(video's zijn groot en privé; ze verlaten je computer niet).

## Welk beeld we nodig hebben

Alle opnames bij voorkeur op **60 fps**, liggend of staand maakt niet uit, zo stabiel mogelijk, roeier(s) volledig in beeld.

1. **Skiff, zijaanzicht vanaf de fiets** (langs de kant, ongeveer even snel als de boot).
2. **Skiff, zijaanzicht vanaf de coachboot.**
3. **Verschillende slagfrequenties** per opstelling: rustig (ca. 18), middel (ca. 24), hoog (ca. 32) en sprint (36 of meer). Minstens 20 halen per tempo.
4. **Een 2x** in zijaanzicht.
5. **Een 4x of 4+** in zijaanzicht.
6. Variatie in omstandigheden: tegenlicht, slecht licht, reflecties op het water, een bewegende (trillende) camera.
7. Voor later: een opname **van boven (drone)**, apart gelabeld.

## Naamgeving (voorstel)

`<boot>-<standpunt>-<tempo>spm-<fps>fps.mp4`, bijvoorbeeld `1x-fiets-24spm-60fps.mp4`. De exports van het lab krijgen automatisch
dezelfde naam met `.roei.json`.

## Referentie markeren

Open de video in het lab, laat de analyse draaien en markeer handmatig catch (`C`) en finish (`F`) op het juiste frame, minstens
10 halen per video. Exporteer daarna de JSON naar deze map.

## Formaat

MP4 (H.264) of WebM speelt in vrijwel elke browser. Van een telefoon: de standaard camera-opname is goed (HEVC werkt niet in alle browsers; zet dan om met `ffmpeg -i in.mov -c:v libx264 uit.mp4`).
