#!/usr/bin/env bash
# The MediaPipe pose models for the iOS app (not in git): `pose_landmarker_full.task` (live and finding persons) and `pose_landmarker_heavy.task` (analysis of recorded video),
# chosen via `PoseModel` in :core. Same files and SHA-256 as the Android download tasks (`fetchPoseModelFull` / `fetchPoseModelHeavy` in android/app/build.gradle.kts) and
# lab/scripts/fetch-models.mjs; Apache 2.0. They go in iosApp/Resources/ (not in git, see .gitignore), where project.yml picks them up as app resources.
# Runs in CI before `xcodegen generate` (ios-app.yml and ios-testflight.yml); also works on a Mac. Requires curl and shasum.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p Resources

fetch() { # url, file, sha256
  local url="$1" file="Resources/$2" sha="$3"
  if [ -f "$file" ] && [ "$(shasum -a 256 "$file" | cut -d' ' -f1)" = "$sha" ]; then echo "$2: already present"; return; fi
  curl -fsSL -A "roei-coach-ci/1.0" -o "$file" "$url"
  local actual; actual="$(shasum -a 256 "$file" | cut -d' ' -f1)"
  if [ "$actual" != "$sha" ]; then echo "SHA-256 of $2 does not match: expected $sha, got $actual" >&2; rm -f "$file"; exit 1; fi
  echo "$2: fetched and verified"
}

fetch "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task" \
  pose_landmarker_full.task 5134a3aad27a58b93da0088d431f366da362b44e3ccfbe3462b3827a839011b1
fetch "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_heavy/float16/1/pose_landmarker_heavy.task" \
  pose_landmarker_heavy.task 64437af838a65d18e5ba7a0d39b465540069bc8aae8308de3e318aad31fcbc7b
