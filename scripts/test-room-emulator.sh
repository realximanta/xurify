#!/usr/bin/env bash
set -euo pipefail
sdk="${ANDROID_HOME:?}"
export ANDROID_SDK_ROOT="$sdk"
export PATH="$sdk/platform-tools:$sdk/emulator:$sdk/cmdline-tools/latest/bin:$PATH"
export ANDROID_AVD_HOME="$RUNNER_TEMP/xurify-avd"
diagnostics="$RUNNER_TEMP/xurify-emulator-diagnostics"
mkdir -p "$ANDROID_AVD_HOME" "$diagnostics"
adb="$sdk/platform-tools/adb"
emulator="$sdk/emulator/emulator"
qemu="$sdk/emulator/qemu/linux-x86_64/qemu-system-x86_64"
pid=""
cleanup() {
    status=$?
    trap - EXIT
    set +e
    if [[ -x "$adb" ]]; then
        "$adb" devices -l | tee "$diagnostics/adb-devices.txt"
        timeout 10 "$adb" -s emulator-5554 shell getprop >"$diagnostics/android-properties.txt" 2>&1
        timeout 20 "$adb" -s emulator-5554 logcat -d -t 1500 >"$diagnostics/logcat.txt" 2>&1
        timeout 10 "$adb" -s emulator-5554 emu kill
    fi
    if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null; fi
    if [[ -f "$diagnostics/emulator.log" ]]; then tail -n 150 "$diagnostics/emulator.log"; fi
    exit "$status"
}
trap cleanup EXIT

# Ubuntu 24.04 hosted runners need this observed QEMU runtime dependency.
sudo apt-get update
sudo apt-get install -y --no-install-recommends libpulse0
ls -l /dev/kvm | tee "$diagnostics/kvm.txt"
sudo chmod a+rw /dev/kvm
sdkmanager --sdk_root="$sdk" 'platform-tools' 'emulator' 'system-images;android-35;google_apis;x86_64'
test -x "$qemu"
# QEMU loads SDK-bundled libraries via the emulator launcher. Include those
# directories in the diagnostic lookup without modifying the host linker config.
runtime_paths="$sdk/emulator/lib64:$sdk/emulator/lib64/qt/lib:$sdk/emulator/lib64/gles_swiftshader:$sdk/emulator/lib64/vulkan"
LD_LIBRARY_PATH="$runtime_paths${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}" ldd "$qemu" | tee "$diagnostics/qemu-ldd.txt"
if grep -q 'not found' "$diagnostics/qemu-ldd.txt"; then
    echo "::error::Unresolved QEMU shared libraries; see qemu-ldd.txt"
    exit 1
fi
"$emulator" -version 2>&1 | tee "$diagnostics/emulator-version.txt"
"$emulator" -accel-check 2>&1 | tee "$diagnostics/acceleration.txt"
"$adb" version
"$adb" kill-server
"$adb" start-server
printf 'no\n' | avdmanager create avd --force --name xurify-ci --package 'system-images;android-35;google_apis;x86_64' --device pixel_2
"$emulator" -list-avds
cat "$ANDROID_AVD_HOME/xurify-ci.avd/config.ini" | tee "$diagnostics/avd-config.txt"
"$emulator" -avd xurify-ci -port 5554 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot -accel on -verbose >"$diagnostics/emulator.log" 2>&1 &
pid=$!
export ANDROID_SERIAL=emulator-5554
deadline=$((SECONDS + 480))
while :; do
    if ! kill -0 "$pid" 2>/dev/null; then
        echo "::error::Emulator exited before Android booted"
        exit 1
    fi
    if [[ $(timeout 10 "$adb" -s "$ANDROID_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true) == 1 ]] &&
       timeout 10 "$adb" -s "$ANDROID_SERIAL" shell pm path android >/dev/null 2>&1; then break; fi
    if (( SECONDS >= deadline )); then
        echo "::error::Emulator did not boot within 480 seconds"
        exit 124
    fi
    sleep 5
done
"$adb" devices -l
test "$("$adb" get-state)" = device
test "$("$adb" shell getprop sys.boot_completed | tr -d '\r')" = 1
echo "Android boot completed; package manager and ADB ready."
"$adb" shell input keyevent 82
"$adb" shell settings put global window_animation_scale 0
"$adb" shell settings put global transition_animation_scale 0
"$adb" shell settings put global animator_duration_scale 0
# Keep the Gradle exit code, but inspect XML even when a test fails.
rm -rf app/build/outputs/androidTest-results/connected
set +e
./gradlew --no-daemon --no-build-cache :app:connectedDebugAndroidTest 2>&1 | tee "$diagnostics/instrumentation-gradle.log"
gradle_status=${PIPESTATUS[0]}
set -e
python3 scripts/verify-instrumentation.py | tee "$diagnostics/instrumentation-summary.txt"
if [[ "$gradle_status" == 0 ]]; then
    for name in albums-list album-detail; do
        "$adb" pull "/data/local/tmp/xurify-$name.png" "$diagnostics/$name.png"
        test -s "$diagnostics/$name.png"
    done
fi
exit "$gradle_status"
