#!/usr/bin/env bash
# Network gate (phase 9e): the app must make no outbound connection and no DNS lookup. Runs three scenarios in the booted simulator (full video analysis, the live
# camera on the debug video, the demo ergometer), and watches the whole time (1) the open internet sockets of the RoeiCoach process (lsof, twice a second) and
# (2) all DNS queries on the machine (tcpdump). Fails if the process ever had an internet socket, or if a name that never comes from the CI machine itself
# (Google or MediaPipe hosts) was resolved. With `-nonetblock YES` (the app then does not block) the same check must fail: that is the self-test of the gate.
# Usage: network-gate.sh <simulator udid> <output dir> [extra launch arguments for every scenario...]
set -uo pipefail
UDID="$1"; OUT="$2"; shift 2
EXTRA=("$@") # macOS bash 3.2: an empty array needs the ${EXTRA[@]+...} form under `set -u`
mkdir -p "$OUT"
: > "$OUT/sockets.txt"; : > "$OUT/dns.txt"

sudo tcpdump -i any -nn -l 'udp port 53 or tcp port 53' > "$OUT/dns.txt" 2>/dev/null &
TCPDUMP=$!
( while true; do lsof -nP -i 2>/dev/null | awk '/RoeiCoach/' >> "$OUT/sockets.txt"; sleep 0.5; done ) &
SAMPLER=$!
disown "$SAMPLER" 2>/dev/null || true # no job-control message when it is stopped
cleanup() { kill "$SAMPLER" 2>/dev/null || true; sudo kill "$TCPDUMP" 2>/dev/null || true; }
trap cleanup EXIT

scenario() { # name, marker (regex), max seconds, launch arguments...
  local name="$1" marker="$2" max="$3"; shift 3
  xcrun simctl terminate "$UDID" nl.roeicoach >/dev/null 2>&1 || true
  sleep 2
  xcrun simctl launch --console "$UDID" nl.roeicoach "$@" ${EXTRA[@]+"${EXTRA[@]}"} > "$OUT/app-$name.log" 2>&1 &
  for i in $(seq 1 "$max"); do
    grep -qE "$marker" "$OUT/app-$name.log" && break
    grep -qE "Uncaught Kotlin exception|Fatal error|ANALYSE_FAILED|LIVE_FAILED" "$OUT/app-$name.log" && { echo "scenario $name failed:"; cat "$OUT/app-$name.log"; return 1; }
    sleep 1
  done
  grep -qE "$marker" "$OUT/app-$name.log" || { echo "scenario $name: marker '$marker' not seen"; cat "$OUT/app-$name.log"; return 1; }
  sleep 40 # time for a periodic flush of a logger
  echo "scenario $name done; NETWORK_BLOCK lines: $(grep -c 'NETWORK_BLOCK' "$OUT/app-$name.log"), blocked requests: $(grep -c 'NETWORK_BLOCKED' "$OUT/app-$name.log")"
}

rc=0
scenario analyse "DEMO_SEEK want_ms=1500" 420 -screen analyse -analysevideo analyse-test -demoseek 1.5 || rc=1
scenario live "LIVE_SESSIONS" 420 -screen live -livecamera debug -livegps debug -livevideo analyse-live -livedebug YES -liveholdms 6000 || rc=1
scenario erg "DEMO_READY" 300 -screen erg -demo YES -ergdemo YES || rc=1
xcrun simctl terminate "$UDID" nl.roeicoach >/dev/null 2>&1 || true
cleanup
trap - EXIT

echo "== internet sockets of the RoeiCoach process (unique lines):"
sort -u "$OUT/sockets.txt" | head -n 20
echo "== DNS names asked on this machine (unique):"
awk '{for(i=1;i<=NF;i++) if($i=="A?"||$i=="AAAA?"||$i=="HTTPS?") print $(i+1)}' "$OUT/dns.txt" | sort | uniq -c | sort -rn | head -n 40

bad=0
if [ -s "$OUT/sockets.txt" ]; then echo "NETWORK_GATE_FAIL: the app process had an internet socket"; bad=1; fi
# `dns.google` is the DNS-over-HTTPS bootstrap of macOS itself (not the app): ignore that one name
NAMES="$(awk '{for(i=1;i<=NF;i++) if($i=="A?"||$i=="AAAA?"||$i=="HTTPS?") print $(i+1)}' "$OUT/dns.txt" | grep -viE '^dns\.google\.?$' || true)"
if echo "$NAMES" | grep -qiE "google|gstatic|mediapipe"; then echo "NETWORK_GATE_FAIL: a Google or MediaPipe name was resolved"; bad=1; fi
[ "$rc" -eq 0 ] || { echo "NETWORK_GATE_FAIL: a scenario did not run to its end"; bad=1; }
if [ "$bad" -eq 0 ]; then echo "NETWORK_GATE_OK: no connection and no DNS lookup by the app"; fi
exit "$bad"
