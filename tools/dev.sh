#!/bin/bash
# Build the debug APK, install it on the emulator and relaunch on the bottom display.
cd "/d/AI_Slop/Below Dict 2.0"
export JAVA_HOME="/d/AI_Slop/Below Dict 2.0/_tools/jdk-17.0.21.1+2" ANDROID_HOME="/d/AI_Slop/Below Dict 2.0/_tools/android-sdk"
export ANDROID_USER_HOME="/d/AI_Slop/Below Dict 2.0/_tools/android-user-home" GRADLE_USER_HOME="/d/AI_Slop/Below Dict 2.0/_tools/gradle-home"
export TEMP="D:\AI_Slop\Below Dict 2.0\_tools\tmp" TMP="D:\AI_Slop\Below Dict 2.0\_tools\tmp"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
./gradlew.bat assembleDebug -Pemulator --no-daemon --console=plain -q 2>&1 | grep -E "^e: |error|FAILED|What went wrong" | head -40
[ ${PIPESTATUS[0]} -ne 0 ] && { echo BUILD FAILED; exit 1; }
adb install -r app/build/outputs/apk/debug/app-debug.apk | tail -1
adb shell am force-stop com.belowdict.app
adb shell am start --display 2 -n com.belowdict.app/.MainActivity >/dev/null
sleep 6; echo launched
