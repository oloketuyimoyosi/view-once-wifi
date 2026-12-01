## View-Once Wi-Fi 1.1.0

Accurate data, guests that can always see your network, sounds, and a "let back in" button.

### Install
Download **`view-once-wifi-1.1.0.apk`** below and open it on your Android phone (allow "Install unknown apps" if asked). It installs over 1.0.0 and keeps your settings.

### What's new
- **Accurate data pool.** Phones with tethering hardware offload (most Qualcomm phones) hid guest traffic from the app: a YouTube video showed as a few hundred KB. During a session the app now switches hardware offload off and puts your setting back afterwards. Tested on a Redmi 10C: 67 s of YouTube now counts 7.2 MB.
- **No data counted when nobody is connected.** The phone's own background chatter on the hotspot no longer eats the pool.
- **Guests can always see your network.** If your phone is on 5 GHz Wi-Fi, Android used to put the hotspot on 5 GHz, which many budget phones can't see. Guest networks now use 2.4 GHz by default (Settings → Guest network); your hotspot's own band comes back afterwards.
- **End for everyone turns your hotspot off** (on by default; Settings → When a session ends), after putting your own name and password back.
- **Let back in.** Kicked or timed-out guests get a button to rejoin (remaining time kept, or +2 min if it ran out).
- **Sounds.** Chimes when sharing starts, guests join or leave, kicks, warnings (30 s left, pool at 80 %, data spike) and when your hotspot is back. They play on the media volume; Settings → Appearance → Sounds turns them off.
- **Mavuly app tracking.** Anonymous session start + heartbeat for the hackathon (a random install ID only).
- **Diagnostics log** in Settings → Diagnostics, for troubleshooting data measurement.

### Fixes
- Shell commands through Shizuku no longer fail with "process hasn't exited".
- Device names show once (no more "Redmi 8 / redmi8").

### Known limitations
- Starting Shizuku needs Wi-Fi (or USB) once after each phone restart; after that everything works on mobile data.
- Data is measured from Android's per-interface counters and is approximate; per-guest data is an estimate.
- Debug build (not Play Store signed).
