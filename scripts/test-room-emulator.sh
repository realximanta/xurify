#!/usr/bin/env bash
set -euo pipefail
sdk="${ANDROID_HOME:?}"
export ANDROID_SDK_ROOT="$sdk"
export PATH="$sdk/platform-tools:$sdk/emulator:$sdk/cmdline-tools/latest/bin:$PATH"
export ANDROID_AVD_HOME="$RUNNER_TEMP/xurify-avd"
mkdir -p "$ANDROID_AVD_HOME"
ls -l /dev/kvm
sudo chmod a+rw /dev/kvm
sdkmanager --sdk_root="$sdk" 'platform-tools' 'emulator' 'system-images;android-35;google_apis;x86_64'
adb="$sdk/platform-tools/adb"
emulator="$sdk/emulator/emulator"
"$emulator" -version
"$emulator" -accel-check
"$adb" version
"$adb" kill-server
"$adb" start-server
printf 'no\n' | avdmanager create avd --force --name xurify-ci --package 'system-images;android-35;google_apis;x86_64' --device pixel_2
"$emulator" -list-avds
cat "$ANDROID_AVD_HOME/xurify-ci.avd/config.ini"
log="$RUNNER_TEMP/xurify-emulator.log"
"$emulator" -avd xurify-ci -port 5554 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot -accel on -verbose >"$log" 2>&1 &
pid=$!
cleanup() {
    status=$?
    trap - EXIT
    "$adb" devices -l || true
    tail -n 150 "$log" || true
    "$adb" -s emulator-5554 emu kill || true
    kill "$pid" 2>/dev/null || true
    exit "$status"
}
trap cleanup EXIT
export ANDROID_SERIAL=emulator-5554
deadline=$((SECONDS + 480))
while :; do
    if ! kill -0 "$pid" 2>/dev/null; then
        echo "::error::Emulator exited before Android booted"
        exit 1
    fi
    if [[ $("$adb" -s "$ANDROID_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true) == 1 ]]; then break; fi
    if (( SECONDS >= deadline )); then
        echo "::error::Emulator did not boot within 480 seconds"
        exit 124
    fi
    sleep 5
done
"$adb" shell input keyevent 82
./gradlew --no-daemon :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.xurify.music.drive.LibraryPersistenceTest
# Require evidence of an actual passing test; no-device and empty runs are not accepted.
python3 - <<'PY'
import pathlib, xml.etree.ElementTree as ET
reports = pathlib.Path("app/build/outputs/androidTest-results/connected").rglob("TEST-*.xml")
cases = [case for report in reports for case in ET.parse(report).getroot().iter("testcase")
         if "LibraryPersistenceTest" in case.attrib.get("classname", "")]
assert cases and all(not any(c.find(tag) is not None for tag in ("failure", "error", "skipped")) for c in cases), "Migration instrumentation did not pass"
print("Verified migration test cases:", len(cases))
PY
