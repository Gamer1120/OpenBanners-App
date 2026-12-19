#!/usr/bin/env bash
# measure-zoom.sh CX CY : restart the app on the Map tab, zoom with real pinches and double-taps, print frame stats.
# GAP=seconds between gestures (default 1.5; 0.2 = several zooms in quick succession). With the app's map
# instrumentation (MapPerf, log tag ObMapPerf) it also prints the map's own main-thread work during the gestures.
cd "$(dirname "$0")/.."
ADB=/home/michael/.cache/machina-build-tools/android-sdk/platform-tools/adb
CX=$1; CY=$2; GAP=${GAP:-1.5}
# CX CY are physical pixels (pinch.sh sends raw touch events); input tap wants the (possibly overridden) display size.
read PW PH OW OH < <($ADB shell wm size | tr -d '\r' | awk -F'[ x]' '/Physical/{pw=$3;ph=$4} /Override/{ow=$3;oh=$4} END{if(!ow){ow=pw;oh=ph}; print pw,ph,ow,oh}')
TX=$((CX * OW / PW)); TY=$((CY * OH / PH))
$ADB shell setprop log.tag.ObMapPerf DEBUG
$ADB shell am force-stop org.openbanners.app
$ADB shell monkey -p org.openbanners.app -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 7
# MAPTAP="x y": tap the Map tab there (uiautomator can't dump while something on screen animates)
if [ -n "$MAPTAP" ]; then $ADB shell input tap $MAPTAP; else tools/emu.sh tap_text Map >/dev/null; fi; sleep 8
# SELECT="x y": tap a banner dot first, so its route is on the map too
if [ -n "$SELECT" ]; then $ADB shell input tap $SELECT; sleep 8; $ADB exec-out screencap -p > dist/screens/measure-selected.png; fi
$ADB shell dumpsys gfxinfo org.openbanners.app reset >/dev/null
PID=$($ADB shell pidof org.openbanners.app | tr -d '\r')
cpu() { $ADB shell cat /proc/$PID/task/$PID/stat | tr -d '\r' | awk '{print $14+$15}'; }
perf() { $ADB logcat -d -s ObMapPerf:D | grep 'frames=' | tail -1; }
P0=$(perf)
C0=$(cpu); $ADB logcat -c
for c in 1 2 3; do
  tools/pinch.sh in $CX $CY; sleep $GAP
  tools/pinch.sh out $CX $CY; sleep $GAP
done
for c in 1 2; do
  $ADB shell "input tap $TX $TY; input tap $TX $TY"; sleep $GAP
  tools/pinch.sh out $CX $CY; sleep $GAP
done
C1=$(cpu)
sleep 2; P1=$(perf)
python3 - "$P0" "$P1" <<'EOF'
import re,sys
kv=lambda s: {k:int(v) for k,v in re.findall(r'(\w+)=(\d+)', s)}
a,b=kv(sys.argv[1]),kv(sys.argv[2])
if b:
    d={k:b[k]-a.get(k,0) for k in b if not k.startswith('max')}
    f=max(d.get('frames',0),1)
    print('map work during gestures: '+' '.join(f'{k}={v}' for k,v in d.items())+f" | draw ms/frame={d['drawMs']/f:.2f} | max draw ms={b['maxDrawMs']} max zoom-step ms={b['maxZoomMs']} (whole run)")
else:
    print('no ObMapPerf lines (build without MapPerf?)')
EOF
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
