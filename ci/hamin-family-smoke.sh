#!/usr/bin/env bash
# Only on a disposable GitHub-hosted Linux runner. No personal accounts or imported profiles.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" = true && "${SIGNING_KIND:-}" = test ]]
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"

image='system-images;android-36;google_apis;x86_64'
serial='emulator-5554'
app='com.hamin.vpn'
component="$app/com.v2ray.ang.ui.mobile.main.MainActivity"
report_dir="${QA_REPORT_DIR:-$RUNNER_TEMP/qa-reports}"
raw_dir="$RUNNER_TEMP/qa-raw"
android_user_home="$RUNNER_TEMP/android-user-home"
avd_home="$android_user_home/avd"
boot_timeout="${QA_BOOT_TIMEOUT_SECONDS:-900}"
steps_completed=0
booted=0
emu_pid=''

mkdir -p "$report_dir" "$raw_dir"
: > "$report_dir/qa-summary.txt"

log() {
  echo "[$(date -u +%H:%M:%S)] $*" | tee -a "$report_dir/qa-summary.txt"
}

sanitize() {
  sed -E \
    -e 's#((vmess|vless|trojan|ss|ssr|hysteria2?|tuic)://)[^[:space:]]+#\1[REDACTED]#g' \
    -e 's#(https?://)[^[:space:]]+#\1[REDACTED]#g' \
    -e 's/([A-Za-z0-9_.-]*(TOKEN|SECRET|PASSWORD|PASSWD|PRIVATE_KEY|API_KEY)[A-Za-z0-9_.-]*[=:])[^[:space:]]+/\1[REDACTED]/Ig' \
    "$@"
}

collect_environment() {
  {
    echo "utc=$(date -u +%FT%TZ)"
    echo "runner_os=${RUNNER_OS:-unknown}"
    echo "runner_image=${ImageVersion:-unknown}"
    echo "kernel=$(uname -r)"
    echo "cpus=$(nproc 2>/dev/null || echo unknown)"
    echo "--- memory (MB) ---"
    free -m 2>&1 || true
    echo "--- disk ---"
    df -h / "$RUNNER_TEMP" "$ANDROID_HOME" 2>&1 || df -h / 2>&1 || true
    echo "--- /dev/kvm ---"
    ls -l /dev/kvm 2>&1 || true
    echo "--- adb ---"
    adb version 2>&1 || true
    echo "--- emulator ---"
    emulator -version 2>&1 | head -5 || true
    echo "--- processes by memory ---"
    ps -eo pid,ppid,stat,etime,rss,comm --sort=-rss 2>/dev/null | head -20 || true
  } > "$report_dir/environment.txt"
}

collect_reports() {
  local status=$?
  trap - EXIT
  set +e
  collect_environment
  if [[ -f "$raw_dir/emulator.log" ]]; then
    tail -n 200 "$raw_dir/emulator.log" | sanitize > "$report_dir/emulator-tail.log"
    sanitize "$raw_dir/emulator.log" > "$report_dir/emulator.log"
  fi
  if [[ -f "$raw_dir/avdmanager.log" ]]; then
    sanitize "$raw_dir/avdmanager.log" > "$report_dir/avdmanager.log"
  fi
  if [[ "$booted" = 1 ]]; then
    timeout 30 adb -s "$serial" logcat -b crash -d 2>/dev/null | sanitize > "$report_dir/crashes.txt"
    timeout 30 adb -s "$serial" logcat -b events -d 2>/dev/null | grep -E 'am_anr|am_crash|am_proc_died' | sanitize > "$report_dir/app-events.txt"
    timeout 30 adb -s "$serial" shell dumpsys activity lastanr 2>/dev/null | sanitize > "$report_dir/lastanr.txt"
    timeout 30 adb -s "$serial" shell pm path "$app" 2>/dev/null > "$report_dir/package-path.txt"
    timeout 30 adb -s "$serial" shell pidof "$app" 2>/dev/null > "$report_dir/final-pid.txt"
  fi
  timeout 20 adb devices -l 2>/dev/null > "$report_dir/adb-devices.txt"
  {
    echo "steps_completed=$steps_completed"
    echo "exit_status=$status"
  } >> "$report_dir/qa-summary.txt"
  if [[ -n "$emu_pid" ]]; then
    kill "$emu_pid" 2>/dev/null
    wait "$emu_pid" 2>/dev/null
  fi
  exit "$status"
}
trap collect_reports EXIT

log "Preflight: Android 16 (API 36) x86_64 emulator smoke test"
test -c /dev/kvm
if [[ ! -w /dev/kvm ]]; then sudo chown "$(id -u)" /dev/kvm; fi
test -r /dev/kvm && test -w /dev/kvm

