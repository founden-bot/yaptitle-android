#!/bin/bash
# store/sign.sh <build number> <folder>: fetches that build's bundle from GitHub and signs it with the upload key, which exists only here.
# The password reaches jarsigner through its environment, so no error can print it.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"; key="$root/.secrets/signing/yapclear-upload"; out="$2/yapclear-$1.aab"; mkdir -p "$2"
curl -sfL -o "$out" "https://github.com/founden-bot/${REPO:-yaptitle-android}/releases/download/build-$1/app-release.aab"
export UPLOAD_PASS="$(cat "$key.pass")"
jarsigner -keystore "$key.p12" -storetype PKCS12 -storepass:env UPLOAD_PASS -keypass:env UPLOAD_PASS -sigalg SHA256withRSA -digestalg SHA-256 "$out" upload >/dev/null
jarsigner -verify "$out" | grep -q "jar verified"; ls -l "$out" | awk '{print $5, $NF}'
keytool -list -keystore "$key.p12" -storetype PKCS12 -storepass:env UPLOAD_PASS -v 2>/dev/null | grep "SHA256:"
