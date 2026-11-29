# Device matrix

**Status: not yet tested on hardware.** The code was written without device access, so every row below
must be filled in from a real phone during the spike (brief §9). Use **Settings → Diagnostics** (Shizuku
backend) to collect the first five columns quickly.

Legend: ✅ works · ⚠️ works with caveats · ❌ refused/fails · — not tried

| Device | Android / skin | Shizuku UID | readConfig (binder) | setConfig (binder) | maxClients honoured | blockedClientList kicks | startTethering (binder) | `cmd wifi start-softap` has internet? | Clients via `ip neigh` | AP interface | Notes |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Tecno / Infinix / itel | — / HiOS / XOS | — | — | — | — | — | — | — | — | — | |
| Samsung Galaxy | — / One UI | — | — | — | — | — | — | — | — | — | |
| Pixel | — / stock | — | — | — | — | — | — | — | — | — | |
| Xiaomi / Redmi | — / HyperOS | — | — | — | — | — | — | — | — | — | |

## What to check for each device

1. `uid` is 2000 (shell) or 0 (root/Sui).
2. **readConfig** returns your real SSID/password. If it's refused, the user types them in onboarding.
3. **setConfig**: SSID, password, security and maxClients all apply. Note any `SecurityException` text.
4. **Tethering**: the guest gets *internet*, not just an association. If the binder route fails, try
   the `cmd wifi` fallback and record whether DHCP and internet work.
5. **Max clients**: with limit = 2, a third phone is refused.
6. **Kick**: adding a MAC to `blockedClientList` disconnects only that guest, immediately.
7. **Interface name** and whether `/sys/class/net/<iface>/statistics` is readable from shell.
8. **Restore**: after End, the laptop on the original SSID reconnects within ~5 s.

## Expected quirks (to confirm)
- Android 11–12: `setSsid(String)`. Android 13+: `setWifiSsid(WifiSsid)` (handled by the code).
- `ITetheringConnector.startTethering` signature gained an attribution-tag parameter in Android 12
  (handled by matching parameter types).
- Some OEMs (Samsung) run their own hotspot stack and may ignore AOSP `maxNumberOfClients`.
- Some OEMs bridge the AP (`ap_br_wlan2`); counters may need to be read on the bridge.
