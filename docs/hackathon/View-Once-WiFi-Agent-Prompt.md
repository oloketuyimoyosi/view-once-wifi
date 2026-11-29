# Build: View-Once Wi-Fi (Android)

You are building **View-Once Wi-Fi**, an Android app for a hackathon (Mavuly Hackathon). Read this whole brief before writing code. Where this brief states an Android API behaviour, treat it as a hypothesis to verify on a real device, not as fact; hidden/system APIs differ across Android versions and phone makers.

---

## 1. Product summary

"Disappearing media" (like WhatsApp View-Once) for a phone's personal hotspot.

**Scenario:** the user is in a public place (bus park, lecture hall, market). One or more strangers ask to use their hotspot "just to buy data / send money / reply a message". Today the user must either reveal their permanent hotspot password (saved forever on the stranger's phone, auto-reconnects later and drains data) or change the password afterwards (which logs out all their own devices), or find and block the stranger's device address in settings (nobody remembers how).

**Solution:** one tap creates a temporary hotspot with a random SSID and password, shown as a QR code. Guests scan and connect. Strict limits apply (time, data, number of guests). When the session ends, the temporary network is destroyed and the user's original SSID and password are restored. The user's own devices reconnect as normal; guests' saved network becomes useless. No password changing, no device-address blocking.

---

## 2. Core user flow (3 screens)

1. **Ready screen**
   - Presets (cards): Quick transfer (2 min · 15 MB), Buy data / airtime (5 min · 30 MB), Send a message (3 min · 10 MB), Custom (1–30 min, 5–500 MB).
   - Guest count stepper: 1–8, **default 1**.
   - Big **SHARE** button. One tap starts a session with the selected preset.
   - Data pool = preset MB × guest count (e.g. 3 guests on "Buy data" = 90 MB shared pool).

2. **Active session screen (HUD)**
   - Large QR code encoding `WIFI:T:WPA;S:<ssid>;P:<password>;;` (escape `\ ; , : "` per the Wi-Fi QR spec). Boost screen brightness and keep the screen on while it is visible.
   - SSID and password in large readable text below the QR (for phones that can't scan).
   - Two progress rings: **Time left** and **Data pool used**.
   - Live **guest list**: device name (or MAC if no name), time connected, estimated data, and a **Kick** action per guest.
   - Buttons: **Extend** (+2 min / +20 MB), **Add one more guest** (raises limit), red **END FOR EVERYONE**.
   - The same key controls (time left, End, Extend) live in a persistent notification.

3. **Restored screen**
   - Confirms: "Temporary network destroyed. Your hotspot is back: "<original SSID>"".
   - Session summary: guests, total MB, duration.
   - **Share again** button.

Also: a Quick Settings tile and a home-screen widget that start a session with the default preset in one tap.

---

## 3. Session rules (the engine)

A session ends (and the original config is restored) when **any** of these happen:
- Session timer reaches zero.
- Data pool is used up (end at ~90% of the pool to absorb polling overshoot; label caps as approximate in the UI).
- User taps End for everyone.
- All guests have disconnected and nobody new joins for 30 s (only after at least one guest has connected).
- Optional: nobody connects at all within 2 minutes of sharing.

Per-guest rules:
- **Max clients** set on the hotspot config itself = guest limit, so guest N+1 can't join even with the QR.
- **Per-guest timer** starts when that device connects. Each guest gets the full preset time; when it expires, only that guest is kicked.
- **Session timer** starts at first guest connection (not at Share tap), with a hard ceiling so a session can't run forever.
- **Kick one guest**: add their MAC to the hotspot's blocked-client list for the remainder of the session (and force-disconnect if possible). Others keep their access.
- **Spike protection**: if total traffic exceeds a threshold (default 10 MB in 10 s), warn the host; optionally auto-end. Configurable.

Data accounting:
- **Pool total (exact enough):** poll the hotspot interface's rx/tx byte counters every 1 s (`/sys/class/net/<iface>/statistics/{rx,tx}_bytes` or `/proc/net/dev`). Only guests are on the temporary network, so the interface total ≈ guest usage. The interface name varies by device (`ap0`, `wlan1`, `swlan0`, `softap0`, …): detect it at setup by comparing interfaces before/after enabling the hotspot, or by matching the hotspot's IP subnet.
- **Per-guest data:** without root, exact per-device bytes are generally not available. Show an *estimate* (e.g. attribute traffic to whichever guests are connected in each interval) and mark it with an asterisk + "estimate". With root (see §5), use real per-client counters.

---

## 4. Critical safety requirement: never lose the user's real hotspot

This is the #1 correctness requirement.
- During onboarding, read the current hotspot config if the backend allows; otherwise **ask the user to enter their permanent SSID and password once**. Store it encrypted (Android Keystore + EncryptedSharedPreferences or Jetpack DataStore with Tink).
- Before *every* session, persist a "session in progress" record (original config, start time, temp config) **before** changing anything.
- On app launch, on `BOOT_COMPLETED`, and when the foreground service restarts, check for an unfinished session and restore the original config.
- Restore must be idempotent and retried with backoff if the backend call fails; surface a clear error with a manual "Restore now" button and step-by-step manual instructions if all else fails.
- Write tests for: crash mid-session, reboot mid-session, backend dies mid-session (e.g. Shizuku stops), restore called twice.

---

## 5. Privileged access: backends (build behind one interface)

Normal apps cannot change the tethered hotspot's SSID/password or read connected clients. Implement a pluggable backend so the app works with whatever the user has:

```kotlin
interface HotspotBackend {
    val id: String
    suspend fun isAvailable(): Boolean
    suspend fun capabilities(): Set<Capability> // SET_CONFIG, READ_CONFIG, MAX_CLIENTS, BLOCK_CLIENT, LIST_CLIENTS, PER_CLIENT_BYTES, START_STOP
    suspend fun readConfig(): HotspotConfig?          // null if unsupported
    suspend fun applyConfig(config: HotspotConfig)    // SSID, passphrase, security, maxClients, blockedMacs
    suspend fun startHotspot(); suspend fun stopHotspot()
    fun connectedClients(): Flow<List<Client>>        // mac, name, connectedAt
    suspend fun blockClient(mac: String)
    suspend fun interfaceBytes(): Long                // rx+tx on hotspot iface
    suspend fun perClientBytes(): Map<String, Long>?  // null if unsupported
}
```

At startup, probe backends in priority order and pick the best available one; let the user see and change it in Settings. Hide UI features the active backend's capabilities don't support.

### Backend A: Shizuku (primary, no root)
- Use `dev.rikka.shizuku:api` + `dev.rikka.shizuku:provider`. Request Shizuku permission at runtime.
- Run privileged work in a **Shizuku UserService** (separate process with shell UID) so it survives the UI being backgrounded.
- Two routes to evaluate in a spike (§9), keep whichever works on the test devices, ideally both with fallback:
  1. **Binder route:** get the `wifi` system service via `ShizukuBinderWrapper(SystemServiceHelper.getSystemService("wifi"))`, wrap as `IWifiManager`, and call `getSoftApConfiguration`, `setSoftApConfiguration`, `startTetheredHotspot`, `registerSoftApCallback` (connected clients). Build `SoftApConfiguration` via its (system/hidden) Builder using reflection; use `org.lsposed.hiddenapibypass:hiddenapibypass` if needed. Verify the shell UID actually holds the required permissions (`NETWORK_SETTINGS`, `OVERRIDE_WIFI_CONFIG`, `TETHER_PRIVILEGED`) on each Android version; some calls may be refused.
  2. **Shell route:** `cmd wifi` subcommands (e.g. `start-softap <ssid> <open|wpa2|wpa3> <passphrase>`, plus whatever stop/status commands exist on the device; run `cmd wifi help` to discover). Check whether this starts a *tethered* hotspot (with internet) or a test softap without internet. Use `ip neigh` / `dumpsys wifi` for connected clients.
- Known limitation to handle in UX: Shizuku without root uses Wireless Debugging, must be restarted after every reboot, and Wireless Debugging usually requires being connected to a Wi-Fi network. Build a clear guided setup screen, plus instructions for a one-time USB start from a PC (`adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh` or the current Shizuku-documented command).

### Backend B: Built-in wireless ADB (no separate app)
- Same privilege level as Shizuku, but the app pairs and connects to the phone's own Wireless Debugging itself using an embedded ADB client library (e.g. `libadb-android`, as used by LADB / App Manager). Removes the dependency on installing Shizuku.
- Same reboot/Wi-Fi constraints as Shizuku. Implement only if time allows; reuse the shell-route commands from Backend A.

### Backend C: Root (Magisk / KernelSU / APatch, or Sui)
- If root is available (`su` works), or via **Sui** (Shizuku-API over root; the Backend A code works unchanged with root UID).
- Root unlocks extras: survives reboots without re-pairing, **exact per-guest data** via `iptables`/`nftables` per-MAC/per-IP counters on the hotspot interface, and optional **bandwidth throttling** per guest via `tc`.
- Always optional; never require root.

### Backend D: Accessibility automation (no ADB, no root)
- An `AccessibilityService` opens the system hotspot settings screen and fills the SSID/password fields and toggles automatically.
- Works on any phone without setup beyond enabling the service, but is brittle across OEM settings UIs (Samsung One UI, Tecno HiOS, Infinix XOS, itel, Xiaomi, stock). Use it as a fallback with per-OEM selectors where possible.
- Cannot reliably set max clients, block a single client, or list clients on all devices. Note: Google Play restricts Accessibility API use; fine for a hackathon/sideload build, flag it for any Play release.

### Backend E: Manual / Basic mode (always available)
- App generates random SSID/password and the QR, opens hotspot settings (`Intent` to tether settings; fall back to `Settings.ACTION_WIRELESS_SETTINGS`), and shows copy buttons for the user to paste values in.
- Runs the timer and a data estimate (best effort), then notifies the user to switch back, with copy buttons for their original credentials.
- Still meets the core promise: the real password is never revealed.

### Investigated, not suitable as primary (document why in README)
- **`WifiManager.startLocalOnlyHotspot`**: gives random credentials without privileges, but provides no internet access to guests.
- **Device Owner / Dhizuku**: device-owner APIs manage client Wi-Fi networks, not hotspot config on most versions; also requires a factory-fresh or account-less setup. Verify quickly but don't build on it.
- **OEM SDKs (e.g. Samsung Knox)**: may expose hotspot config APIs but need licences/enrolment; out of scope.

---

## 6. Tech stack and project setup

- Kotlin, Jetpack Compose (Material 3), single-activity, MVVM + Kotlin coroutines/Flow, Hilt (or manual DI if simpler).
- minSdk 30 (Android 11), targetSdk = latest stable.
- QR: ZXing core (`com.google.zxing:core`) rendered to a Compose `ImageBitmap`.
- Storage: DataStore + Tink (or EncryptedSharedPreferences) for the original config and session record.
- Foreground service for the session engine, `foregroundServiceType="specialUse"` (Android 14+) with the required `<property>` declaration; persistent notification with actions (End, Extend).
- Permissions as needed: `NEARBY_WIFI_DEVICES` (13+), `ACCESS_FINE_LOCATION` (if required for Wi-Fi APIs on older versions), `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`.
- Random credentials: SSID `ViewOnce_####` (configurable prefix); password 12+ chars from an unambiguous alphabet (no 0/O, 1/l/I), generated with `SecureRandom`. Security WPA2-PSK (WPA3 transition if supported).
- Module layout suggestion: `app` (UI), `core:session` (engine, rules, timers), `core:hotspot` (backend interface + implementations), `core:storage`.

---

## 7. Design direction

- Clean, high-contrast, works outdoors in sunlight. Primary accent teal/green (`#0E7C66`), danger red (`#C8372D`), dark ink text (`#1B1F2A`).
- Huge tap targets; the Share and End buttons are the visual anchors.
- Rings animate smoothly; time ring green → amber → red as it runs low.
- Copy tone: plain and friendly, local context welcome ("Sharing with 2 people · 3:06 left").
- Dark mode supported.

---

## 8. Scope

**MVP (must work for the demo)**
- Shizuku backend (Backend A) + Manual mode (Backend E).
- One-tap Share with presets; random SSID/password; QR + text.
- Guest limit 1–8 via max clients; live guest list; kick one guest.
- Session timer, per-guest timers, shared data pool, auto-end rules.
- End for everyone; restore original config; crash/reboot-safe restore.
- Foreground service + notification controls.
- Onboarding: backend setup guide, enter/confirm original hotspot credentials, detect hotspot interface.

**Stretch (in this order)**
1. Spike protection.
2. Quick Settings tile + widget.
3. Root/Sui backend with exact per-guest data and throttling.
4. Built-in wireless ADB backend.
5. Accessibility backend.
6. Session history ("You shared 140 MB with 6 people this month").
7. "Pay back" prompt after a session (guest sends the host airtime/transfer; show usage summary). UI only for now.

---

## 9. Work plan

1. **Spike first (time-box ~2 hours):** on at least one real device (ideally a Tecno/Infinix/itel *and* a Samsung or Pixel), prove via Shizuku that you can: read the current hotspot config, set SSID/password/max clients, start/stop a **tethered** hotspot with working internet for the guest, list connected clients, block one client, and read interface byte counters. Record exactly which route (binder vs `cmd wifi`) works on which device/Android version in `docs/DEVICE_MATRIX.md`. Report blockers before building UI around them.
2. Build `core:hotspot` interface + Shizuku and Manual backends + a **FakeBackend** for UI work and tests.
3. Build `core:session` engine with unit tests (timers, pool, per-guest expiry, auto-end, extend, kick, restore).
4. Build the 3 screens, notification, onboarding.
5. Crash/reboot restore tests on device.
6. Stretch items.

---

## 10. Acceptance criteria

- From the Ready screen, one tap produces a scannable QR within ~3 s, and an Android and an iPhone camera can both join and browse.
- With guest limit = 2, a third device cannot join.
- Kicking one guest disconnects only that guest; the other keeps browsing.
- When the timer or pool runs out, all guests lose access, and the original SSID/password are active again within ~5 s; a laptop that knows the original credentials reconnects without any input.
- A guest's phone that saved the temporary network cannot reconnect later.
- Killing the app or rebooting mid-session results in the original config being restored on next launch/boot.
- If no privileged backend is available, Manual mode still works end to end.

---

## 11. Deliverables

- Android Studio project that builds with `./gradlew assembleDebug`.
- `README.md`: what it does, setup (Shizuku pairing, USB fallback, root optional), backends and their capabilities, known limitations.
- `docs/DEVICE_MATRIX.md`: tested devices, Android versions, which backend/route works, quirks (interface names, refused calls).
- Unit tests for the session engine; instructions for manual device tests.
- A short demo script: host laptop on real hotspot → Share (2 guests) → both browse → kick one → timer ends for the other → guest's video stops and laptop reconnects to the original hotspot by itself.

If anything in this brief turns out to be impossible on the test devices, stop and report what you found, with alternatives, rather than silently cutting the feature.
