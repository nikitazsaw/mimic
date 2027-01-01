package app.mimic.vpn.core.vpn

/**
 * Чистая логика опорной сети VPN по образцу Rawline (bg/VpnService.kt
 * updateUnderlyingNetwork + utils/DefaultNetworkListener.kt).
 *
 * Android привязывает VPN к сети, через которую ходит его upstream. Если не
 * сообщать системе актуальную опорную сеть ([android.net.VpnService.Builder.setUnderlyingNetworks]
 * и [android.net.VpnService.setUnderlyingNetworks]), то после переключения
 * Wi-Fi ↔ мобильный интернет VPN остаётся привязанным к исчезнувшей сети:
 * система считает его сетью без интернета, и трафик приложений перестаёт ходить.
 *
 * [UnderlyingNetworkTracker] хранит последнюю известную опорную сеть и решает,
 * какое обновление нужно применить:
 *  - новая сеть → [UnderlyingNetworkUpdate.Set] (`setUnderlyingNetworks(arrayOf(network))`);
 *  - потеря текущей сети → [UnderlyingNetworkUpdate.Clear] (`setUnderlyingNetworks(null)`);
 *  - повторное событие о той же сети или запоздалая потеря старой сети →
 *    [UnderlyingNetworkUpdate.Unchanged], чтобы не сбросить уже переключившийся VPN.
 */
class UnderlyingNetworkTracker<T : Any> {

    private var current: T? = null

    @Synchronized
    fun current(): T? = current

    /** Сеть стала доступна (onAvailable). */
    @Synchronized
    fun onAvailable(network: T): UnderlyingNetworkUpdate<T> {
        if (current == network) return UnderlyingNetworkUpdate.Unchanged
        current = network
        return UnderlyingNetworkUpdate.Set(network)
    }

    /** Сеть потеряна (onLost). Сбрасываем, только если это текущая опорная сеть. */
    @Synchronized
    fun onLost(network: T): UnderlyingNetworkUpdate<T> {
        if (current != network) return UnderlyingNetworkUpdate.Unchanged
        current = null
        return UnderlyingNetworkUpdate.Clear
    }

    /** Полный сброс состояния (например, при остановке сервиса). */
    @Synchronized
    fun reset(): UnderlyingNetworkUpdate<T> {
        if (current == null) return UnderlyingNetworkUpdate.Unchanged
        current = null
        return UnderlyingNetworkUpdate.Clear
    }
}

sealed interface UnderlyingNetworkUpdate<out T : Any> {
    /** Передать в `setUnderlyingNetworks(arrayOf(network))`. */
    data class Set<T : Any>(val network: T) : UnderlyingNetworkUpdate<T>

    /** Передать в `setUnderlyingNetworks(null)` — VPN следует за системной сетью по умолчанию. */
    data object Clear : UnderlyingNetworkUpdate<Nothing>

    /** Ничего не менять. */
    data object Unchanged : UnderlyingNetworkUpdate<Nothing>
}

/**
 * Можно ли считать сеть из NetworkCallback опорной для VPN. VPN-сеть (в том
 * числе собственный TUN, который registerDefaultNetworkCallback отдаёт начиная
 * с Android 9) опорной быть не может: `setUnderlyingNetworks(arrayOf(vpn))`
 * замкнул бы VPN сам на себя.
 */
fun isUnderlyingNetworkCandidate(
    hasInternet: Boolean,
    hasNotVpnCapability: Boolean,
    isVpnTransport: Boolean,
): Boolean = hasInternet && hasNotVpnCapability && !isVpnTransport
