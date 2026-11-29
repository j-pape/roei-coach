#!/bin/sh
# Maakt een kleine synthetische testclip (geen persoon erin) voor de smoke test.
# VP9/WebM, omdat de Chromium van Playwright geen H.264 meekrijgt.
set -eu
out="$(dirname "$0")/../e2e/.generated/synthetic.webm"
mkdir -p "$(dirname "$out")"
ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=640x360:rate=30" -t 2 \
  -c:v libvpx-vp9 -pix_fmt yuv420p -b:v 500k "$out"
echo "Testclip geschreven naar $out"

# Tweede clip: 1080p, lange GOP (keyframe elke 10 s), voor de stap- en afspeeltest in Chromium en Firefox
# (Firefox van Playwright decodeert geen H.264, dus ook hier VP9/WebM).
ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1920x1080:rate=30" -t 10 \
  -c:v libvpx-vp9 -pix_fmt yuv420p -b:v 2M -g 300 -deadline realtime -cpu-used 8 \
  "$(dirname "$0")/../e2e/.generated/long-gop-1080.webm"
echo "Testclip (1080p, lange GOP) geschreven"
