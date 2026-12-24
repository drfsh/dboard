#!/bin/bash
# Builds KBRef.app (iOS Simulator) with plain swiftc — no Xcode project needed — and installs it.
# Usage: tools/ios-reference/build.sh [simulator-udid|booted]
set -euo pipefail
cd "$(dirname "$0")"
DEVICE="${1:-booted}"
SDK="$(xcrun -sdk iphonesimulator --show-sdk-path)"
APP="build/KBRef.app"
rm -rf build
mkdir -p "$APP"
xcrun swiftc -swift-version 5 -O -sdk "$SDK" -target arm64-apple-ios17.0-simulator \
  KBRef/main.swift -o "$APP/KBRef"
cp KBRef/Info.plist "$APP/Info.plist"
codesign --force --sign - "$APP" >/dev/null 2>&1 || true
xcrun simctl install "$DEVICE" "$APP"
echo "installed com.kbref.app on $DEVICE"
