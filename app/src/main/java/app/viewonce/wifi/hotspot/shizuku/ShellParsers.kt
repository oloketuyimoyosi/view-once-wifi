package app.viewonce.wifi.hotspot.shizuku

/** Pure parsers for shell output, kept free of Android types so they are unit-testable. */
object ShellParsers {

    data class Neighbor(val ip: String, val mac: String, val state: String)
    data class Ipv4Addr(val iface: String, val ip: String, val prefix: Int)

    private val macRegex = Regex("^[0-9a-fA-F]{2}(:[0-9a-fA-F]{2}){5}$")

    /**
     * Parses `ip neigh show [dev X]` lines such as:
     *   192.168.43.120 lladdr 3e:91:5a:20:7c:11 STALE
     *   192.168.43.77 dev ap0 lladdr a2:44:0b:9e:31:c8 REACHABLE
     *   192.168.43.9 dev ap0 FAILED
     */
    fun parseIpNeigh(output: String): List<Neighbor> = output.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("__exit=") }
        .mapNotNull { line ->
            val parts = line.split(Regex("\\s+"))
            val ip = parts.firstOrNull() ?: return@mapNotNull null
            if (ip.contains(':')) return@mapNotNull null // skip IPv6 neighbours
            val idx = parts.indexOf("lladdr")
            if (idx < 0 || idx + 1 >= parts.size) return@mapNotNull null
            val mac = parts[idx + 1]
            if (!macRegex.matches(mac)) return@mapNotNull null
            Neighbor(ip, mac.lowercase(), parts.last().uppercase())
        }
        .toList()

    /** Neighbour states that mean "probably still associated". STALE needs a ping to confirm. */
    fun isPresent(state: String) = state in setOf("REACHABLE", "DELAY", "PROBE", "PERMANENT", "NOARP")

    /** Parses `ip -4 -o addr show` lines: "23: ap0    inet 192.168.43.1/24 brd ... scope global ap0". */
    fun parseIpv4Addrs(output: String): List<Ipv4Addr> = output.lineSequence()
        .mapNotNull { line ->
            val m = Regex("^\\d+:\\s+(\\S+)\\s+inet\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)/(\\d+)").find(line.trim())
                ?: return@mapNotNull null
            Ipv4Addr(m.groupValues[1].substringBefore('@'), m.groupValues[2], m.groupValues[3].toInt())
        }
        .toList()

    private val knownApNames = listOf("ap0", "swlan0", "softap0", "wlan1", "wlan2", "ap_br_wlan2", "wigig0")
    private val excludedPrefixes = listOf("lo", "rmnet", "ccmni", "v4-", "tun", "dummy", "ipsec", "r_rmnet", "seth", "clat")

    private fun isPrivate(ip: String): Boolean =
        ip.startsWith("192.168.") || ip.startsWith("10.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(ip)

    /**
     * Picks the hotspot interface. Prefers an interface that appeared after enabling the hotspot,
     * then well-known AP names, then any private-subnet interface that isn't the station (wlan0).
     */
    fun pickHotspotInterface(addrs: List<Ipv4Addr>, before: Set<String> = emptySet()): String? {
        val candidates = addrs.filter { a ->
            excludedPrefixes.none { a.iface.startsWith(it) } && isPrivate(a.ip)
        }
        if (before.isNotEmpty()) {
            candidates.firstOrNull { it.iface !in before }?.let { return it.iface }
        }
        for (name in knownApNames) candidates.firstOrNull { it.iface == name }?.let { return it.iface }
        // A gateway-looking address (x.x.x.1) on a non-station interface is a strong signal.
        candidates.firstOrNull { it.iface != "wlan0" && it.ip.endsWith(".1") }?.let { return it.iface }
        return candidates.firstOrNull { it.iface != "wlan0" }?.iface
    }

    /** Splits exec() output into body and exit code. */
    fun splitExit(output: String): Pair<String, Int> {
        val idx = output.lastIndexOf("__exit=")
        if (idx < 0) return output to -1
        val code = output.substring(idx + 7).trim().toIntOrNull() ?: -1
        return output.substring(0, idx).trimEnd() to code
    }

    /** Sums the two numbers printed by `cat rx_bytes tx_bytes`. */
    fun sumCounters(output: String): Long? {
        val nums = splitExit(output).first.lineSequence().mapNotNull { it.trim().toLongOrNull() }.toList()
        return if (nums.size >= 2) nums[0] + nums[1] else null
    }

    /** rx+tx bytes for [iface] from /proc/net/dev ("  wlan1: rxBytes rxPackets ... txBytes ..."). */
    fun parseProcNetDev(output: String, iface: String): Long? {
        val line = output.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("$iface:") } ?: return null
        val f = line.substringAfter(':').trim().split(Regex("\\s+"))
        if (f.size < 9) return null
        val rx = f[0].toLongOrNull() ?: return null
        val tx = f[8].toLongOrNull() ?: return null
        return rx + tx
    }

    /** Quotes a string for safe use inside `sh -c`. */
    fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
