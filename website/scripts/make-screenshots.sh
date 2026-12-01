#!/bin/sh
# Maakt de webp-schermafbeeldingen in public/screenshots uit de ruwe app-opnames (host, vereist ffmpeg).
# Gebruik: sh scripts/make-screenshots.sh <map-met-bronnen>   (standaard: de scratchpad van de ontwikkelsessie)
# Statusbalk bovenaan en gebaarbalk onderaan worden weggesneden. Beeldmateriaal wisselen: zie README "Schermafbeeldingen".
set -eu
SRC="${1:-/tmp/claude-1000/-home-developer-projects-roei-coach/b4209994-13cd-4205-bced-277a8ce25804/scratchpad}"
OUT="$(dirname "$0")/../public/screenshots"
mkdir -p "$OUT"
p() { # naam bron  (portret 1080x2400: snij 100 px boven en 70 px onder weg)
  ffmpeg -loglevel error -y -i "$SRC/$2" -vf "crop=1080:2230:0:100,scale=720:-1" -c:v libwebp -quality 82 "$OUT/$1.webp"; }
p home        fase5/ui/home2.png
p kentallen   fase4/v3b/j06-screen-01.png
p odiagram    fase4/v3b/j06-screen-05.png
p odiagram-alle fase4/v3b/j06-screen-06.png
p web         fase4/v3b/j06-screen-08.png
p snelheden   fase4/v3b/j06-screen-07.png
p ploeg       fase5/ui/crew-top.png
p ploeg-curven fase5/ui/crew-bottom.png
p kiezen      fase5/ui/sel3.png
# speler: analyse-info (toestelgegevens) onderin weggesneden
ffmpeg -loglevel error -y -i "$SRC/fase5/ui/single-hand.png" -vf "crop=1080:1400:0:100,scale=720:-1" -c:v libwebp -quality 82 "$OUT/speler.webp"
# live (liggend 2400x1080): foutopsporingsregel foutopsporingsregel onderin weggesneden
ffmpeg -loglevel error -y -i "$SRC/fase5/ui/live2.png" -vf "crop=2160:820:0:0,scale=1280:-1" -c:v libwebp -quality 82 "$OUT/live.webp"
