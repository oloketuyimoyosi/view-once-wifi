# View-Once Wi-Fi v1.3.1

Fixes setup on Xiaomi/Redmi phones with HyperOS 2 (Android 15), found while testing v1.3.0.

## Fixed
- **"Paired! But Wireless debugging didn't accept the connection."** Some phones never announce Wireless debugging's connection port on the network, so the app couldn't find it after pairing. The app now finds the port itself by checking the phone's own open ports, then remembers it.
- **"The helper didn't start."** On some phones the helper was stopped the moment it launched. Those phones have no working `nohup` command, and their shell stops everything it started as soon as it exits. The helper now starts without `nohup`, and the start command waits two seconds so the helper fully detaches first.

## Notes
- If your phone doesn't announce the port, setup can take about 20 seconds.
- Version code 5.
