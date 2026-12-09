#!/usr/bin/env bash
# Final v0.2 check: one headless emulator, install v0.1 then v0.2 as an update, screenshot tour, crash check, emulator off.
cd /mnt/ssd/michael/openbanners-app
SDK=/home/michael/.cache/machina-build-tools/android-sdk
ADB=$SDK/platform-tools/adb
avail=$(free -m | awk '/Mem:/{print $7}')
echo "available before emulator: $avail MB"
[ "$avail" -ge 3000 ] || { echo "NOT ENOUGH MEMORY"; exit 3; }
( while true; do echo "$(date +%T) $(free -m | awk '/Mem:/{print $7}')" >> /tmp/obapp-mem.log; sleep 5; done ) &
MON=$!
trap 'kill $MON 2>/dev/null; $ADB emu kill >/dev/null 2>&1; sleep 5; pkill -f "qemu-system.*ob36" ; true' EXIT
# Watchdog: stop the emulator if the laptop drops below 2000 MB available (qemu grows to ~6 GB RSS).
( while sleep 3; do pgrep -f 'qemu-system.*ob36' >/dev/null || continue; [ "$(free -m | awk '/Mem:/{print $7}')" -lt 2000 ] && { echo "watchdog: low memory, stopping emulator"; $ADB emu kill; sleep 8; pkill -9 -f 'qemu-system.*ob36'; exit 0; }; done ) &
WD=$!
trap 'kill $MON $WD 2>/dev/null; $ADB emu kill >/dev/null 2>&1; sleep 5; pkill -f "qemu-system.*ob36" ; true' EXIT
timeout 300 tools/emu.sh start || { echo "BOOT FAILED"; exit 4; }
$ADB uninstall org.openbanners.app >/dev/null 2>&1
echo "install v0.1:"; $ADB install dist/openbanners-v0.1.apk
$ADB shell dumpsys package org.openbanners.app | grep -E "versionName|versionCode" | head -2
echo "update to v0.2:"; $ADB install -r dist/openbanners-v0.2.apk
$ADB shell dumpsys package org.openbanners.app | grep -E "versionName|versionCode|lastUpdateTime|firstInstallTime" | head -4
$ADB shell pm grant org.openbanners.app android.permission.ACCESS_FINE_LOCATION
$ADB shell pm grant org.openbanners.app android.permission.ACCESS_COARSE_LOCATION
$ADB emu geo fix 4.8952 52.3702
$ADB shell pm get-app-links org.openbanners.app | head -8
# tools/tour3.sh waits for each screen's content (tour2.sh's fixed sleeps are too short on this slow emulator).
$ADB shell settings put global hide_error_dialogs 1
$ADB logcat -c
tools/tour3.sh phone
tools/tour3.sh fold
echo CRASHES2:; $ADB logcat -d -b crash | grep -A15 "Process: org.openbanners.app" | head -80; echo "app crash count: $($ADB logcat -d -b crash | grep -c "Process: org.openbanners.app")"; echo "ANRs: $($ADB logcat -d | grep -c "ANR in org.openbanners")"; echo "all crash-buffer processes:"; $ADB logcat -d -b crash | grep "Process:" | sort | uniq -c
echo TOUR2-DONE
