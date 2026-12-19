#!/usr/bin/env bash
# measure-zoom.sh CX CY : restart the app on the Map tab, zoom with real pinches and double-taps, print frame stats.
cd "$(dirname "$0")/.."
ADB=/home/michael/.cache/machina-build-tools/android-sdk/platform-tools/adb
CX=$1; CY=$2
$ADB shell am force-stop org.openbanners.app
$ADB shell monkey -p org.openbanners.app -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 7
tools/emu.sh tap_text Map >/dev/null; sleep 8
# SELECT="x y": tap a banner dot first, so its route is on the map too
if [ -n "$SELECT" ]; then $ADB shell input tap $SELECT; sleep 8; $ADB exec-out screencap -p > dist/screens/measure-selected.png; fi
$ADB shell dumpsys gfxinfo org.openbanners.app reset >/dev/null
PID=$($ADB shell pidof org.openbanners.app | tr -d '\r')
cpu() { $ADB shell cat /proc/$PID/task/$PID/stat | tr -d '\r' | awk '{print $14+$15}'; }
C0=$(cpu); $ADB logcat -c
for c in 1 2 3; do
  tools/pinch.sh in $CX $CY; sleep 1.5
  tools/pinch.sh out $CX $CY; sleep 1.5
done
for c in 1 2; do
  $ADB shell "input tap $CX $CY; input tap $CX $CY"; sleep 1.5
  tools/pinch.sh out $CX $CY; sleep 1.5
done
C1=$(cpu)
echo "main thread CPU during gestures: $(( (C1 - C0) * 10 )) ms; GCs: $($ADB logcat -d --pid=$PID | grep -c ' GC freed'); skipped-frame warnings: $($ADB logcat -d --pid=$PID | grep -c 'Skipped .* frames')"
$ADB shell dumpsys gfxinfo org.openbanners.app framestats > /tmp/obapp-framestats.txt
grep -E 'Total frames|Janky frames:|percentile' /tmp/obapp-framestats.txt | grep -v gpu
python3 - <<'EOF'
import statistics as st
rows=[]; hdr=None
for l in open('/tmp/obapp-framestats.txt'):
    l=l.strip().rstrip(',')
    if l.startswith('Flags,'): hdr=l.split(','); continue
    if hdr and l and l[0].isdigit() and l.count(',')>10:
        v=dict(zip(hdr,map(int,l.split(','))))
        if v['Flags']==0: rows.append(v)
ui=[(r['SyncQueued']-r['HandleInputStart'])/1e6 for r in rows]
tot=[(r['FrameCompleted']-r['IntendedVsync'])/1e6 for r in rows]
if ui:
    ui.sort()
    print(f"framestats frames={len(rows)} UI-thread ms: median={st.median(ui):.1f} p90={ui[int(len(ui)*.9)]:.1f} max={ui[-1]:.1f}; frames with UI>16ms: {sum(u>16 for u in ui)}")
EOF
