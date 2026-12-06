#!/usr/bin/env bash
# Source this helper to use the same policy in validation, publishing and tests.
version_code() {
    local tag="$1" major minor patch
    [[ "$tag" =~ ^v([1-9][0-9]{0,5})\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)$ ]] || return 1
    major="${BASH_REMATCH[1]}"
    minor="${BASH_REMATCH[2]}"
    patch="${BASH_REMATCH[3]}"
    (( major <= 209999 )) || return 1
    printf '%d\n' "$((major * 10000 + minor * 100 + patch))"
}

verify_release_version() {
    local candidate="$1" prior_tags="$2" current previous tag
    current="$(version_code "$candidate")" || return 1
    while IFS= read -r tag; do
        [[ "$tag" != "$candidate" ]] || return 1
        previous="$(version_code "$tag")" || continue
        (( current > previous )) || return 1
    done <<<"$prior_tags"
}
