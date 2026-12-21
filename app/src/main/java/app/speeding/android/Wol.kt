package app.speeding.android

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Wake-on-LAN: the "magic packet" (6 bytes FF, then the PC's MAC address 16 times) sent by UDP.
 * At home it goes out to the broadcast address of every Wi-Fi / network the phone is on.
 * From outside the house it is also sent to the home address set in Settings (the router forwards that UDP port to the PC's network).
 */
object Wol {
    private val SEP = Regex("[:\\-. ]")
    private val HEX12 = Regex("^[0-9A-Fa-f]{12}$")

    /** "aa-bb-cc-dd-ee-ff" / "AABBCCDDEEFF" -> "AABBCCDDEEFF", or "" when it is not a MAC address */
    fun clean(s: String): String {
        val c = s.trim().replace(SEP, "")
        return if (HEX12.matches(c)) c.uppercase() else ""
    }

    /** "AABBCCDDEEFF" -> "AA:BB:CC:DD:EE:FF" */
    fun pretty(m: String): String = if (m.length == 12) m.chunked(2).joinToString(":") else ""

    /** "http://home.example.net:9000/" -> ("home.example.net", 9000); the port is null when none was typed */
    fun splitHost(s: String): Pair<String, Int?> {
        val h = s.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        val m = Regex("^([^:]+):(\\d{1,5})$").find(h)
        return if (m != null) Pair(m.groupValues[1], m.groupValues[2].toInt()) else Pair(h, null)
    }

    private fun packet(mac: String): ByteArray {
        val m = ByteArray(6) { mac.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val p = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) p[i] = 0xFF.toByte()
        for (i in 0 until 16) System.arraycopy(m, 0, p, 6 + i * 6, 6)
        return p
    }

    private fun send(s: DatagramSocket, data: ByteArray, to: InetAddress, port: Int): Boolean =
        try {
            s.send(DatagramPacket(data, data.size, to, port))
            true
        } catch (e: Exception) {
            false
        }

    /** sends the signal; returns the message key for the screen: wakesent | wakenomac | wakefail */
    fun wake(): String {
        val mac = Store.wolMac
        if (mac.length != 12) return "wakenomac"
        val data = packet(mac)
        var ok = 0
        try {
            DatagramSocket().use { s ->
                s.broadcast = true
                val targets = LinkedHashSet<InetAddress>()
                try {
                    targets.add(InetAddress.getByName("255.255.255.255"))
                    for (ni in NetworkInterface.getNetworkInterfaces()) {
                        if (!ni.isUp || ni.isLoopback) continue
                        for (ia in ni.interfaceAddresses) ia.broadcast?.let { targets.add(it) }
                    }
                } catch (e: Exception) {
                    // keep what was found
                }
                for (t in targets) for (port in intArrayOf(9, 7)) if (send(s, data, t, port)) ok++
                val host = Store.wolHost
                if (host.isNotEmpty()) {
                    try {
                        val a = InetAddress.getByName(host)
                        if (send(s, data, a, Store.wolPort)) ok++
                    } catch (e: Exception) {
                        // the home address does not resolve (no internet?)
                    }
                }
            }
        } catch (e: Exception) {
            return "wakefail"
        }
        return if (ok > 0) "wakesent" else "wakefail"
    }
}
