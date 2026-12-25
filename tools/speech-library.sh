#!/bin/sh
# The speech library's Android file, checked: k2-fsa/sherpa-onnx 2.0.4 (Apache-2.0) with ONNX Runtime inside (MIT).
set -e
cd "$(dirname "$0")/.."; mkdir -p app/libs
curl -sSfL --retry 3 -o app/libs/sherpa-onnx.aar https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar
echo "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087  app/libs/sherpa-onnx.aar" | sha256sum -c -
