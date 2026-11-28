#!/bin/sh
# Maakt een kleine synthetische testclip (geen persoon erin) voor de smoke test.
# VP9/WebM, omdat de Chromium van Playwright geen H.264 meekrijgt.
set -eu
out="$(dirname "$0")/../e2e/.generated/synthetic.webm"
mkdir -p "$(dirname "$out")"
ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=640x360:rate=30" -t 2 \
  -c:v libvpx-vp9 -pix_fmt yuv420p -b:v 500k "$out"
echo "Testclip geschreven naar $out"
