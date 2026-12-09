#!/usr/bin/env bash
cd /mnt/ssd/michael/openbanners-app
cp app/build/outputs/apk/release/app-release.apk dist/openbanners-v0.1.apk
ADB=/home/michael/.cache/machina-build-tools/android-sdk/platform-tools/adb
$ADB install -r dist/openbanners-v0.1.apk
$ADB shell pm grant org.openbanners.app android.permission.ACCESS_FINE_LOCATION
$ADB shell pm grant org.openbanners.app android.permission.ACCESS_COARSE_LOCATION
$ADB emu geo fix 4.8952 52.3702
"$@"
