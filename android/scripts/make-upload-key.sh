#!/bin/bash
# Creates the UPLOAD key for Google Play (Play App Signing keeps the real app key itself). Run this yourself, once; the key and
# passwords do NOT go into git (android/signing/ and android/keystore.properties are in .gitignore).
#
#   android/scripts/make-upload-key.sh
#
# Result:
#   android/signing/upload-keystore.jks   the key (MAKE A BACKUP outside this directory, e.g. in your password manager: if you lose it,
#                                         you have to have a new upload key reset via Play Console)
#   android/keystore.properties           paths and passwords for the Gradle build (also gitignored)
# Then: cd android && docker compose --profile build run --rm app-release
set -euo pipefail
cd "$(dirname "$0")/.."
KS=signing/upload-keystore.jks
ALIAS=upload
[ -e "$KS" ] && { echo "$KS already exists; remove or move it first if you really want to create a new one." >&2; exit 1; }
[ -e keystore.properties ] && { echo "keystore.properties already exists; remove or move it first." >&2; exit 1; }
mkdir -p signing

read -r -p "Name (CN, e.g. your own name or the club): " CN
[ -n "$CN" ] || { echo "Name is required." >&2; exit 1; }
read -r -s -p "Choose a password for the keystore (min. 8 characters): " PW; echo
read -r -s -p "Repeat the password: " PW2; echo
[ "$PW" = "$PW2" ] && [ "${#PW}" -ge 8 ] || { echo "Passwords differ or are shorter than 8 characters." >&2; exit 1; }

# keytool from the local JDK, or else from the Docker build image (same JDK as the build)
run_keytool() {
  if command -v keytool >/dev/null 2>&1; then keytool "$@"
  else docker run --rm -v "$PWD":/w -w /w -u "$(id -u):$(id -g)" eclipse-temurin:21-jdk-noble keytool "$@"; fi
}
# a PKCS12 keystore uses the same password for store and key
run_keytool -genkeypair -keystore "$KS" -storetype PKCS12 -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$PW" -keypass "$PW" -dname "CN=$CN"

umask 077
cat > keystore.properties <<PROPS
storeFile=$KS
storePassword=$PW
keyAlias=$ALIAS
keyPassword=$PW
PROPS
chmod 600 keystore.properties "$KS"
echo
echo "Done. Key: android/$KS, settings: android/keystore.properties (neither is in git)."
echo "IMPORTANT: keep a backup of the .jks file and the password in a safe place outside the repo."
echo "Fingerprint (needed for a possible key reset in Play Console):"
run_keytool -list -keystore "$KS" -storepass "$PW" -alias "$ALIAS" | tail -2
