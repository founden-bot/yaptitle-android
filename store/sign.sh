#!/bin/bash
# store/sign.sh <build number> <folder>: fetches build AAB from GitHub and signs it with the local upload key.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
key="$root/.secrets/signing/yapshrink-upload"
out="$2/yapshrink-$1.aab"
mkdir -p "$2"
curl -sfL -o "$out" "https://github.com/founden-bot/${REPO:-yaptitle-android}/releases/download/build-$1/app-release.aab"
export UPLOAD_PASS="$(cat "$key.pass")"
jarsigner -keystore "$key.p12" -storetype PKCS12 -storepass:env UPLOAD_PASS -keypass:env UPLOAD_PASS -sigalg SHA256withRSA -digestalg SHA-256 "$out" upload >/dev/null
jarsigner -verify "$out" | grep -q "jar verified"
ls -l "$out" | awk '{print $5, $NF}'
keytool -list -keystore "$key.p12" -storetype PKCS12 -storepass:env UPLOAD_PASS -v 2>/dev/null | grep "SHA256:"