log "Installing emulator and system image $image"
if ! sdkmanager --install emulator "$image" >"$raw_dir/sdkmanager.log" 2>&1; then
  tail -n 80 "$raw_dir/sdkmanager.log" | sanitize | tee -a "$report_dir/qa-summary.txt" || true
  log "FAIL: sdkmanager could not install the emulator or system image"
  exit 1
fi
log "SDK packages ready"

log "Checking hardware acceleration (KVM)"
emulator -accel-check 2>&1 | sanitize | tee "$report_dir/accel-check.txt"
log "Acceleration check passed"

export ANDROID_USER_HOME="$android_user_home"
export ANDROID_AVD_HOME="$avd_home"
mkdir -p "$ANDROID_AVD_HOME"
log "ANDROID_USER_HOME=$ANDROID_USER_HOME ANDROID_AVD_HOME=$ANDROID_AVD_HOME"

set +e
printf 'no\n' | avdmanager create avd -n haminQA -k "$image" --force >"$raw_dir/avdmanager.log" 2>&1
avd_rc=${PIPESTATUS[1]}
set -e
if (( avd_rc != 0 )); then
  tail -n 80 "$raw_dir/avdmanager.log" | sanitize | tee -a "$report_dir/qa-summary.txt" || true
  log "FAIL: avdmanager could not create the test AVD"
  exit 1
fi
if [[ ! -f "$ANDROID_AVD_HOME/haminQA.ini" ]]; then
  found=$(find "$HOME" "$ANDROID_HOME" "$RUNNER_TEMP" -name 'haminQA.ini' -type f 2>/dev/null | head -1 || true)
  if [[ -n "$found" ]]; then
    ANDROID_AVD_HOME="$(dirname "$found")"
    export ANDROID_AVD_HOME
  fi
fi
if [[ ! -f "$ANDROID_AVD_HOME/haminQA.ini" ]]; then
  log "FAIL: haminQA.ini was not created in $ANDROID_AVD_HOME"
  { timeout 30 avdmanager list avd 2>&1 || true; ls -la "$ANDROID_AVD_HOME" "$HOME/.android/avd" 2>&1 || true; } | sanitize | tee -a "$report_dir/qa-summary.txt" || true
  exit 1
fi
log "AVD haminQA created at $ANDROID_AVD_HOME/haminQA.ini"

export ANDROID_SERIAL="$serial"
adb start-server >/dev/null 2>&1 || true

log "Starting emulator (cold boot, KVM required, software GPU, ANDROID_AVD_HOME=$ANDROID_AVD_HOME)"
emulator -avd haminQA \
  -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect \
  -accel on \
  -memory 3072 \
  -cores 2 \
  -no-metrics \
  -port 5554 >"$raw_dir/emulator.log" 2>&1 &
emu_pid=$!

