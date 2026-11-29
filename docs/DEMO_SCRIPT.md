# Demo script (about 3 minutes)

**Setup:** host phone with Shizuku running and the app onboarded. A laptop is already connected to the
host's *real* hotspot and is streaming a video. Two guest phones (ideally one Android and one iPhone).

1. **Problem (20 s).** "A stranger at the bus park asks for your hotspot. You either give away your
   password forever, or change it later and log out all your own devices."
2. **Share (20 s).** Pick *Buy data* and set **2 people**. Tap **SHARE**. A QR appears in about 3 s.
   Point out the random `ViewOnce_####` name and password, and the brightness boost.
3. **Guests join (30 s).** Both guests scan with the camera app and browse. The guest list fills in
   live, each guest's timer starts, and the data ring moves.
4. **Limit (15 s).** A third phone tries the QR and is refused (max clients = 2).
5. **Kick (20 s).** Tap **Kick** on guest 1. Their page stops loading while guest 2 keeps browsing.
6. **Extend (10 s).** Tap **+2 min · 20 MB** and both rings update. Show the same controls in the notification.
7. **End (30 s).** Tap **END FOR EVERYONE** (or let the timer run out). Guest 2's video stops. The
   Restored screen says *"Your hotspot is back: <your SSID>"*. The laptop reconnects to the original
   hotspot **by itself** within a few seconds.
8. **Proof (15 s).** On the guest phone, the saved `ViewOnce_####` network no longer exists.

No Shizuku on the demo phone? Switch to **Demo mode** in Settings. It simulates three guests (Tecno,
iPhone, Infinix) joining with live traffic, so the whole UI flow can be shown safely.

---

# Manual device-test checklist

Run on each device in `DEVICE_MATRIX.md`.

| # | Test | Steps | Pass when |
|---|---|---|---|
| 1 | QR join | Share → scan with Android and iPhone cameras | Both join and browse |
| 2 | Guest limit | Limit 2, three phones | Third can't join |
| 3 | Kick one | Kick guest A | A loses access, B keeps browsing |
| 4 | Time end | 2-min preset, wait | Everyone drops; original SSID is back within ~5 s; laptop auto-reconnects |
| 5 | Pool end | Custom 5 MB, guest downloads a file | Ends at ~4.5 MB used |
| 6 | Saved network dead | Guest "forgets nothing", try reconnecting later | Can't connect (SSID gone) |
| 7 | App killed | Mid-session: `adb shell am force-stop app.viewonce.wifi`, reopen app | Original restored on launch |
| 8 | Process death | Mid-session: `adb shell kill <pid>` | Service restarts (START_STICKY) and restores, or app launch restores |
| 9 | Reboot | Mid-session reboot, start Shizuku, open app | Boot notification shown; original restored before the hotspot is used |
| 10 | Shizuku dies | Mid-session stop Shizuku, tap End | "Couldn't restore" screen; start Shizuku → Restore now works |
| 11 | Double restore | Tap Settings → Restore now twice after a session | No errors, no change |
| 12 | Manual mode | Manual backend end to end | Setup guide → timer → switch-back guide → confirm |
| 13 | Notification | Use End / +2 min from the notification | Both act on the session |
| 14 | Tile / widget | Add the QS tile and widget, tap each | App opens and starts sharing with the last preset |
| 15 | Dark mode + sunlight | Toggle dark theme; view outdoors | QR stays dark-on-white; text readable |
