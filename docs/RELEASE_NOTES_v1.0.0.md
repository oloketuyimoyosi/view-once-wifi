## View-Once Wi-Fi 1.0.0 — Mavuly Hackathon

Disappearing hotspot access: one tap creates a temporary hotspot (random name + password, shown as a QR) with limits on time, data and number of guests. When the session ends, the temporary network is destroyed and your own hotspot name and password come back. Guests never learn your real password, and the network they saved stops working.

### Install
1. Download **`view-once-wifi-1.0.0.apk`** below and open it on your phone (allow "Install unknown apps" if asked).
2. Android 11 or newer. Full control needs [Shizuku](https://shizuku.rikka.app/) (free, no root); the app's **Set up automatically** button pairs and starts it for you. Without Shizuku, **Manual mode** still works, and **Demo mode** shows the whole flow without touching your hotspot.

### Highlights
- **One-tap Share** with presets (Quick transfer, Buy data, Send a message, Custom up to 4 h / 50 GB) and 1–8 guests
- **Live session**: QR + large name/password, time and data rings, guest list with real device names, rename and **Kick**
- **Auto-end** on time, data pool, everyone leaving, or nobody joining; spike protection
- **Crash- and reboot-safe restore** of your original hotspot
- **Saved guest networks** and Easy / Numbers / Strong password styles
- **Themes** (Signal, Ocean, Sunset, Grape, Graphite), dark mode, pure black, animations toggle
- Quick Settings tile, home-screen widget, persistent notification controls
- **Shizuku helpers**: alerts when it stops, auto-restart on any Wi-Fi, one-click USB start from a PC (`tools/`)

### Known limitations
- Starting Shizuku needs Wi-Fi (or USB) once after each phone restart; after that everything works on mobile data.
- Data limits are approximate; per-guest data is an estimate.
- Tested on a Redmi 10C (Android 13, MIUI 14). Other phones may differ — see `docs/DEVICE_MATRIX.md`.
- This is a **debug build** (not Play Store signed).
