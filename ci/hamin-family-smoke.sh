#!/usr/bin/env bash
# Only on a disposable GitHub-hosted Linux runner. No personal accounts or imported profiles.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" = true && "${SIGNING_KIND:-}" = test ]]
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
image='system-images;android-36;google_apis;x86_64'
test -c /dev/kvm
if [[ ! -w /dev/kvm ]]; then sudo chown "$(id -u)" /dev/kvm; fi
sdkmanager --install emulator "$image"
echo no | avdmanager create avd -n haminQA -k "$image" --force
emulator -avd haminQA -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader -port 5554 >"$RUNNER_TEMP/emulator.log" 2>&1 &
pid=$!
export ANDROID_SERIAL=emulator-5554
trap 'kill "$pid" 2>/dev/null || true' EXIT
timeout 300 bash -c 'until [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]]; do sleep 3; done'
adb shell input keyevent 82
app=com.hamin.vpn
apks=("$RUNNER_TEMP"/out/HAMIN-VPN_[0-9]*_x86_64-TEST.apk)
[[ ${#apks[@]} = 1 && -s ${apks[0]} ]]
adb install "${apks[0]}"
adb logcat -c
launch() {
  adb shell am start -W -n "$app/com.v2ray.ang.ui.mobile.main.MainActivity" | grep 'Status: ok'
  sleep 6
  adb shell pidof "$app" >/dev/null
  adb shell dumpsys activity activities | grep -E "(topResumedActivity|mResumedActivity).*com[.]hamin[.]vpn/" >/dev/null
}
launch
adb shell input keyevent KEYCODE_HOME
adb shell input keyevent KEYCODE_SLEEP
sleep 10
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
launch
adb shell am force-stop "$app"
launch
adb shell svc wifi disable
sleep 8
adb shell svc wifi enable
sleep 10
adb shell pidof "$app" >/dev/null
adb logcat -b crash -d >"$RUNNER_TEMP/crashes.txt"
if grep -F 'Process: com.hamin.vpn' "$RUNNER_TEMP/crashes.txt"; then exit 1; fi
echo "API 36 x86_64 smoke passed: install, launch, sleep, resume, restart, Wi-Fi toggle. No tunnel exercised."
