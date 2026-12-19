#!/usr/bin/env bash
# pinch.sh in|out CX CY [frames] : two-finger pinch on the emulator (virtio_input_multi_touch_1), real multi-touch.
ADB=/home/michael/.cache/machina-build-tools/android-sdk/platform-tools/adb
DIR=$1; CX=$2; CY=$3; N=${4:-24}
DEV=$($ADB shell getevent -p 2>/dev/null | tr -d '\r' | awk '/add device/{d=$4} /virtio_input_multi_touch_1/{print d; exit}')
read W H < <($ADB shell wm size | tr -d '\r' | awk -F'[ x]' '/Physical/{print $3, $4}')
sx() { echo $(( $1 * 32767 / W )); }; sy() { echo $(( $1 * 32767 / H )); }
s="E=$DEV; e(){ sendevent \$E \$1 \$2 \$3; };"
for i in $(seq 0 $N); do
  if [ "$DIR" = out ]; then d=$(( 450 - i * 380 / N )); else d=$(( 70 + i * 380 / N )); fi
  ya=$(sy $((CY - d))); yb=$(sy $((CY + d))); x=$(sx $CX)
  if [ $i = 0 ]; then
    s+="e 3 47 0; e 3 57 101; e 3 53 $x; e 3 54 $ya; e 3 58 512; e 3 48 10; e 3 47 1; e 3 57 102; e 3 53 $x; e 3 54 $yb; e 3 58 512; e 3 48 10; e 0 0 0;"
  else
    s+="e 3 47 0; e 3 54 $ya; e 3 47 1; e 3 54 $yb; e 0 0 0;"
  fi
done
s+="e 3 47 0; e 3 57 4294967295; e 3 47 1; e 3 57 4294967295; e 0 0 0;"
$ADB shell "$s"
