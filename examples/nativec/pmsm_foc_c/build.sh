#!/usr/bin/env bash
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
INC="$HERE/../../../backend/gecko-simulation-core/src/main/resources/gecko/nativec"
EXT="so"
[[ "$(uname -s)" == "Darwin" ]] && EXT="dylib"
cc -O2 -shared -fPIC -std=c99 -I"$INC" "$HERE/pmsm_foc.c" -o "$HERE/libpmsm_foc.$EXT" -lm
echo "Built $HERE/libpmsm_foc.$EXT"
