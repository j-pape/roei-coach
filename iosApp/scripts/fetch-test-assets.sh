#!/usr/bin/env bash
# Testbestanden voor de simulator-CI (niet in git, niet in de TestFlight-build): de demovideo van 9c-1 en de analysevideo's van 9c-2. Komen in iosApp/Resources/ (zie .gitignore).
# De posemodellen halen `fetch-models.sh` op. Draait in CI vóór `xcodegen generate`; werkt ook op een Mac. Vereist curl, shasum en ffmpeg.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p Resources build

fetch() { # url, pad, sha256
  local url="$1" file="$2" sha="$3"
  if [ -f "$file" ] && [ "$(shasum -a 256 "$file" | cut -d' ' -f1)" = "$sha" ]; then echo "$file: al aanwezig"; return; fi
  curl -fsSL -A "roei-coach-ci/1.0 (test assets)" -o "$file" "$url"
  local actual; actual="$(shasum -a 256 "$file" | cut -d' ' -f1)"
  if [ "$actual" != "$sha" ]; then echo "SHA-256 van $file klopt niet: verwacht $sha, kreeg $actual" >&2; exit 1; fi
  echo "$file: opgehaald en gecontroleerd"
}

# Het testbeeld voor de analyse: een staand portret van een man (negentiende-eeuwse foto uit de Library of Congress, LCCN2005692477), publiek domein
# (PD-old-100 / CC-PD-Mark) via Wikimedia Commons, 960 px breed (en niet in git):
# https://commons.wikimedia.org/wiki/File:Full-length_portrait_of_a_man,_standing,_facing_front_LCCN2005692477.jpg
fetch "https://upload.wikimedia.org/wikipedia/commons/thumb/d/de/Full-length_portrait_of_a_man%2C_standing%2C_facing_front_LCCN2005692477.jpg/960px-Full-length_portrait_of_a_man%2C_standing%2C_facing_front_LCCN2005692477.jpg" \
  build/analyse-person.jpg e25d9a451e68a60bd3d3591a22cfc7c71acfcf041f6ded6e600acb980336df45

# Demovideo voor de CI-schermafdrukken van de speler (fase 9c-1): 20 s, 30 fps, 1280x720 (16:9, zoals de nepanalyse in `DemoData`), H.264 in MP4, met de ingebrande tijd
# van ffmpeg's testsrc (geen lettertypen nodig, geen echte mensen). Veel sleutelbeelden, zodat zoeken met nultolerantie snel en exact is.
if [ ! -f Resources/demo-video.mp4 ]; then
  ffmpeg -y -loglevel error -f lavfi -i "testsrc=size=1280x720:rate=30:duration=20" \
    -c:v libx264 -profile:v main -pix_fmt yuv420p -g 15 -movflags +faststart Resources/demo-video.mp4
fi
echo "demo-video.mp4: $(ls -l Resources/demo-video.mp4 | awk '{print $5}') bytes"

# Analysevideo's (fase 9c-2): het portret als video (30 fps, een zachte zijwaartse beweging, zodat de frames verschillen), 720x900, H.264, MP4. Een echte opname van een roeier mag niet in
# de publieke repo; dit is een publiekdomeinbeeld met één persoon, genoeg om te bewijzen dat de keten loopt (frames decoderen, MediaPipe, volgkader, AnalysisResult, speler met skelet).
#  - analyse-test.mp4: 3 s, rechtop opgeslagen.
#  - analyse-test-rot.mp4: dezelfde beelden, zijwaarts opgeslagen (900x720) met een weergaverotatie van 90 graden (zoals een staande iPhone-opname): test de rotatie via preferredTransform.
#  - analyse-long.mp4: 40 s, voor de schermafdruk midden in een lopende analyse.
tmp="$(mktemp -d)"
sway="scale=840:1048,crop=720:900:'60+40*sin(2*PI*t/3)':80,format=yuv420p"
if [ ! -f Resources/analyse-test.mp4 ]; then
  ffmpeg -y -loglevel error -loop 1 -framerate 30 -i build/analyse-person.jpg -t 3 -vf "$sway" \
    -c:v libx264 -profile:v main -g 15 -movflags +faststart Resources/analyse-test.mp4
fi
if [ ! -f Resources/analyse-test-rot.mp4 ]; then
  ffmpeg -y -loglevel error -i Resources/analyse-test.mp4 -vf "transpose=2" -c:v libx264 -profile:v main -g 15 -pix_fmt yuv420p "$tmp/side.mp4"
  # -display_rotation (invoeroptie) zet de weergavematrix: 270 graden tegen de klok in = 90 graden met de klok mee
  ffmpeg -y -loglevel error -display_rotation:v:0 270 -i "$tmp/side.mp4" -c copy -movflags +faststart Resources/analyse-test-rot.mp4
fi
if [ ! -f Resources/analyse-long.mp4 ]; then
  ffmpeg -y -loglevel error -loop 1 -framerate 30 -i build/analyse-person.jpg -t 40 -vf "$sway" \
    -c:v libx264 -profile:v main -g 15 -movflags +faststart Resources/analyse-long.mp4
fi
rm -rf "$tmp"
ls -l Resources/analyse-*.mp4
