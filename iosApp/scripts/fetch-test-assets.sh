#!/usr/bin/env bash
# Test files for the simulator CI (not in git, not in the TestFlight build): the 9c-1 demo video and the 9c-2 analysis videos. They go in iosApp/Resources/ (see .gitignore).
# The pose models are fetched by `fetch-models.sh`. Runs in CI before `xcodegen generate`; also works on a Mac. Requires curl, shasum and ffmpeg.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p Resources build

fetch() { # url, path, sha256
  local url="$1" file="$2" sha="$3"
  if [ -f "$file" ] && [ "$(shasum -a 256 "$file" | cut -d' ' -f1)" = "$sha" ]; then echo "$file: already present"; return; fi
  curl -fsSL -A "roei-coach-ci/1.0 (test assets)" -o "$file" "$url"
  local actual; actual="$(shasum -a 256 "$file" | cut -d' ' -f1)"
  if [ "$actual" != "$sha" ]; then echo "SHA-256 of $file does not match: expected $sha, got $actual" >&2; exit 1; fi
  echo "$file: fetched and verified"
}

# The test image for the analysis: a standing portrait of a man (nineteenth-century photo from the Library of Congress, LCCN2005692477), public domain
# (PD-old-100 / CC-PD-Mark) via Wikimedia Commons, 960 px wide (and not in git):
# https://commons.wikimedia.org/wiki/File:Full-length_portrait_of_a_man,_standing,_facing_front_LCCN2005692477.jpg
fetch "https://upload.wikimedia.org/wikipedia/commons/thumb/d/de/Full-length_portrait_of_a_man%2C_standing%2C_facing_front_LCCN2005692477.jpg/960px-Full-length_portrait_of_a_man%2C_standing%2C_facing_front_LCCN2005692477.jpg" \
  build/analyse-person.jpg e25d9a451e68a60bd3d3591a22cfc7c71acfcf041f6ded6e600acb980336df45

# Demo video for the CI screenshots of the player (phase 9c-1): 20 s, 30 fps, 1280x720 (16:9, like the fake analysis in `DemoData`), H.264 in MP4, with the burned-in time
# of ffmpeg's testsrc (no fonts needed, no real people). Many key frames, so seeking with zero tolerance is fast and exact.
if [ ! -f Resources/demo-video.mp4 ]; then
  ffmpeg -y -loglevel error -f lavfi -i "testsrc=size=1280x720:rate=30:duration=20" \
    -c:v libx264 -profile:v main -pix_fmt yuv420p -g 15 -movflags +faststart Resources/demo-video.mp4
fi
echo "demo-video.mp4: $(ls -l Resources/demo-video.mp4 | awk '{print $5}') bytes"

# Analysis videos (phase 9c-2): the portrait (cropped to the photo itself, no card border) shown small, 150 px high on a grey 1920x1080 canvas (like a rower in a boat: the initial
# follow window of the app is 15% x 20% of the frame, so a person must fit in it), swaying gently sideways, 30 fps, H.264, MP4. A real recording of a rower must not go in the
# public repo; this is a public-domain image with one person, enough to prove the chain runs (decode frames, MediaPipe, follow window, AnalysisResult, player with skeleton).
#  - analyse-test.mp4: 3 s, stored upright.
#  - analyse-test-rot.mp4: the same frames, stored sideways (1080x1920) with a display rotation of 90 degrees (like a portrait iPhone recording): tests rotation via preferredTransform.
#  - analyse-long.mp4: 40 s, for the screenshot in the middle of a running analysis.
tmp="$(mktemp -d)"
make_video() { # seconds, output
  ffmpeg -y -loglevel error -f lavfi -i "color=c=0x909090:s=1920x1080:r=30" -loop 1 -framerate 30 -i build/analyse-person.jpg \
    -filter_complex "[1:v]crop=628:963:166:86,scale=98:150[p];[0:v][p]overlay=x='911+60*sin(2*PI*t/3)':y=465:shortest=1,format=yuv420p" \
    -t "$1" -c:v libx264 -profile:v main -g 15 -movflags +faststart "$2"
}
if [ ! -f Resources/analyse-test.mp4 ]; then make_video 3 Resources/analyse-test.mp4; fi
if [ ! -f Resources/analyse-test-rot.mp4 ]; then
  ffmpeg -y -loglevel error -i Resources/analyse-test.mp4 -vf "transpose=2" -c:v libx264 -profile:v main -g 15 -pix_fmt yuv420p "$tmp/side.mp4"
  # -display_rotation (input option) sets the display matrix: 270 degrees counter-clockwise = 90 degrees clockwise
  ffmpeg -y -loglevel error -display_rotation:v:0 270 -i "$tmp/side.mp4" -c copy -movflags +faststart Resources/analyse-test-rot.mp4
fi
if [ ! -f Resources/analyse-long.mp4 ]; then make_video 40 Resources/analyse-long.mp4; fi
#  - analyse-live.mp4: 240 s, played in real time as the camera of the live-screen CI (the simulator can be slow; the video must not run out before the recording).
if [ ! -f Resources/analyse-live.mp4 ]; then make_video 240 Resources/analyse-live.mp4; fi
rm -rf "$tmp"
ls -l Resources/analyse-*.mp4
