#!/bin/bash
# Launch KBRef with the given launch arguments and save a full-resolution simulator screenshot.
# usage: tools/ios-reference/launch.sh out.png [-style dark] [-kbtype email] [-ret go] [-bg RRGGBB] [-stripes 1] ...
# env:   UDID (default: iPhone 17 / iOS 26.5 — the ONLY simulator to use), WAIT (seconds to let the keyboard settle, default 3.5)
set -euo pipefail
UDID="${UDID:-A09A069D-DAA5-4B22-A3F9-AE78A6500653}"
OUT="$1"; shift
xcrun simctl launch --terminate-running-process "$UDID" com.kbref.app "$@" >/dev/null
sleep "${WAIT:-3.5}"
xcrun simctl io "$UDID" screenshot "$OUT" >/dev/null 2>&1
echo "$OUT"
