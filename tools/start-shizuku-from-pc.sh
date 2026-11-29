#!/usr/bin/env sh
# View-Once Wi-Fi: start Shizuku over USB (no Wi-Fi needed). macOS / Linux.
# 1) Phone: Developer options > USB debugging ON.  2) Plug in, tap "Allow".  3) Run: sh start-shizuku-from-pc.sh
set -e
ADB="${ADB:-adb}"
command -v "$ADB" >/dev/null 2>&1 || { echo "adb not found. Install Android platform-tools: https://developer.android.com/tools/releases/platform-tools"; exit 1; }

echo "Waiting for your phone... (check it for an 'Allow USB debugging?' prompt)"
"$ADB" wait-for-device

echo "Starting Shizuku..."
"$ADB" shell 'p=$(pm path moe.shizuku.privileged.api | head -1 | sed "s/^package://;s/base.apk$//"); [ -z "$p" ] && { echo "Shizuku is not installed."; exit 1; }; case $(getprop ro.product.cpu.abi) in arm64*) a=arm64;; x86_64) a=x86_64;; x86) a=x86;; *) a=arm;; esac; "${p}lib/$a/libshizuku.so"'

# Lets View-Once Wi-Fi switch Wireless debugging on by itself next time (harmless if it fails).
"$ADB" shell pm grant app.viewonce.wifi android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true

echo "Done! Shizuku is running. You can unplug and use mobile data."
