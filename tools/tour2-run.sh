#!/usr/bin/env bash
cd /mnt/ssd/michael/openbanners-app
SDK=/home/michael/.cache/machina-build-tools/android-sdk
ADB=$SDK/platform-tools/adb
if ! $ADB devices | grep -q "emulator-"; then tools/emu.sh start; fi
$ADB wait-for-device
cp app/build/outputs/apk/release/app-release.apk dist/openbanners-v0.2.apk
$ADB install -r dist/openbanners-v0.2.apk
$ADB shell pm grant org.openbanners.app android.permission.ACCESS_FINE_LOCATION
$ADB shell pm grant org.openbanners.app android.permission.ACCESS_COARSE_LOCATION
$ADB emu geo fix 4.8952 52.3702
$ADB shell dumpsys package org.openbanners.app | grep -E "versionName|versionCode" | head -2
tools/tour2.sh all
echo TOUR-DONE
