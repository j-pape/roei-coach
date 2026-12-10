#!/usr/bin/env bash
# Testbestanden voor de CI (niet in git): de pose-proef van fase 9b-1a (blijft tot 9c-2) en de demovideo van 9c-1. Haalt ze op in iosApp/Resources/ (niet in git, zie .gitignore).
# Draait in CI vóór `xcodegen generate`; werkt ook op een Mac. Vereist curl, shasum en ffmpeg.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p Resources

fetch() { # url, bestand, sha256
  local url="$1" file="Resources/$2" sha="$3"
  if [ -f "$file" ] && [ "$(shasum -a 256 "$file" | cut -d' ' -f1)" = "$sha" ]; then echo "$2: al aanwezig"; return; fi
  curl -fsSL -A "roei-coach-spike/1.0 (feasibility test)" -o "$file" "$url"
  local actual; actual="$(shasum -a 256 "$file" | cut -d' ' -f1)"
  if [ "$actual" != "$sha" ]; then echo "SHA-256 van $2 klopt niet: verwacht $sha, kreeg $actual" >&2; exit 1; fi
  echo "$2: opgehaald en gecontroleerd"
}

# Spike A: MediaPipe-posemodel (zelfde bestand en hash als lab/scripts/fetch-models.mjs en de Android-app; Apache 2.0).
fetch "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task" \
  pose_landmarker_full.task 5134a3aad27a58b93da0088d431f366da362b44e3ccfbe3462b3827a839011b1

# Spike A: testbeeld, een staand portret van een man (negentiende-eeuwse foto uit de Library of Congress, LCCN2005692477), publiek domein
# (PD-old-100 / CC-PD-Mark) via Wikimedia Commons, 960 px breed:
# https://commons.wikimedia.org/wiki/File:Full-length_portrait_of_a_man,_standing,_facing_front_LCCN2005692477.jpg
fetch "https://upload.wikimedia.org/wikipedia/commons/thumb/d/de/Full-length_portrait_of_a_man%2C_standing%2C_facing_front_LCCN2005692477.jpg/960px-Full-length_portrait_of_a_man%2C_standing%2C_facing_front_LCCN2005692477.jpg" \
  spike-person.jpg e25d9a451e68a60bd3d3591a22cfc7c71acfcf041f6ded6e600acb980336df45

# Demovideo voor de CI-schermafdrukken van de speler (fase 9c-1): 20 s, 30 fps, 1280x720 (16:9, zoals de nepanalyse in `DemoData`), H.264 in MP4, met de ingebrande tijd
# van ffmpeg's testsrc (geen lettertypen nodig, geen echte mensen). Veel sleutelbeelden, zodat zoeken met nultolerantie snel en exact is. Niet in git.
if [ ! -f Resources/demo-video.mp4 ]; then
  ffmpeg -y -loglevel error -f lavfi -i "testsrc=size=1280x720:rate=30:duration=20" \
    -c:v libx264 -profile:v main -pix_fmt yuv420p -g 15 -movflags +faststart Resources/demo-video.mp4
fi
echo "demo-video.mp4: $(ls -l Resources/demo-video.mp4 | awk '{print $5}') bytes"
