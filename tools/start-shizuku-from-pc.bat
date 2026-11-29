@echo off
REM ---------------------------------------------------------------------------
REM  View-Once Wi-Fi: start Shizuku over USB (no Wi-Fi needed).
REM  1. On the phone: Developer options > USB debugging ON.
REM  2. Plug the phone into this PC and tap "Allow" on the phone if asked.
REM  3. Double-click this file.
REM  Needs adb (Android platform-tools) on PATH or next to this file.
REM ---------------------------------------------------------------------------
setlocal
set ADB=adb
if exist "%~dp0adb.exe" set ADB="%~dp0adb.exe"

echo Waiting for your phone... (check the phone for an "Allow USB debugging?" prompt)
%ADB% wait-for-device
if errorlevel 1 goto noadb

echo Starting Shizuku...
%ADB% shell "p=$(pm path moe.shizuku.privileged.api | head -1 | sed 's/^package://;s/base.apk$//'); [ -z \"$p\" ] && { echo 'Shizuku is not installed.'; exit 1; }; case $(getprop ro.product.cpu.abi) in arm64*) a=arm64;; x86_64) a=x86_64;; x86) a=x86;; *) a=arm;; esac; \"${p}lib/$a/libshizuku.so\""
if errorlevel 1 goto failed

REM Lets View-Once Wi-Fi switch Wireless debugging on by itself next time (harmless if it fails).
%ADB% shell pm grant app.viewonce.wifi android.permission.WRITE_SECURE_SETTINGS >nul 2>&1

echo.
echo Done! Shizuku is running. You can unplug the phone and use mobile data.
pause
exit /b 0

:noadb
echo Could not find adb. Install "Android SDK Platform-Tools" and try again:
echo   https://developer.android.com/tools/releases/platform-tools
pause
exit /b 1

:failed
echo Starting Shizuku failed. Is Shizuku installed and USB debugging allowed?
pause
exit /b 1
