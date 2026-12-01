#!/bin/bash
# Maakt de UPLOAD-sleutel voor Google Play (Play App Signing bewaart de echte app-sleutel zelf). Draai dit zelf, eenmalig; de sleutel en
# wachtwoorden gaan NIET in git (android/signing/ en android/keystore.properties staan in .gitignore).
#
#   android/scripts/make-upload-key.sh
#
# Resultaat:
#   android/signing/upload-keystore.jks   de sleutel (MAAK EEN BACK-UP buiten deze map, bijv. in je wachtwoordkluis: raak je hem kwijt,
#                                         dan moet je via Play Console een nieuwe uploadsleutel laten resetten)
#   android/keystore.properties           paden en wachtwoorden voor de Gradle-build (ook gitignored)
# Daarna: cd android && docker compose --profile build run --rm app-release
set -euo pipefail
cd "$(dirname "$0")/.."
KS=signing/upload-keystore.jks
ALIAS=upload
[ -e "$KS" ] && { echo "$KS bestaat al; verwijder of verplaats hem eerst als je echt een nieuwe wilt maken." >&2; exit 1; }
[ -e keystore.properties ] && { echo "keystore.properties bestaat al; verwijder of verplaats het eerst." >&2; exit 1; }
mkdir -p signing

read -r -p "Naam (CN, bijv. je eigen naam of de vereniging): " CN
[ -n "$CN" ] || { echo "Naam is verplicht." >&2; exit 1; }
read -r -s -p "Kies een wachtwoord voor de keystore (min. 8 tekens): " PW; echo
read -r -s -p "Herhaal het wachtwoord: " PW2; echo
[ "$PW" = "$PW2" ] && [ "${#PW}" -ge 8 ] || { echo "Wachtwoorden verschillen of zijn korter dan 8 tekens." >&2; exit 1; }

# keytool uit de lokale JDK, of anders uit het Docker-buildimage (dezelfde JDK als de build)
run_keytool() {
  if command -v keytool >/dev/null 2>&1; then keytool "$@"
  else docker run --rm -v "$PWD":/w -w /w -u "$(id -u):$(id -g)" eclipse-temurin:21-jdk-noble keytool "$@"; fi
}
# een PKCS12-keystore gebruikt hetzelfde wachtwoord voor store en sleutel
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
echo "Klaar. Sleutel: android/$KS, instellingen: android/keystore.properties (beide niet in git)."
echo "BELANGRIJK: bewaar een back-up van het .jks-bestand en het wachtwoord op een veilige plek buiten de repo."
echo "Vingerafdruk (nodig bij een eventuele sleutelreset in Play Console):"
run_keytool -list -keystore "$KS" -storepass "$PW" -alias "$ALIAS" | tail -2
