# View-Once Wi-Fi

Disappearing media, but for your phone's hotspot. One tap creates a **temporary hotspot** with a random
name and password, shown as a QR code. Guests scan and connect, with limits on time, data and number
of people. When the session ends, the temporary network is destroyed and **your original hotspot name
and password come back**. Your own devices reconnect as normal, and the network a guest saved stops working.

Built for the Mavuly Hackathon. Kotlin · Jetpack Compose (Material 3) · minSdk 30 (Android 11).

## Screens

| Ready | Active session (HUD) | Restored |
|---|---|---|
| Presets (Quick transfer, Buy data, Send a message, Custom), guest stepper 1–8, live pool summary, big **SHARE** button | Full-brightness QR + large SSID/password with copy, time ring (green → amber → red), data-pool ring, live guest list with per-guest timers and **Kick**, **+2 min · 20 MB**, **One more**, red **END FOR EVERYONE** | "Temporary network destroyed. Your hotspot is back", summary (guests, MB, duration), "Ask for a top-up" share, **Share again** |

Also: onboarding (control method + permanent hotspot credentials), Manual-mode setup and switch-back
guides, a restore-failure screen with **Restore now** and manual steps, Settings, a persistent
notification (time left, **End for everyone**, **+2 min**), a Quick Settings tile and a home-screen widget.
Light and dark themes are both supported. The QR always renders dark-on-white so cameras can read it.

## Build

```bash
./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest    # session engine, restore, parsers
```

Requirements: a **full** JDK 17 (it must include `jlink`/`jmods`; IDE-bundled runtimes such as
PyCharm's JBR don't, and fail at `compileDebugJavaWithJavac`) and Android SDK 35. Opening the folder
in Android Studio (Ladybug or newer) handles both. Set `JAVA_HOME` to the JDK before running `./gradlew`.

## How it works

```
ui (Compose)  ──►  MainViewModel  ──►  SessionController (core engine, coroutines)
                                          │   ├── SessionRules   pure rules: timers, pool, expiry, auto-end, spike
                                          │   ├── RestoreManager idempotent restore w/ backoff
                                          │   └── SessionStore   encrypted record (Android Keystore AES-GCM)
                                          ▼
                                   HotspotBackend  ◄── Shizuku | Manual | Demo
SessionService (foreground, specialUse) keeps the process alive and owns the notification.
```

Packages: `hotspot` (backend interface + implementations), `session` (engine), `storage`, `service`
(foreground service, notification, boot receiver, QS tile, widget), `ui`.

