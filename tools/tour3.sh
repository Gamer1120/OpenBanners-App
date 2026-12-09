#!/usr/bin/env bash
# v0.2 screenshot tour that waits for each screen's content (the 1.5 GB emulator is slow). Usage: tools/tour3.sh phone|fold|crashcheck
cd /mnt/ssd/michael/openbanners-app
SDK=/home/michael/.cache/machina-build-tools/android-sdk
ADB=$SDK/platform-tools/adb
OUT=dist/screens
PKG=org.openbanners.app
BANNER=amsterdam-1600s-3e92
PPBANNER=konijn-ed86
log() { echo "$(date +%T) $*"; }
# waitfor TEXT [seconds]: until a node's text/content-desc contains TEXT
waitfor() {
  local end=$(( $(date +%s) + ${2:-40} ))
  while [ "$(date +%s)" -lt "$end" ]; do
    $ADB shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    if $ADB shell cat /sdcard/ui.xml 2>/dev/null | grep -qF -- "$1"; then sleep 2; return 0; fi
    sleep 2
  done
  log "TIMEOUT waiting for: $1"; return 1
}
shot() { $ADB exec-out screencap -p > "$OUT/$1.png"; log "shot $1"; }
link() { $ADB shell am start -W -a android.intent.action.VIEW -d "$1" $PKG >/dev/null 2>&1; }
restart() { $ADB shell am force-stop $PKG; $ADB shell am start -W -n $PKG/.MainActivity >/dev/null 2>&1; }
page() { link "$1"; waitfor "$2" "${4:-40}"; shot "$3"; }

phone() {
  $ADB shell settings put global hide_error_dialogs 1
  $ADB shell wm size reset; $ADB shell wm density reset; $ADB shell cmd uimode night yes; sleep 2
  restart; waitfor "Countries" 60; shot v2-phone-explore
  page "https://openbanners.org/browse/netherlands-2585" "Newest first" v2-phone-place
  page "https://openbanners.org/map" "banners" v2-phone-map; sleep 6; shot v2-phone-map
  page "https://openbanners.org/search/amsterdam" "Amsterdam 1600s" v2-phone-search
  page "https://openbanners.org/agent/Gamer1120" "Gamer1120" v2-phone-agent
  page "https://openbanners.org/banner/$BANNER" "Last checked" v2-phone-detail
  page "https://openbanners.org/banner/$PPBANNER" "issions" v2-phone-detail-2
  page "https://openbanners.org/banner/$BANNER/walk" "18" v2-phone-walk
  page "https://openbanners.org/bannerguiderwithoutlocation/$BANNER" "NEXT" v2-phone-guider
  page "https://openbanners.org/planner" "Mission Day planner" v2-phone-planner
  page "https://openbanners.org/rerouter" "Reroute" v2-phone-rerouter
  page "https://openbanners.org/lists/together" "Place for Banner Together" v2-phone-together
  page "https://openbanners.org/lists/together/netherlands-2585" "New peer room" v2-phone-together-place
  page "https://openbanners.org/lists" "Bannergress" v2-phone-lists
  page "https://openbanners.org/translate" "Translation editor" v2-phone-translate
  page "https://openbanners.org/privacy" "Privacy" v2-phone-privacy
  restart; waitfor "Countries" 60; tools/emu.sh tap_text "You"; waitfor "Settings"; shot v2-phone-you
  tools/emu.sh tap_text "Settings"; waitfor "Appearance"; shot v2-phone-settings
  # Dutch, then back to automatic
  tools/emu.sh tap_text "~Automatic (phone"; sleep 3; tools/emu.sh tap_text "Nederlands"; sleep 3
  page "https://openbanners.org/banner/$BANNER" "Laatst" v2-phone-nl-detail
  page "https://openbanners.org/" "Landen" v2-phone-nl-explore
  page "https://openbanners.org/lists/together" "Banner Together" v2-phone-nl-together
  restart; waitfor "Landen" 60; tools/emu.sh tap_text "Jij"; waitfor "Instellingen"; tools/emu.sh tap_text "Instellingen"; sleep 6
  tools/emu.sh tap_text "Nederlands"; sleep 3; tools/emu.sh tap_text "~Automatisch"; sleep 3
  $ADB shell cmd uimode night no; restart; waitfor "Countries" 60; shot v2-phone-light; $ADB shell cmd uimode night yes
}

fold() {
  $ADB shell wm size 1968x2184; $ADB shell wm density 356; sleep 3
  restart; waitfor "Countries" 60; shot v2-fold-explore
  page "https://openbanners.org/browse/netherlands-2585" "Newest first" v2-fold-place
  tools/emu.sh tap_text "~ missions"; sleep 12; shot v2-fold-place-detail
  page "https://openbanners.org/map" "banners" v2-fold-map; sleep 6; shot v2-fold-map
  page "https://openbanners.org/banner/$PPBANNER" "issions" v2-fold-detail
  page "https://openbanners.org/planner" "Mission Day planner" v2-fold-planner
  page "https://openbanners.org/rerouter" "Reroute" v2-fold-rerouter
  page "https://openbanners.org/lists/together/netherlands-2585" "New peer room" v2-fold-together
  $ADB shell wm size reset; $ADB shell wm density reset
}
crashcheck() { $ADB logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: (Process|java|Caused)|ANR in org.openbanners" | head -30; }
"$@"
