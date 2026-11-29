package app.viewonce.wifi.hotspot.shizuku;

// Runs inside a Shizuku UserService (shell or root UID). All config travels as JSON strings so the
// AIDL surface stays stable across Android versions.
interface IPrivilegedService {
    // Reserved by Shizuku: called when the service is unbound with remove=true.
    void destroy() = 16777114;

    int uid() = 1;

    // Runs `sh -c command`. Returns stdout+stderr, last line "__exit=<code>".
    String exec(String command) = 2;

    // JSON {ssid, passphrase, security, maxClients, blocked:[mac]} or "error:<message>".
    String readSoftApConfig() = 3;

    // Takes the same JSON. Returns "" on success or an error message.
    String applySoftApConfig(String json) = 4;

    // Starts/stops Wi-Fi tethering through the tethering service. "" on success or an error.
    String startTethering() = 5;
    String stopTethering() = 6;
}