### Session rules
A session ends when **any** of these happen: the timer hits zero, ~90% of the data pool is used, you
tap End, everyone has left for 30 s (after at least one guest joined), or nobody joins within 2 min
(optional). There is also a hard 90-minute ceiling.
- **Max clients** on the hotspot config = guest limit, so guest N+1 can't join even with the QR.
- **Per-guest timer** starts when that device connects. When it runs out, only that guest is blocked.
- **Session timer** starts at the first connection, not at Share.
- **Kick** adds the MAC to the hotspot's blocked-client list for the rest of the session.
- **Spike protection**: more than 10 MB in 10 s triggers a warning, with optional auto-end.
- **Data**: the pool total comes from the hotspot interface's rx+tx counters (only guests are on it).
  Per-guest data is an *estimate* (each second's traffic is split across connected guests) and is
  marked with `*` in the UI.

### Never losing the real hotspot (the #1 requirement)
1. Your permanent SSID/password is read from the phone (Shizuku) or typed once, then stored encrypted.
2. A "session in progress" record (original + temp config) is written with `commit()` **before** any change.
3. Restore runs on session end, on app launch, when Shizuku's binder comes back, on `BOOT_COMPLETED`,
   and on a foreground-service restart. It's idempotent (no record means nothing to do), serialised,
   and retried with exponential backoff (1, 2, 4, 8 s).
4. If restore still fails, the app shows a **Restore now** screen with step-by-step manual instructions
   and copy buttons for your original credentials.

Tests cover a crash mid-session, a reboot mid-session (restore without switching the hotspot on), the
backend dying mid-session (the record survives until the backend returns), a double restore, and a
start failure that rolls back.

## Backends

| Backend | Setup | Capabilities |
|---|---|---|
| **Full control** (A, primary) | One-tap setup starts the built-in engine over Wireless debugging (or USB). Shizuku also works if installed | Set/read config, max clients, block client, list clients, start/stop tethering, interface bytes |
| **Manual** (E, always available) | None | Random credentials + QR, guided copy/paste into hotspot settings, timer, switch-back guide |
| **Demo** | None | Simulated guests and traffic. Never touches the real hotspot, which is useful for pitching |

**Shizuku details.** Privileged work runs in a Shizuku **UserService** (separate process, shell UID):
- *Binder route*: `IWifiManager.getSoftApConfiguration` / `setSoftApConfiguration`, with
  `SoftApConfiguration.Builder` via reflection (`setSsid`/`setWifiSsid`, `setPassphrase`,
  `setMaxNumberOfClients`, `setBlockedClientList`). Tethering is toggled with
  `ITetheringConnector.startTethering`/`stopTethering` so guests get real internet (NAT/DHCP).
- *Shell fallback*: `cmd wifi start-softap <ssid> wpa2 <pass>` / `stop-softap` if the tethering call
  is refused. This may start a soft AP **without** internet, and the app warns you when it's used.
- Clients come from `ip neigh show dev <iface>` (STALE entries are confirmed with a ping). Bytes come
  from `/sys/class/net/<iface>/statistics`. The interface is detected by diffing interfaces before
  and after start, then by known names (`ap0`, `swlan0`, `softap0`, `wlan1`, …), then by a private x.x.x.1 address.
- Settings → Diagnostics dumps UID, config read, interface and `cmd wifi help` for the device matrix.

**Built-in engine (v1.3, no Shizuku needed)** (`engine/`): the same design as Shizuku's server, bundled
in this APK. Setup runs `CLASSPATH=<apk> setsid app_process … app.viewonce.wifi.engine.EngineMain` over
the app's own ADB connection, so a small process (`viewonce_engine`) runs as the shell user. It hands its
binder to the app's `EngineProvider` (exported, guarded by `INTERACT_ACROSS_USERS_FULL`, caller must be
shell/root) and re-sends it whenever the app process restarts. The app wraps system-service binders
(`EngineBinderWrapper`, like `ShizukuBinderWrapper`), so every privileged call above works unchanged.
The engine only accepts calls from the app's UID, and quits when the app is uninstalled. It is detached
(`setsid`, SIGHUP ignored). It still lives only as long as the phone's ADB service (adbd): init
stops adbd, and every process it started, once both USB debugging and Wireless debugging are off.
Wireless debugging switches off whenever Wi-Fi drops, so **keep USB debugging on** to keep full
control with Wi-Fi off. On some phones (Redmi 10C, Tecno) even switching USB debugging on or off
restarts adbd (`sys.usb.config=none` → `stop adbd`), which stops the engine; it comes back by itself
the next time the phone is on Wi-Fi. No app can avoid this without root (Shizuku has the same limit). If Shizuku is already running with access, setup starts the engine through it.
PC start: `adb shell sh /sdcard/Android/data/app.viewonce.wifi/files/start.sh` (Settings → Start from a PC).

**One-tap setup, older Shizuku route** (`setup/`, used only if the engine can't start and Shizuku is installed): the app pairs with the phone's *own* Wireless debugging using
an embedded ADB client (libadb-android + Conscrypt; the pairing code is typed once into a notification
reply or in-app), connects over localhost, starts Shizuku (`libshizuku.so`) and grants itself
`WRITE_SECURE_SETTINGS`. After a reboot a JobScheduler job waits for Wi-Fi, switches Wireless
debugging on (`adb_wifi_enabled`), reconnects with the already-paired key and restarts Shizuku with
no user input. Privileged calls go straight through `ShizukuBinderWrapper` (no UserService), because
MIUI froze the Shizuku app's provider and the UserService helper never connected on the test Redmi.

**Guest detection** uses the framework's `SoftApCallback` (via a Shizuku-wrapped `IWifiManager`),
because the kernel neighbour table showed connected MIUI clients as `FAILED`. **Data** falls back from
sysfs to `TrafficStats.getRx/TxBytes(iface)`. **QR codes** are encoded without a UTF-8 ECI header for
ASCII payloads (that header broke MIUI's Wi-Fi scanner). Guest networks can be **reused** (last 5 kept,
encrypted) and passwords come in Easy / Numbers / Strong styles.

**Accurate data.** Verified on a Redmi 10C (Android 13): a 67-second YouTube test now counts
7.2 MB (it counted 355 KB before). What it took:
(1) *Tethering hardware offload* (Qualcomm IPA) forwards guest traffic modem↔Wi-Fi in hardware,
bypassing the kernel counters. During a session the app sets
`Settings.Global.tether_offload_disabled = 1` (through its `WRITE_SECURE_SETTINGS` grant) and
restores the original value when the session ends; the original is saved first, so a crash or
reboot still restores it.
(2) Counting uses Android's per-interface counters (`TrafficStats` for the hotspot interface);
MIUI's SELinux denies even the shell access to `/sys/class/net/*/statistics`.
(3) With nobody connected, the interface still carries the phone's own chatter (mDNS, IPv6 router
adverts, ARP), so traffic only counts while a guest is connected (or was, at the previous reading).
(4) The interface name comes from the tethering service (`onTetheredInterfacesChanged`).
A persistent diagnostics log (`files/diag.log`, also shown in Settings → Diagnostics) records the
data source and readings for each session.

