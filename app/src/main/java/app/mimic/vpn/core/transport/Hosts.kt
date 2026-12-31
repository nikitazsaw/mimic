package app.mimic.vpn.core.transport

/** Адрес хоста с портом в том виде, в каком его ждут ядра: IPv6 в квадратных скобках. */
object Hosts {
    fun displayAddress(host: String, port: Int): String {
        val h = host.trim().removeSurrounding("[", "]")
        return if (h.contains(':')) "[$h]:$port" else "$h:$port"
    }
}
