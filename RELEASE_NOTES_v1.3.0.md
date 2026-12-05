# View-Once Wi-Fi v1.3.0

## All in one: Shizuku is no longer needed
- The app now has its own built-in helper (it works like Shizuku, but it's bundled in the app). "Set up automatically" pairs with Wireless debugging once and starts it. You don't install anything else.
- The helper keeps running when Wi-Fi or Wireless debugging is switched off, until the phone restarts. After a restart it comes back by itself the next time you're on any Wi-Fi.
- People who already use Shizuku: it still works. If Shizuku is running, setup moves you to the built-in helper automatically.
- No Wi-Fi? Settings → "Start from a PC" shows a single `adb shell` command to run over USB.

## Fixes
- **Manual mode no longer kicks in on its own.** Before, when full control was off the app silently switched to manual mode, and that could leave people's hotspot settings changed. Now it asks you to switch full control back on. Manual mode is only used if you pick it yourself.
- **Samsung (S24 and others) broadcasting the owner's network:** after starting, the app checks the name the phone actually broadcasts. If it's your own network instead of the guest one, it re-applies the guest settings and retries once. If the phone still refuses, it stops the hotspot and explains, instead of sharing your real Wi-Fi.
- **"Not measurable" data (itel and others):** the app now tries four counters in order (sysfs, TrafficStats, /proc/net/dev, mobile-data total), so most phones show real numbers.
- **HyperOS "adb restricted":** the built-in helper doesn't need the Shizuku permission pop-up that HyperOS blocks. If the phone restricts ADB permission grants, setup still finishes and tells you which optional setting to turn on.
- **Setup stuck on "Starting the View-Once helper":** the app's Wireless debugging connection could go stale and wait forever. Every command now has a time limit, and a dead connection is dropped and reconnected automatically.
- **Pixel / Samsung:** setup now explains where Wireless debugging is (Developer options → Debugging) and that it needs Wi-Fi and Android 11 or newer.

## Notes
- Per-guest data needs root, so the app shows the session total for everyone.
- Version code 4.
