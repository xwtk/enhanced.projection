#!/usr/bin/env bash
# Called by projection-tools' ci/build.sh before packaging: app/EPP.apk, which is not kept in git, with
# native/app/build.sh. build.sh signs with the NEMESIS key it finds at ../../../../manager (nemesis.keystore,
# ALIAS and PASS in its Makefile), as in the hmg_nemesis tree; that folder is made here from
# NEMESIS_KEYSTORE / NEMESIS_KEY_ALIAS / NEMESIS_KEY_PASS (the release key in a release, a test key in CI)
# and removed afterwards.
set -euo pipefail
: "${NEMESIS_KEYSTORE:?the NEMESIS signing key (secret NEMESIS_KEYSTORE_B64 in a release)}"
: "${ANDROID_SDK:?}" "${BUILD_TOOLS:?}"
M="$(cd native/app/../../../.. && pwd)/manager"
[ ! -e "$M" ] || { echo "::error::$M already exists; not overwriting it"; exit 1; }
trap 'rm -rf "$M"' EXIT
mkdir -p "$M" && chmod 700 "$M"
cp "$NEMESIS_KEYSTORE" "$M/nemesis.keystore"
printf 'ALIAS := %s\nPASS := %s\n' "${NEMESIS_KEY_ALIAS:-nemesis}" "${NEMESIS_KEY_PASS:-nemesis}" > "$M/Makefile"
ANDROID_SDK=$ANDROID_SDK BUILD_TOOLS=$BUILD_TOOLS PLATFORM=android-34 bash native/app/build.sh
test -s app/EPP.apk
