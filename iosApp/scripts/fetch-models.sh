#!/usr/bin/env bash
# De MediaPipe-posemodellen voor de iOS-app (niet in git): `pose_landmarker_full.task` (live en personen zoeken) en `pose_landmarker_heavy.task` (analyse van opgenomen video),
# via `PoseModel` in :core. Zelfde bestanden en SHA-256 als de Android-downloadtaken (`fetchPoseModelFull` / `fetchPoseModelHeavy` in android/app/build.gradle.kts) en
# lab/scripts/fetch-models.mjs; Apache 2.0. Komen in iosApp/Resources/ (niet in git, zie .gitignore), waar project.yml ze als app-resource oppakt.
# Draait in CI vóór `xcodegen generate` (ios-app.yml en ios-testflight.yml); werkt ook op een Mac. Vereist curl en shasum.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p Resources

fetch() { # url, bestand, sha256
  local url="$1" file="Resources/$2" sha="$3"
  if [ -f "$file" ] && [ "$(shasum -a 256 "$file" | cut -d' ' -f1)" = "$sha" ]; then echo "$2: al aanwezig"; return; fi
  curl -fsSL -A "roei-coach-ci/1.0" -o "$file" "$url"
  local actual; actual="$(shasum -a 256 "$file" | cut -d' ' -f1)"
  if [ "$actual" != "$sha" ]; then echo "SHA-256 van $2 klopt niet: verwacht $sha, kreeg $actual" >&2; rm -f "$file"; exit 1; fi
  echo "$2: opgehaald en gecontroleerd"
}

fetch "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task" \
  pose_landmarker_full.task 5134a3aad27a58b93da0088d431f366da362b44e3ccfbe3462b3827a839011b1
fetch "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_heavy/float16/1/pose_landmarker_heavy.task" \
  pose_landmarker_heavy.task 64437af838a65d18e5ba7a0d39b465540069bc8aae8308de3e318aad31fcbc7b
