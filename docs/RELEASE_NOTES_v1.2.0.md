# View-Once Wi-Fi v1.2.0

Fixes from testing on Samsung Galaxy S24, itel, Redmi A3, Redmi 15 and iPhone guests.

## Fixed

- **Hotspot wouldn't start on Samsung (error 14) or itel (error 5).**
  - Samsung (One UI 7+) refuses the "skip carrier check" request from the shell. The app now retries with a normal request. If that is also refused, the app asks for the hotspot itself, allowed through Shizuku.
  - itel and other phones gave error 5 because the hotspot was asked to start while it was still switching off. The app now waits for the hotspot to be fully off and retries.
  - Some cheaper Wi-Fi chips refuse to start with a guest limit or block list. The app now detects this and starts without them. The session still ends on time and data for everyone.
- **Shizuku access on Xiaomi / Redmi / POCO (HyperOS, MIUI).** HyperOS hides Shizuku's "Allow" pop-up.
  - During setup, the app now lets Shizuku show pop-ups.
  - If the pop-up still doesn't appear, setup shows a two-tap guide: open Shizuku, then switch View-Once Wi-Fi on under Authorized applications.
  - Setup continues on its own as soon as access is given.
- **The hotspot switched off after about 6 minutes with the phone in a pocket.** Android's "turn off hotspot when no one is connected" timer was firing while guest phones slept. It is now off during a session, and your own setting is put back afterwards.
- **No device names for iPhones and some other phones.** Phones with a private Wi-Fi address send no name when they join. The app now asks them for their name over mDNS (Bonjour), so an iPhone shows up as, for example, "Amaras iPhone".

## New

- The app asks for notification permission the first time it opens, and again before Shizuku setup. The pairing code is typed into a notification, so you no longer have to switch notifications on in Settings.
