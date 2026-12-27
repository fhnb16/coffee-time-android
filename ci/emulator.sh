#!/usr/bin/env bash
set -euo pipefail
mkdir -p logs
sudo chmod 666 /dev/kvm
sdkmanager "cmdline-tools;23.0"
export PATH="$ANDROID_HOME/cmdline-tools/23.0/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
image="system-images;android-$API;default;x86_64"
sdkmanager "emulator" "platform-tools" "$image"
echo no | avdmanager create avd --force --name coffee --package "$image"
emulator -avd coffee -no-window -no-audio -no-snapshot -no-boot-anim \
  -gpu swiftshader_indirect -camera-back none -memory 2048 >logs/emulator.log 2>&1 &
pid=$!
trap 'adb logcat -d >logs/logcat.txt || true; kill "$pid" || true' EXIT
timeout 240 adb wait-for-device
timeout 300 bash -c 'until adb shell getprop sys.boot_completed | grep -q 1; do sleep 2; done'
adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r -t -g apks/debug/app-debug.apk
adb install -r -t -g apks/androidTest/debug/app-debug-androidTest.apk
if [[ "$API" != 27 ]]; then
  adb shell appops set ru.fhnb.coffeetime.debug SCHEDULE_EXACT_ALARM allow
fi
adb shell am instrument -w -r -e emulator true ru.fhnb.coffeetime.debug.test/androidx.test.runner.AndroidJUnitRunner |
  tee logs/instrumentation.txt
grep -Eq 'OK \([1-9][0-9]* tests?\)' logs/instrumentation.txt