boot_start=$SECONDS
deadline=$((boot_start + boot_timeout))
last_state=''
log "Waiting up to ${boot_timeout}s for boot_completed=1"
while (( SECONDS < deadline )); do
  if ! kill -0 "$emu_pid" 2>/dev/null; then
    wait "$emu_pid" || true
    log "FAIL: emulator process exited before boot"
    tail -n 100 "$raw_dir/emulator.log" | sanitize | tee -a "$report_dir/qa-summary.txt" || true
    exit 1
  fi
  state=$(timeout 15 adb -s "$serial" get-state 2>/dev/null || true)
  if [[ "$state" == device ]]; then
    boot=$(timeout 15 adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
    if [[ "$boot" == 1 ]]; then
      booted=1
      break
    fi
  fi
  if [[ "$state" != "$last_state" ]]; then
    log "adb state=${state:-none}"
    last_state="$state"
  fi
  sleep 5
done

if [[ "$booted" != 1 ]]; then
  log "FAIL: Android did not finish booting within ${boot_timeout}s"
  log "adb devices:"
  timeout 15 adb devices -l 2>&1 | sanitize | tee -a "$report_dir/qa-summary.txt" || true
  log "emulator log tail:"
  tail -n 100 "$raw_dir/emulator.log" | sanitize | tee -a "$report_dir/qa-summary.txt" || true
  exit 1
fi
log "Boot completed in $((SECONDS - boot_start))s"

timeout 30 adb -s "$serial" shell input keyevent 82 || true
timeout 30 adb -s "$serial" shell wm dismiss-keyguard || true

api=$(timeout 20 adb -s "$serial" shell getprop ro.build.version.sdk | tr -d '\r')
release=$(timeout 20 adb -s "$serial" shell getprop ro.build.version.release | tr -d '\r')
log "Booted Android release=$release API=$api"
if [[ "$api" != 36 ]]; then
  log "FAIL: expected API 36, got API $api"
  exit 1
fi
if ! timeout 60 adb -s "$serial" shell 'until pm path android >/dev/null 2>&1; do sleep 2; done'; then
  log "FAIL: package manager did not become ready"
  exit 1
fi

shopt -s nullglob
apks=("$RUNNER_TEMP"/out/HAMIN-VPN_[0-9]*_x86_64-TEST.apk)
shopt -u nullglob
if [[ ${#apks[@]} -ne 1 || ! -s ${apks[0]} ]]; then
  log "FAIL: expected one x86_64 TEST APK in $RUNNER_TEMP/out"
  ls -l "$RUNNER_TEMP/out" 2>&1 | sanitize | tee -a "$report_dir/qa-summary.txt" || true
  exit 1
fi

run_step() {
  local name="$1"
  shift
  log "START: $name"
  if "$@"; then
    steps_completed=$((steps_completed + 1))
    log "PASS: $name"
  else
    log "FAIL: $name"
    exit 1
  fi
}

check_process_alive() {
  timeout 15 adb -s "$serial" shell pidof "$app" >/dev/null 2>&1
}

check_foreground() {
  timeout 20 adb -s "$serial" shell dumpsys activity activities 2>/dev/null \
    | grep -Eq "(topResumedActivity|mResumedActivity).*com[.]hamin[.]vpn/"
}

launch() {
  if ! timeout 60 adb -s "$serial" shell am start -W -n "$component" >"$raw_dir/am-start.log" 2>&1; then
    cat "$raw_dir/am-start.log"
    return 1
  fi
  if ! grep -q 'Status: ok' "$raw_dir/am-start.log"; then
    cat "$raw_dir/am-start.log"
    return 1
  fi
  for _ in $(seq 1 20); do
    if check_process_alive && check_foreground; then
      return 0
    fi
    sleep 1
  done
  echo "app did not reach foreground"
  timeout 20 adb -s "$serial" shell dumpsys activity activities 2>/dev/null \
    | grep -E 'ResumedActivity|topResumedActivity' || true
  return 1
}

install_apk() {
  # Grant runtime permissions (notification, camera, local network) at install time so the first-launch permission dialog does not cover the app.
  if ! timeout 240 adb -s "$serial" install -r -t -g "${apks[0]}" >"$raw_dir/install.log" 2>&1; then
    cat "$raw_dir/install.log"
    return 1
  fi
  timeout 20 adb -s "$serial" shell pm path "$app" | grep -q "package:"
}

background_check() {
  timeout 20 adb -s "$serial" shell input keyevent KEYCODE_HOME
  sleep 3
  check_process_alive
}

screen_off_check() {
  timeout 20 adb -s "$serial" shell input keyevent KEYCODE_SLEEP
  sleep 10
  check_process_alive || return 1
  timeout 20 adb -s "$serial" shell input keyevent KEYCODE_WAKEUP
  timeout 20 adb -s "$serial" shell wm dismiss-keyguard
  sleep 2
}

force_stop_restart() {
  timeout 30 adb -s "$serial" shell am force-stop "$app"
  sleep 2
  if check_process_alive; then
    echo "app process is still alive after force-stop"
    return 1
  fi
  launch
}

network_change_check() {
  timeout 20 adb -s "$serial" shell svc wifi disable
  sleep 8
  check_process_alive || return 1
  timeout 20 adb -s "$serial" shell svc wifi enable
  sleep 10
  check_process_alive || return 1
  check_foreground
}

crash_anr_check() {
  timeout 30 adb -s "$serial" logcat -b crash -d >"$raw_dir/crashes.txt" || return 1
  if grep -Fq 'Process: com.hamin.vpn' "$raw_dir/crashes.txt"; then
    echo "app crash found in logcat crash buffer"
    return 1
  fi
  timeout 30 adb -s "$serial" logcat -b events -d >"$raw_dir/events.txt" || return 1
  if grep -Eq 'am_anr.*com[.]hamin[.]vpn|am_crash.*com[.]hamin[.]vpn' "$raw_dir/events.txt"; then
    echo "app ANR or crash event found in logcat events buffer"
    return 1
  fi
  timeout 30 adb -s "$serial" shell dumpsys activity lastanr >"$raw_dir/lastanr.txt" || return 1
  if grep -Fq 'com.hamin.vpn' "$raw_dir/lastanr.txt"; then
    echo "last ANR belongs to the app"
    return 1
  fi
}

run_step "install TEST x86_64 APK" install_apk
timeout 30 adb -s "$serial" logcat -b all -c
run_step "cold launch" launch
run_step "background and process alive" background_check
run_step "return from background" launch
run_step "screen off, process alive, wake" screen_off_check
run_step "resume after screen off" launch
run_step "force-stop and cold restart" force_stop_restart
run_step "Wi-Fi disable/enable network change" network_change_check
run_step "crash and ANR check" crash_anr_check
run_step "final process alive" check_process_alive

log "PASS: API 36 x86_64 smoke test completed: install, cold launch, background, screen off, resume, force-stop restart, Wi-Fi change, no crash/ANR. No tunnel was exercised."
