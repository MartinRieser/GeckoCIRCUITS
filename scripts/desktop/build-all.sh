#!/usr/bin/env bash
# One-shot local desktop build: engine bundle + Tauri installers.
# Prereqs: JDK 25, Node, Rust, tauri CLI (npm i -g @tauri-apps/cli)
set -euo pipefail
cd "$(dirname "$0")/../.."

python3 scripts/desktop/build-engine.py "$@"
export NO_STRIP=true
BUILD_FLAGS=()
if [ -z "${TAURI_SIGNING_PRIVATE_KEY:-}" ] && [ -z "${TAURI_SIGNING_PRIVATE_KEY_PATH:-}" ]; then
    echo "TAURI_SIGNING_PRIVATE_KEY / TAURI_SIGNING_PRIVATE_KEY_PATH not set -- building without updater artifacts."
    BUILD_FLAGS=(--config '{"bundle":{"createUpdaterArtifacts":false}}')
fi
if [ -n "${GECKO_TAURI_BUNDLES:-}" ]; then
    BUILD_FLAGS+=(--bundles "$GECKO_TAURI_BUNDLES")
fi
cd desktop/app
if command -v tauri &>/dev/null; then
    tauri build "${BUILD_FLAGS[@]}"
elif command -v cargo-tauri &>/dev/null; then
    cargo tauri build "${BUILD_FLAGS[@]}"
else
    npx @tauri-apps/cli build "${BUILD_FLAGS[@]}"
fi
