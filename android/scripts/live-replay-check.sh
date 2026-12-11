#!/bin/bash
# Live replay check on the emulator (or your own test device; NOT on the coach's phone): plays J06 and J07 as the camera source through the
# live pipeline (debug_live_replay, debug builds only) and checks that the auto foot stretcher is seeded after ~2-3 strokes ("seedCheck" in
# export/<name>-live.json) and that the stroke count matches the gallery result (J06 11, J07 9).
# Usage: ADB="/path/to/adb.exe -s emulator-5554" android/scripts/live-replay-check.sh
# The clips live at /sdcard/Android/data/nl.roeicoach/files/J06.mp4 and J07.mp4 (see README, Android section).
ADB=${ADB:?set ADB, e.g. ADB="adb -s emulator-5554"}
DIR=/sdcard/Android/data/nl.roeicoach/files
fail=0
check() { # clip roi expected-strokes
  $ADB shell am force-stop nl.roeicoach; sleep 3; $ADB logcat -c
  $ADB shell am start -n nl.roeicoach/.MainActivity --es debug_live_replay $DIR/$1.mp4 --es debug_roi $2 --es debug_live_mode parity --es debug_live_name chk-$1 >/dev/null
  for i in $(seq 1 200); do sleep 3; $ADB logcat -d -s RoeiCoach:I | tr -d '\r' | grep -q LIVE_REPLAY_DONE && break; done
  line=$($ADB logcat -d -s RoeiCoach:I | tr -d '\r' | grep LIVE_REPLAY_CHECK | tail -1)
  done_line=$($ADB logcat -d -s RoeiCoach:I | tr -d '\r' | grep LIVE_REPLAY_DONE | tail -1)
  echo "$1: $line"; echo "$1: $done_line"
  echo "$line" | grep -q "seedPass=true" || { echo "FAIL: $1 does not seed the boat reference in time"; fail=1; }
  echo "$done_line" | grep -q "strokes=$3 " || { echo "FAIL: $1 expects $3 strokes"; fail=1; }
}
check J06 0.555,0.31,0.15,0.2 11
check J07 0.57,0.46,0.13,0.2 9
exit $fail
