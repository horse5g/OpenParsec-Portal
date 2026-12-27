#!/usr/bin/env bash
# Only the signing step of the portal-signing job receives these secrets.
set -euo pipefail
umask 077
: "${PORTAL_KEYSTORE_B64:?Missing Portal keystore}"
: "${PORTAL_KEYSTORE_PASSWORD:?Missing Portal password}"
tools="$ANDROID_HOME/build-tools/35.0.0"
expected=e2b651e6cba3ff403b4a39c061a78527e012fe7140488305e8754ac2fefb5364
in=$1
out=$2
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT

printf '%s' "$PORTAL_KEYSTORE_B64" | base64 --decode > "$tmp/portal.p12"
unset PORTAL_KEYSTORE_B64
mkdir -p "$(dirname "$out")"
"$tools/apksigner" sign --ks "$tmp/portal.p12" --ks-key-alias portal \
    --ks-pass env:PORTAL_KEYSTORE_PASSWORD --out "$out" "$in"
unset PORTAL_KEYSTORE_PASSWORD
"$tools/zipalign" -c -p 4 "$out"
"$tools/apksigner" verify --print-certs "$out" > "$tmp/certs"
grep -Fx "Signer #1 certificate SHA-256 digest: $expected" "$tmp/certs"
"$tools/aapt2" dump badging "$out" > "$tmp/badging"
grep -F "package: name='com.psportal.openparsec' " "$tmp/badging"
if [[ "$GITHUB_REF" == refs/tags/* ]]; then
    grep '^package:' "$tmp/badging" | grep -F "versionName='${GITHUB_REF_NAME#v}'"
fi
sha256sum "$out"
