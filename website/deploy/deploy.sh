#!/bin/sh
# Rolt de statische site uit naar de VPS met release-mappen en een `current`-symlink.
#
#   sh deploy/deploy.sh                 DROOGLOOP (standaard): bouwt lokaal het archief en TOONT wat er zou gebeuren.
#   sh deploy/deploy.sh --execute       Voert uit (scp + ssh). Vereist DEPLOY_HOST en --yes.
#   sh deploy/deploy.sh --rollback      Droogloop van terugdraaien naar de vorige release.
#   sh deploy/deploy.sh --rollback --execute --yes
#
# De droogloop maakt geen verbinding met een server, gebruikt geen SSH en raakt geen DNS aan.
# Uitvoeren mag pas na de go-ahead van de coach (zie DEPLOY.md).
set -eu

HERE="$(cd "$(dirname "$0")/.." && pwd)"
DEPLOY_HOST="${DEPLOY_HOST:-}"          # bv. deploy@<vps-adres>; niet in de repo
BASE="${DEPLOY_BASE:-/var/www/roei-coach}"
KEEP="${KEEP_RELEASES:-5}"
EXECUTE=0; YES=0; ROLLBACK=0
for a in "$@"; do
  case "$a" in
    --execute) EXECUTE=1 ;;
    --yes) YES=1 ;;
    --rollback) ROLLBACK=1 ;;
    -h|--help) sed -n 2,12p "$0"; exit 0 ;;
    *) echo "Onbekende optie: $a" >&2; exit 2 ;;
  esac
done

if [ "$EXECUTE" = 1 ]; then
  [ -n "$DEPLOY_HOST" ] || { echo "Zet DEPLOY_HOST (bv. DEPLOY_HOST=deploy@vps)." >&2; exit 2; }
  [ "$YES" = 1 ] || { echo "Uitvoeren vereist ook --yes." >&2; exit 2; }
  MODE="UITVOEREN"
else
  MODE="DROOGLOOP (er wordt niets verstuurd)"
  DEPLOY_HOST="${DEPLOY_HOST:-<deploy-host>}"
fi
echo "== roei-coach deploy: $MODE =="

run() { # toont altijd, voert alleen uit bij --execute
  echo "+ $*"
  [ "$EXECUTE" = 1 ] && "$@" || true
}
remote() { # één opdracht op de VPS
  echo "+ ssh $DEPLOY_HOST $1"
  [ "$EXECUTE" = 1 ] && ssh "$DEPLOY_HOST" "$1" || true
}

if [ "$ROLLBACK" = 1 ]; then
  echo "Terugdraaien: current wijst weer naar de vorige release. Nginx-config wordt niet aangeraakt."
  PREV_CMD="set -eu; cd $BASE/releases; cur=\$(basename \"\$(readlink -f $BASE/current)\"); prev=\$(ls -1 | sort | grep -B1 -x \"\$cur\" | head -n1); [ -n \"\$prev\" ] && [ \"\$prev\" != \"\$cur\" ] || { echo 'geen vorige release' >&2; exit 1; }; ln -sfn $BASE/releases/\$prev $BASE/current.new && mv -T $BASE/current.new $BASE/current && echo \"current -> \$prev\""
  remote "$PREV_CMD"
  echo "Klaar. Controleer https://roei-coach.nl/ (zie DEPLOY.md, sectie Controle)."
  exit 0
fi

# 1. Bouwen in Docker (reproduceerbaar) naar website/.output/public
echo "-- 1. Bouwen"
if [ "$EXECUTE" = 1 ] || [ -n "${BUILD_IN_DRYRUN:-}" ]; then
  (cd "$HERE" && docker compose --profile build run --rm --build build)
else
  echo "+ (cd website && docker compose --profile build run --rm --build build)   # overgeslagen in droogloop; zet BUILD_IN_DRYRUN=1 om wel te bouwen"
fi
OUT="$HERE/.output/public"
REL="$(date -u +%Y%m%dT%H%MZ)"
ARCH="${TMPDIR:-/tmp}/roei-coach-release-$REL.tar.gz"
if [ -d "$OUT" ]; then
  echo "-- 2. Archief"
  (cd "$OUT" && tar --owner=0 --group=0 -czf "$ARCH" .)
  SUM="$(sha256sum "$ARCH" | cut -d' ' -f1)"
  echo "archief: $ARCH  sha256: $SUM  bestanden: $(cd "$OUT" && find . -type f | wc -l)"
else
  echo "-- 2. Archief: $OUT bestaat niet (nog niet gebouwd); in uitvoeren wordt dit eerst gebouwd."
  SUM="<sha256>"
fi

# 3. Release-map op de VPS: klaarzetten, controleren, atomair omzetten
echo "-- 3. Uitrollen naar $DEPLOY_HOST:$BASE/releases/$REL"
run scp "$ARCH" "$DEPLOY_HOST:/tmp/roei-coach-release.tar.gz"
remote "set -eu; echo '$SUM  /tmp/roei-coach-release.tar.gz' | sha256sum -c -"
remote "set -eu; mkdir -p $BASE/releases/$REL && tar -xzf /tmp/roei-coach-release.tar.gz -C $BASE/releases/$REL && chown -R root:www-data $BASE/releases/$REL && find $BASE/releases/$REL -type d -exec chmod 0755 {} + && find $BASE/releases/$REL -type f -exec chmod 0644 {} +"
remote "set -eu; test -f $BASE/releases/$REL/index.html && ln -sfn $BASE/releases/$REL $BASE/current.new && mv -T $BASE/current.new $BASE/current && rm -f /tmp/roei-coach-release.tar.gz"
remote "set -eu; cd $BASE/releases && ls -1 | sort | head -n -$KEEP | xargs -r rm -rf --"
echo "-- Klaar. Controleer de site (DEPLOY.md, sectie Controle). Terugdraaien: sh deploy/deploy.sh --rollback --execute --yes"
