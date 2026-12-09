#!/usr/bin/env bash
# Screenshot tour of the main screens (phone size). Usage: tools/tour.sh phone|fold
cd /mnt/ssd/michael/openbanners-app
SDK=/home/michael/.cache/machina-build-tools/android-sdk
ADB=$SDK/platform-tools/adb
E=tools/emu.sh
tap() { $ADB shell input tap "$1" "$2"; }
swipe() { $ADB shell input swipe "$1" "$2" "$3" "$4" "${5:-400}"; }
log() { echo "$(date +%T) $*"; }

phone() {
  $ADB shell wm size reset; $ADB shell wm density reset
  $ADB shell am force-stop org.openbanners.app; $ADB shell am start -n org.openbanners.app/.MainActivity; sleep 8
  $E shot phone-explore; log explore
  swipe 540 1900 540 500 600; sleep 3; $E shot phone-explore-near; log near
  tap 320 2236; sleep 14; $E shot phone-map; log map
  swipe 540 2050 540 900 500; sleep 3; $E shot phone-map-sheet; log sheet
  swipe 540 900 540 2150 500; sleep 2
  tap 538 2236; sleep 3; $E tap_text "Search banners and places"; sleep 1
  $ADB shell input text "amsterdam"; $ADB shell input keyevent 66; sleep 8; $ADB shell input keyevent 4; sleep 1
  $E shot phone-search; log search
  $E tap_text "~Amsterdam" ; sleep 1
  swipe 540 1500 540 1200 300; sleep 1
  tap 540 1300; sleep 8; $E shot phone-detail; log detail
  swipe 540 1700 540 700 600; sleep 4; $E shot phone-detail-map; log detailmap
  $E tap_text "Open route map"; sleep 10; $E shot phone-route; log route
  $ADB shell input keyevent 4; sleep 3
  swipe 540 1900 540 300 500; sleep 1; swipe 540 1900 540 300 500; sleep 2
  $E tap_text "~[2/"; sleep 2; $E shot phone-detail-missions; log missions
  $ADB shell input keyevent 4; sleep 2
  tap 758 2236; sleep 3; $E shot phone-lists; log lists
  tap 978 2236; sleep 3; $E shot phone-you; log you
  $ADB shell cmd uimode night no; sleep 3; tap 98 2236; sleep 4; $E shot phone-explore-light; log light
  tap 320 2236; sleep 12; $E shot phone-map-light; log maplight
  $ADB shell cmd uimode night yes; sleep 2
  $ADB shell pm set-app-links-user-selection --user 0 --package org.openbanners.app true openbanners.org
  $ADB shell am start -a android.intent.action.VIEW -d "https://openbanners.org/banner/amsterdam-1600s-3e92"; sleep 9; $E shot phone-deeplink; log deeplink
}

detail2() {
  $ADB shell am force-stop org.openbanners.app
  $ADB shell am start -a android.intent.action.VIEW -d "https://openbanners.org/banner/amsterdam-1600s-3e92"; sleep 9
  swipe 540 1700 540 700 500; sleep 2
  $E tap_text "Open route map"; sleep 10; $E shot phone-route; log route
  $E tap_text "1"; sleep 2; $E shot phone-route-mission; log routemission
  $ADB shell input keyevent 4; sleep 3
  swipe 540 1900 540 300 500; sleep 1; swipe 540 1900 540 300 500; sleep 2
  $E tap_text "~waypoints"; sleep 3; $E shot phone-mission-expanded; log expanded
}

signin() {
  $ADB shell am force-stop org.openbanners.app; $ADB shell am start -n org.openbanners.app/.MainActivity; sleep 6
  tap 978 2236; sleep 3; $E shot phone-you; log you
  $E tap_text "Sign in with Bannergress"; sleep 12; $E shot phone-signin-customtab; log signin
  $ADB shell input keyevent 4; sleep 2
}

fold() {
  $ADB shell wm size 1968x2184; $ADB shell wm density 356; sleep 3
  $ADB shell am force-stop org.openbanners.app; $ADB shell am start -n org.openbanners.app/.MainActivity; sleep 8
  $E shot fold-explore; log fold-explore
  swipe 700 1800 700 700 600; sleep 3
  $E tap_text "~missions"; sleep 9; $E shot fold-explore-detail; log fold-detail
  $E tap_text Map; sleep 14; $E shot fold-map; log fold-map
  $E tap_text Search; sleep 4; $E shot fold-search; log fold-search
  $ADB shell wm size reset; $ADB shell wm density reset
}
"$@"
