#!/bin/bash
# Live-replay-controle op de emulator (of een eigen testtoestel; NIET op de telefoon van de coach): speelt J06 en J07 als camerabron af langs de
# live-pijplijn (debug_live_replay, alleen debug-builds) en controleert dat het auto-voetenbord na ~2-3 halen is gezaaid ("seedCheck" in
# export/<naam>-live.json) en dat het aantal halen overeenkomt met de galerij-uitkomst (J06 11, J07 9).
# Gebruik: ADB="/pad/naar/adb.exe -s emulator-5554" android/scripts/live-replay-check.sh
# De clips staan als /sdcard/Android/data/nl.roeicoach/files/J06.mp4 en J07.mp4 (zie README, Android-sectie).
ADB=${ADB:?zet ADB, bijv. ADB="adb -s emulator-5554"}
DIR=/sdcard/Android/data/nl.roeicoach/files
fail=0
check() { # clip roi verwachte-halen
  $ADB shell am force-stop nl.roeicoach; sleep 3; $ADB logcat -c
  $ADB shell am start -n nl.roeicoach/.MainActivity --es debug_live_replay $DIR/$1.mp4 --es debug_roi $2 --es debug_live_mode parity --es debug_live_name chk-$1 >/dev/null
  for i in $(seq 1 200); do sleep 3; $ADB logcat -d -s RoeiCoach:I | tr -d '\r' | grep -q LIVE_REPLAY_DONE && break; done
  line=$($ADB logcat -d -s RoeiCoach:I | tr -d '\r' | grep LIVE_REPLAY_CHECK | tail -1)
  done_line=$($ADB logcat -d -s RoeiCoach:I | tr -d '\r' | grep LIVE_REPLAY_DONE | tail -1)
  echo "$1: $line"; echo "$1: $done_line"
  echo "$line" | grep -q "seedPass=true" || { echo "FAALT: $1 zaait het bootpunt niet op tijd"; fail=1; }
  echo "$done_line" | grep -q "strokes=$3 " || { echo "FAALT: $1 verwacht $3 halen"; fail=1; }
}
check J06 0.555,0.31,0.15,0.2 11
check J07 0.57,0.46,0.13,0.2 9
exit $fail
