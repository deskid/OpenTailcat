#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/lib.sh"

case "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" in
  arm64-v8a) arch=arm64 ;;
  x86_64) arch=amd64 ;;
  *) echo "unsupported device ABI" >&2; exit 2 ;;
esac
mkdir -p "$ROOT/build"
(cd "$ROOT/scripts/emulator/probe" && CGO_ENABLED=0 GOOS=linux GOARCH="$arch" go build -trimpath -o "$ROOT/build/otc-probe" .)
adb push "$ROOT/build/otc-probe" /data/local/tmp/otc-probe >/dev/null 2>&1
adb shell chmod 755 /data/local/tmp/otc-probe
if [[ "$(route_dev)" != tun* ]]; then
  echo "Shell is outside the VPN. Select Shell (com.android.shell) in Settings > Apps, then reconnect before running probes." >&2
  exit 1
fi
adb shell /data/local/tmp/otc-probe "$@"
