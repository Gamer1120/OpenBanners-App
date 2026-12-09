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
tools/tour2.sh all
echo TOUR-DONE
