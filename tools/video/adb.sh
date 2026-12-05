#!/bin/sh
# adb voor de video-opnames: Windows-adb vanuit WSL, vaste emulator (poort 5580); NOOIT een fysieke telefoon.
exec /mnt/c/Users/jos/AppData/Local/Android/Sdk/platform-tools/adb.exe -s "${ROEI_EMU:-emulator-5580}" "$@"
