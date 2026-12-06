# View-Once Wi-Fi v1.3.4

## Fixed
- **Asked for a new pairing code even though the app was already paired.** Some phones have dozens of open local ports and the app only tried a few of them to find Wireless debugging, so it often missed it and asked to pair again. It now asks each port a quick ADB "hello" and connects only to the one that answers like Wireless debugging.
- **Already paired but Wireless debugging is off?** Setup now says "Switch Wireless debugging back on" and carries on by itself once you do, instead of asking for a code. A "Pair again with a code" link is there if you removed the app from "Paired devices".
- **Auto-restart when Wireless debugging reads "on" but isn't running** (e.g. after USB debugging was switched off): the app now switches it off and on again by itself.

## Changed
- **USB debugging is now part of the instructions.** On many phones (Xiaomi, Redmi, Tecno and others), full control stops when Wi-Fi goes off unless USB debugging is on. Wireless debugging switches off whenever Wi-Fi drops, and no app can avoid that without root. Setup now asks you to switch USB debugging on, and the finished screen shows a reminder with a button when it's off. Some banking apps won't open while it's on: switch it off when you need them, and full control comes back by itself the next time you're on Wi-Fi.
- On some phones (e.g. Redmi 10C), switching USB debugging on or off also restarts the phone's debugging service, which briefly stops full control; it comes back by itself on Wi-Fi.

## Notes
- Version code 8.
