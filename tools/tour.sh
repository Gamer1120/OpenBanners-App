#!/usr/bin/env bash
# Screenshot tour of the main screens in the headless emulator. Usage: tools/tour.sh phone|detail|fold|all
cd /mnt/ssd/michael/openbanners-app
SDK=/home/michael/.cache/machina-build-tools/android-sdk
ADB=$SDK/platform-tools/adb
E=tools/emu.sh
BANNER=amsterdam-1600s-3e92
tap() { $ADB shell input tap "$1" "$2"; }
swipe() { $ADB shell input swipe "$1" "$2" "$3" "$4" "${5:-400}"; }
log() { echo "$(date +%T) $*"; }
restart() { $ADB shell am force-stop org.openbanners.app; $ADB shell am start -n org.openbanners.app/.MainActivity; sleep 8; }

phone() {
  $ADB shell wm size reset; $ADB shell wm density reset; $ADB shell cmd uimode night yes; sleep 2
  restart
  $E shot phone-explore; log explore
  swipe 540 1900 540 700 600; sleep 3; $E shot phone-explore-near; log near
  tap 320 2236; sleep 14; $E shot phone-map; log map
  swipe 540 2050 540 900 500; sleep 3; $E shot phone-map-sheet; log sheet
  swipe 540 900 540 2150 500; sleep 2
  tap 538 2236; sleep 3; $E tap_text "Search banners and places"; sleep 1
  $ADB shell input text "amsterdam"; $ADB shell input keyevent 66; sleep 8; $ADB shell input keyevent 4; sleep 1
  $E shot phone-search; log search
  $E tap_text "Amsterdam, Netherlands"; sleep 8; $E shot phone-place; log place
  tap 758 2236; sleep 3; $E shot phone-lists; log lists
  tap 978 2236; sleep 3; $E shot phone-you; log you
  $ADB shell cmd uimode night no; sleep 3; tap 98 2236; sleep 4; $E shot phone-explore-light; log light
  tap 320 2236; sleep 12; $E shot phone-map-light; log maplight
  $ADB shell cmd uimode night yes; sleep 2
}

detail() {
  $ADB shell pm set-app-links-user-selection --user 0 --package org.openbanners.app true openbanners.org
  $ADB shell am force-stop org.openbanners.app
  # Deep link, the way a shared openbanners.org link opens
  $ADB shell am start -a android.intent.action.VIEW -d "https://openbanners.org/banner/$BANNER"; sleep 9
  $E shot phone-detail; log detail
  swipe 540 1700 540 700 500; sleep 3; $E shot phone-detail-map; log detailmap
  $E tap_text "Open route map"; sleep 10; $E shot phone-route; log route
  $ADB shell input keyevent 4; sleep 3
  swipe 540 1900 540 300 500; sleep 1; swipe 540 1900 540 300 500; sleep 2
  $E tap_text "~waypoints"; sleep 3; $E shot phone-mission-expanded; log expanded
}

fold() {
  $ADB shell wm size 1968x2184; $ADB shell wm density 356; sleep 3
  restart
  $E shot fold-explore; log fold-explore
  $E tap_text "~310 m away"; sleep 9; $E shot fold-explore-detail; log fold-detail
  $E tap_text Map; sleep 14; $E shot fold-map; log fold-map
  $E tap_text Search; sleep 3; $E tap_text "amsterdam"; sleep 8
  $E tap_text "~18 missions"; sleep 9; $E shot fold-search-detail; log fold-search
  $ADB shell wm size reset; $ADB shell wm density reset
}

all() { phone; detail; fold; }
"$@"
