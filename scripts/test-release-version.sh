#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/release-version.sh"
[[ "$(version_code v1.0.0)" == 10000 ]]
[[ "$(version_code v1.2.3)" == 10203 ]]
[[ "$(version_code v209999.99.99)" == 2099999999 ]]
for tag in 1.0.0 v0.9.9 v01.0.0 v1.00.0 v1.0.00 v1.100.0 v1.0.100 v210000.0.0 v1.0.0-rc.1 v1.0.0+build 'v1.0.0;false'; do
    if version_code "$tag"; then exit 1; fi
done
verify_release_version v1.2.0 $'legacy\nv1.1.99\nv1.0.0'
if verify_release_version v1.2.0 v1.2.1 || verify_release_version v1.2.0 v1.2.0; then exit 1; fi
printf '%s\n' 'Release version tests passed.'
