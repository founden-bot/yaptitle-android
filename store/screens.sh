#!/bin/bash
# store/screens.sh <build number> <folder>: fetches the screens the "pictures" workflow took of that build: phones in <folder>, the tablet in <folder>/tablet.
set -euo pipefail
base="https://github.com/founden-bot/${REPO:-yaptitle-android}/releases/download/build-$1"
take() { mkdir -p "$2"; curl -sfL "$base/$1" | tar xf - --strip-components 1 -C "$2"; }
for group in en it tr ru id cs pl ja ca de; do take "pics-$group.tar" "$2"; done
take pics-tablet-en.tar "$2/tablet"
echo "$(ls "$2"/*.png | wc -l) screens of phones, $(ls "$2"/tablet/*.png | wc -l) of a tablet"
