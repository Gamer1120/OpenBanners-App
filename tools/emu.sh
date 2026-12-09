#!/usr/bin/env bash
# Helpers for screenshotting the app in the local headless emulator (AVD ob36, read-only so the AVD isn't changed).
SDK=/home/michael/.cache/machina-build-tools/android-sdk
ADB=$SDK/platform-tools/adb
OUT=/mnt/ssd/michael/openbanners-app/dist/screens
PKG=org.openbanners.app

start() {
  nohup $SDK/emulator/emulator -avd ob36 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect \
    -read-only -no-snapshot -memory 2048 > /tmp/obapp-emu.log 2>&1 &
  $ADB wait-for-device
  until [ "$($ADB shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do sleep 3; done
  echo booted
}
shot() { $ADB exec-out screencap -p > "$OUT/$1.png"; echo "$OUT/$1.png"; }
# tap the centre of the first node whose text or content-desc matches $1 (prefix ~ for "contains")
tap_text() {
  $ADB shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  $ADB shell cat /sdcard/ui.xml > /tmp/obapp-ui.xml
  python3 - "$1" "$ADB" <<'EOF'
import re,sys,subprocess
t=sys.argv[1]; adb=sys.argv[2]; x=open('/tmp/obapp-ui.xml',encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*>', x):
    n=m.group(0)
    tx=re.search(r' text="([^"]*)"',n).group(1); cd=re.search(r'content-desc="([^"]*)"',n).group(1)
    if t in (tx, cd) or (t.startswith('~') and (t[1:] in tx or t[1:] in cd)):
        b=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n).group(1))))
        cx=(b[0]+b[2])//2; cy=(b[1]+b[3])//2
        subprocess.run([adb,'shell','input','tap',str(cx),str(cy)]); print('tapped',t,cx,cy); sys.exit(0)
print('not found',t); sys.exit(1)
EOF
}
"$@"