**Guest network on 2.4 GHz.** When the phone itself is on 5 GHz Wi-Fi, Android puts the hotspot on
5 GHz too, which many budget phones can't see. Guest networks are forced to 2.4 GHz by default
(Settings → Guest network); your hotspot's own band is saved and put back afterwards.

**Ending a session** restores your own name and password, then turns the hotspot **off** by default
(Settings → "Turn hotspot off when I end").

**Guests**: kicked or timed-out guests can be **let back in** (they keep their remaining time, or
get +2 min if it ran out). **Sounds** (Settings → Appearance; played on the media volume, also in
silent/vibrate mode) mark sharing starting, guests joining/leaving, kicks, warnings and the hotspot
coming back; they're synthesised by `tools/make_sounds.py` (no third-party audio).

**Mavuly app tracking** (`analytics/MavulyAnalytics.kt`): `session-start` when the app opens and a
`heartbeat` every 45 s while it's in the foreground, as the organisers' SDK spec asks. The device id
is a random per-install UUID; nothing else (no names, networks or passwords) is sent.

**No Wi-Fi?** Wireless debugging only runs on a real Wi-Fi network (the phone's own hotspot doesn't
count, and persistent `adb tcpip` / loopback-only adbd are refused by SELinux without root, verified on
a Redmi 10C). Once started, the helper keeps working on mobile data until a reboot as long as USB
debugging is on (see above). The app alerts when
Shizuku stops and restarts it automatically (JobScheduler, unmetered network) the next time the phone
joins *any* Wi-Fi. Without Wi-Fi: `adb shell sh /sdcard/Android/data/app.viewonce.wifi/files/start.sh`
starts the built-in engine over USB (the `tools/` scripts still start Shizuku for Shizuku users); a second Android phone with a USB-OTG cable and an ADB app works too.

**Manual Shizuku setup** (still available): install Shizuku → join any Wi-Fi → Developer options → Wireless
debugging → pair in Shizuku → Start → allow access. It must be restarted after every reboot. USB alternative:
```bash
adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh
```

### Not built yet (stretch, in priority order)
- **Root / Sui**: the Shizuku code path works unchanged under Sui (root UID). However,
  `ITetheringConnector` checks the caller package against the UID, so root may need `callerPkg="root"`
  handling. Exact per-guest bytes via `iptables` counters and `tc` throttling are not implemented.
- **Accessibility automation**: not implemented.
  Accessibility would need a Play policy review.

### Investigated, not suitable as primary
- **`startLocalOnlyHotspot`**: random credentials with no privileges, but **no internet** for guests.
- **Device Owner / Dhizuku**: manages client Wi-Fi networks, not hotspot config on most versions, and needs an account-less provisioning.
- **OEM SDKs (Samsung Knox)**: licence/enrolment required, so out of scope.

## Known limitations
- All hidden-API behaviour is a **hypothesis until verified per device**. See `docs/DEVICE_MATRIX.md`.
- Full control (built-in engine or Shizuku) without root needs restarting after every reboot, and Wireless
  debugging needs a Wi-Fi connection (Android 11+; on Pixel/Samsung it is under Developer options → Debugging).
- The app no longer falls back to manual mode on its own: if full control is off it asks you to switch it
  back on instead of changing your hotspot by hand.
- Samsung: after starting, the app checks the broadcast name. If the phone started the owner's own network
  instead of the guest one, it retries once, then stops and explains, rather than sharing your real Wi-Fi.
- Per-guest data needs root (iptables counters), so the app shows the session total. When a phone hides
  hotspot counters, the app tries sysfs → TrafficStats → /proc/net/dev → mobile-data total, in that order.
- After a reboot mid-session, the temporary config stays in system settings until the app restores it.
  The boot notification asks you to open the app (and switch full control on) **before** turning the hotspot on.
- Disconnects are detected through the neighbour table, so "everyone left" can lag by up to ~30 s on some phones.
- Caps are approximate (1 s polling; the session ends at 90% of the pool to absorb overshoot).
- Device names come from the guest's DHCP hostname or, failing that, an mDNS (Bonjour) reverse lookup.
  Phones that answer neither show as "Guest N".
- Some cheaper Wi-Fi chips can't enforce a guest limit or remove one guest. On those phones the session
  still ends on time and data for everyone, but "Remove" is unavailable.
- Xiaomi/Redmi/POCO (HyperOS/MIUI) hide Shizuku's "Allow" pop-up. Setup lifts the block over ADB, and if
  the pop-up still doesn't show, it guides you to Shizuku → Authorized applications.

See `docs/DEMO_SCRIPT.md` for the demo and the manual device-test checklist.
