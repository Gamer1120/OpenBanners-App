#!/usr/bin/env bash
# v0.2 screenshot + crash tour in the headless emulator. Usage: tools/tour2.sh phone|detail|tools|lang|fold|all
cd /mnt/ssd/michael/openbanners-app
SDK=/home/michael/.cache/machina-build-tools/android-sdk
ADB=$SDK/platform-tools/adb
E=tools/emu.sh
PKG=org.openbanners.app
BANNER=amsterdam-1600s-3e92
PPBANNER=konijn-ed86
tap() { $ADB shell input tap "$1" "$2"; }
swipe() { $ADB shell input swipe "$1" "$2" "$3" "$4" "${5:-400}"; }
log() { echo "$(date +%T) $*"; }
back() { $ADB shell input keyevent 4; sleep 2; }
restart() { $ADB shell am force-stop $PKG; $ADB shell am start -n $PKG/.MainActivity >/dev/null; sleep 8; }
link() { $ADB shell am start -a android.intent.action.VIEW -d "$1" $PKG >/dev/null; sleep ${2:-9}; }
crashcheck() { $ADB logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: (Process|java|Caused)" | head -20; }

phone() {
  $ADB shell wm size reset; $ADB shell wm density reset; $ADB shell cmd uimode night yes; sleep 2
  $ADB shell pm set-app-links-user-selection --user 0 --package $PKG true openbanners.org
  restart
  $E shot v2-phone-explore; log explore
  swipe 540 1900 540 700 600; sleep 3; $E shot v2-phone-explore-near; log near
  $E tap_text "~Filters" && sleep 2 && $E shot v2-phone-filters && back
  link "https://openbanners.org/browse/netherlands-2585" 10; $E shot v2-phone-place; log place
  $E tap_text "Wall" && sleep 3 && $E shot v2-phone-place-compact; $E tap_text "List" ; sleep 1
  $E tap_text "~Newest first" && sleep 2 && $E shot v2-phone-sort && back
  link "https://openbanners.org/map" 14; $E shot v2-phone-map; log map
  $E tap_text "Map layers" && sleep 2 && $E shot v2-phone-map-layers && $E tap_text "Satellite" && sleep 8 && $E shot v2-phone-map-satellite
  $E tap_text "Map layers" && sleep 1 && $E tap_text "Automatic"; sleep 2
  $E tap_text "~Map filters" && sleep 2 && $E shot v2-phone-map-filters && back
  link "https://openbanners.org/search/amsterdam" 10; $E shot v2-phone-search; log search
  link "https://openbanners.org/agent/Gamer1120" 10; $E shot v2-phone-agent; log agent
}

detail() {
  link "https://openbanners.org/banner/$BANNER" 10; $E shot v2-phone-detail; log detail
  swipe 540 1700 540 900 500; sleep 2; $E shot v2-phone-detail-stats
  $E tap_text "Enlarge banner artwork" && sleep 6 && $E shot v2-phone-art && $E tap_text "Show mission numbers" && sleep 2 && $E shot v2-phone-art-numbers && back
  link "https://openbanners.org/banner/$PPBANNER" 10
  for i in 1 2 3; do swipe 540 1900 540 700 500; sleep 1; done; sleep 2; $E shot v2-phone-passphrases; log pp
  $E tap_text "~waypoint" && sleep 2 && $E tap_text "~Show answer" && sleep 2 && $E shot v2-phone-pp-answers
  link "https://openbanners.org/banner/$BANNER/walk" 10; $E shot v2-phone-walk; log walk
  link "https://openbanners.org/bannerguiderwithoutlocation/$BANNER" 12; $E shot v2-phone-guider; log guider
  link "https://openbanners.org/banner/$BANNER?markDone=1" 9; $E shot v2-phone-markdone-signedout; log markdone
}

tools() {
  link "https://openbanners.org/planner" 12; $E shot v2-phone-planner; log planner
  restart; $E tap_text "You"; sleep 3; $E shot v2-phone-you; log you
  swipe 540 1800 540 600 500; sleep 2; $E shot v2-phone-you-2
  link "https://openbanners.org/translate" 10; $E shot v2-phone-translate; log translate
  link "https://openbanners.org/privacy" 6; $E shot v2-phone-privacy
  restart; $E tap_text "You"; sleep 2; $E tap_text "Settings"; sleep 3; $E shot v2-phone-settings; log settings
  swipe 540 1800 540 600 500; sleep 2; $E shot v2-phone-settings-2
  $E tap_text "Join on Telegram" ; sleep 4; $E shot v2-phone-telegram; back
  link "https://openbanners.org/rerouter" 10; $E shot v2-phone-rerouter; log rerouter
  swipe 540 1800 540 700 500; sleep 2; $E shot v2-phone-rerouter-2
  link "https://openbanners.org/lists/together" 10; $E shot v2-phone-together; log together
  link "https://openbanners.org/lists/together/netherlands-2585" 12; $E shot v2-phone-together-place; log together-place
  restart; $E tap_text "Lists"; sleep 3; $E shot v2-phone-lists; log lists
}

lang() {
  restart; $E tap_text "You"; sleep 2; $E tap_text "Settings"; sleep 3
  $E tap_text "~Automatic (phone" ; sleep 2; $E tap_text "Nederlands"; sleep 3; back
  $E tap_text "Banners"; sleep 4; $E shot v2-phone-nl-explore; log nl
  link "https://openbanners.org/banner/$BANNER" 9; $E shot v2-phone-nl-detail
  link "https://openbanners.org/map" 12; $E shot v2-phone-nl-map
  restart; $E tap_text "Jij" || $E tap_text "You"; sleep 2; $E tap_text "Instellingen"; sleep 3
  $E tap_text "Nederlands"; sleep 2; $E tap_text "~Automatisch" || $E tap_text "~Automatic"; sleep 2
  $ADB shell cmd uimode night no; sleep 2; restart; $E shot v2-phone-light; $ADB shell cmd uimode night yes
}

fold() {
  $ADB shell wm size 1968x2184; $ADB shell wm density 356; sleep 3
  restart
  $E shot v2-fold-explore; log fold-explore
  link "https://openbanners.org/browse/netherlands-2585" 10; $E tap_text "~ missions" ; sleep 9; $E shot v2-fold-place-detail; log fold-place
  link "https://openbanners.org/map" 14; $E shot v2-fold-map
  link "https://openbanners.org/planner" 10; $E shot v2-fold-planner
  link "https://openbanners.org/banner/$PPBANNER" 10; $E shot v2-fold-detail
  link "https://openbanners.org/rerouter" 10; $E shot v2-fold-rerouter
  link "https://openbanners.org/lists/together" 10; $E shot v2-fold-together
  $ADB shell wm size reset; $ADB shell wm density reset
}

all() { $ADB logcat -c; phone; detail; tools; lang; fold; echo CRASHES:; crashcheck; }
"$@"
