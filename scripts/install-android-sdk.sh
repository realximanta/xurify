#!/usr/bin/env bash
set -euo pipefail

# Shared by both workflows. Do not depend on the runner image's PATH.
sdk="${XURIFY_ANDROID_SDK_ROOT:-${RUNNER_TEMP:?Set RUNNER_TEMP or XURIFY_ANDROID_SDK_ROOT}/xurify-android-sdk}"
manager="$sdk/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$manager" ]]; then
    tmp="$(mktemp -d)"
    trap 'rm -r -- "$tmp"' EXIT
    archive="$tmp/android-cli.zip"
    curl --fail --silent --show-error --retry 3 --location \
        https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip -o "$archive"
    printf '%s  %s\n' 7ec965280a073311c339e571cd5de778b9975026cfcbe79f2b1cdcb1e15317ee "$archive" | sha256sum --check
    unzip -q "$archive" -d "$tmp"
    mkdir -p "$sdk/cmdline-tools"
    mv "$tmp/cmdline-tools" "$sdk/cmdline-tools/latest"
fi
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
if [[ "${CI:-}" == "true" ]]; then
    # sdkmanager closes stdin after acceptance; preserve its exit status, not yes's SIGPIPE.
    set +o pipefail
    yes | "$manager" --sdk_root="$sdk" --licenses >/dev/null
    set -o pipefail
fi
"$manager" --version
"$manager" --sdk_root="$sdk" 'platforms;android-36' 'build-tools;35.0.0'
if [[ -n "${GITHUB_ENV:-}" ]]; then
    printf 'ANDROID_HOME=%s\nANDROID_SDK_ROOT=%s\n' "$sdk" "$sdk" >>"$GITHUB_ENV"
    printf '%s\n' "$sdk/cmdline-tools/latest/bin" "$sdk/build-tools/35.0.0" >>"${GITHUB_PATH:?}"
fi
