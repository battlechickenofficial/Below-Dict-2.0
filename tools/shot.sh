#!/bin/bash
# usage: tools/shot.sh <name> [1=bottom display (default) | 0=top display]
export PATH="/d/AI_Slop/Below Dict 2.0/_tools/android-sdk/platform-tools:$PATH"
d="/d/AI_Slop/Below Dict 2.0/_tools/tmp/shots"; mkdir -p "$d"
if [ "${2:-1}" = "1" ]; then adb emu screenrecord screenshot 'D:\AI_Slop\bd2tmp\shots' --display 1 >/dev/null; else adb emu screenrecord screenshot 'D:\AI_Slop\bd2tmp\shots' >/dev/null; fi
sleep 1.5; f=$(ls -t "$d"/Screenshot_*.png | head -1); mv "$f" "$d/$1.png"; echo "$1.png"
