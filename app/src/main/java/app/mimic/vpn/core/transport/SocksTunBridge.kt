package app.mimic.vpn.core.transport

import android.content.Context
import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.vpn.VpnStatusStore
import hev.htproxy.TProxyService
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Мост «TUN → SOCKS5» на нативном hev-socks5-tunnel (AAR 2.21.0, MIT).
 *
 * Нужен протоколам, чьё ядро поднимает локальный SOCKS5 (WDTT Plus, Soar,
 * qWDTT/CSQTT в режиме моста): он получает TUN fd, созданный VpnService,
 * и перенаправляет TCP-сессии и UDP-датаграммы в SOCKS5 ядра.
 *
 * Вызовы JNI блокируются только на старте/остановке; состояние гонок
 * защищено [started] (одновременный старт/стоп запрещены).
 */
class SocksTunBridge(
    private val context: Context,
    private val tunFd: ParcelFileDescriptor,
    private val mtu: Int,
    private val ipv4: String,
    private val socksAddress: String = "127.0.0.1",
    private val socksPort: Int,
    private val socksUser: String,
    private val socksPassword: String,
    private val udpMode: String = "udp",
    private val mapDns: Boolean = true,
    private val logs: LogRepository?,
    private val tag: String = "SOCKS-TUN",
    private val protocol: Protocol? = null,
    private val statsIntervalMs: Long = 1_000L,
) : Closeable {

    private val started = AtomicBoolean(false)
    private var fdNumber: Int = -1
    private var configFile: File? = null
    @Volatile
    private var statsThread: Thread? = null

    /** Запускает туннель; возвращается после запуска рабочего потока. */
    @Throws(IOException::class)
    fun start() {
        if (!started.compareAndSet(false, true)) {
            throw IOException("Мост TUN→SOCKS уже запущен")
        }
        val config = File(context.cacheDir, "hev/bridge-${UUID.randomUUID()}.yaml")
        try {
            config.parentFile?.mkdirs()
            config.writeText(buildYaml(), Charsets.UTF_8)
            configFile = config
            fdNumber = tunFd.detachFd()
            val ok = TProxyService.TProxyStartService(config.absolutePath, fdNumber)
            if (!ok) {
                runCatching { config.delete() }
                configFile = null
                throw IOException("Не удалось запустить мост TUN→SOCKS")
            }
            val dns = if (mapDns) ", DNS mapdns $MAPDNS_NETWORK/$MAPDNS_NETMASK" else ""
            logs?.log(tag, "Мост TUN→SOCKS запущен (SOCKS $socksAddress:$socksPort, MTU $mtu$dns)")
            startStatsReporter()
        } catch (e: Throwable) {
            started.set(false)
            if (fdNumber >= 0) {
                runCatching { ParcelFileDescriptor.adoptFd(fdNumber).close() }
                fdNumber = -1
            }
            throw IOException(e.message ?: "Мост TUN→SOCKS не запустился", e)
        }
    }

    /** Останавливает туннель и закрывает TUN fd. */
    override fun close() {
        if (!started.compareAndSet(true, false)) return
        stopStatsReporter()
        runCatching { TProxyService.TProxyStopService() }
        if (fdNumber >= 0) {
            runCatching { ParcelFileDescriptor.adoptFd(fdNumber).close() }
            fdNumber = -1
        }
        configFile?.let { file -> runCatching { file.delete() } }
        configFile = null
    }

    /** Счётчики туннеля: [txPackets, txBytes, rxPackets, rxBytes]. */
    fun stats(): LongArray = runCatching { TProxyService.TProxyGetStats() }.getOrDefault(LongArray(4))

    /**
     * Публикует счётчики моста в [VpnStatusStore] раз в [statsIntervalMs] мс.
     * tx — пакеты из TUN в SOCKS (отдано), rx — из SOCKS в TUN (принято).
     */
    private fun startStatsReporter() {
        val proto = protocol ?: return
        val thread = Thread({
            while (started.get() && !Thread.currentThread().isInterrupted) {
                val s = parseBridgeStats(stats())
                VpnStatusStore.updateTraffic(
                    protocol = proto,
                    active = 0,
                    bytesUp = s.txBytes,
                    bytesDown = s.rxBytes,
                )
                try {
                    Thread.sleep(statsIntervalMs)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "mimic-bridge-stats-$tag")
        thread.isDaemon = true
        statsThread = thread
        thread.start()
    }

    private fun stopStatsReporter() {
        val thread = statsThread ?: return
        statsThread = null
        runCatching { thread.interrupt() }
        runCatching { thread.join(1_000L) }
    }

    fun isRunning(): Boolean = runCatching { TProxyService.TProxyIsRunning() }.getOrDefault(false)

    /** Разобранные счётчики hev: tx — из TUN в SOCKS (отдано), rx — из SOCKS в TUN (принято). */
    internal data class BridgeStats(
        val txPackets: Long = 0L,
        val txBytes: Long = 0L,
        val rxPackets: Long = 0L,
        val rxBytes: Long = 0L,
    )

    private fun buildYaml(): String = buildBridgeYaml(
        mtu = mtu,
        ipv4 = ipv4,
        socksAddress = socksAddress,
        socksPort = socksPort,
        socksUser = socksUser,
        socksPassword = socksPassword,
        udpMode = udpMode,
        mapDns = mapDns,
    )
}

/**
 * DNS-адрес, который приложениям выдаёт TUN ([TunConfig.DEFAULT_DNS_PRIMARY]):
 * запросы к нему на порт 53 перехватывает mapdns в hev.
 */
internal const val MAPDNS_ADDRESS = TunConfig.DEFAULT_DNS_PRIMARY
internal const val MAPDNS_PORT = 53

/** Диапазон синтетических адресов mapdns (fake-IP): 198.18.0.0/16, как fakeip у Rawline (198.18.0.0/15). */
internal const val MAPDNS_NETWORK = "198.18.0.0"
internal const val MAPDNS_NETMASK = "255.255.0.0"
internal const val MAPDNS_CACHE_SIZE = 4096

/**
 * YAML-конфиг моста hev-socks5-tunnel (2.21.0). Вынесен из [SocksTunBridge],
 * чтобы проверяться JVM-тестами без Android.
 *
 * `mapdns` (hev-mapped-dns.c): hev сам отвечает на UDP DNS-запросы приложений
 * к [MAPDNS_ADDRESS]:[MAPDNS_PORT] синтетическим адресом из
 * [MAPDNS_NETWORK]/[MAPDNS_NETMASK] и запоминает имя; когда приложение
 * открывает соединение на такой адрес, hev отправляет в SOCKS5 CONNECT не IP,
 * а имя хоста (`hev_socks5_addr_from_lwip` → `hev_mapped_dns_lookup`), и имя
 * резолвит ядро внутри туннеля. Это повторяет hijack-DNS Rawline и убирает
 * зависимость от UDP через SOCKS5: без mapdns DNS-запросы шли в UDP ASSOCIATE,
 * и когда ядро их не обслуживало, новые соединения умирали после первых
 * загрузок («1.7 МБ и стоп»). AAAA-запросы получают пустой ответ без ошибки —
 * приложения сразу берут IPv4.
 */
internal fun buildBridgeYaml(
    mtu: Int,
    ipv4: String,
    socksAddress: String,
    socksPort: Int,
    socksUser: String,
    socksPassword: String,
    udpMode: String,
    mapDns: Boolean,
): String {
    val yaml = StringBuilder()
    yaml.append("tunnel:\n")
    yaml.append("  name: fd\n")
    yaml.append("  mtu: $mtu\n")
    yaml.append("  ipv4: $ipv4\n")
    yaml.append("  icmp: off\n")
    yaml.append("socks5:\n")
    yaml.append("  port: $socksPort\n")
    yaml.append("  address: $socksAddress\n")
    yaml.append("  udp: $udpMode\n")
    // hev-config.c отвергает конфиг целиком, если задан только один из пары
    // username/password ("Must be set both socks5 username and password!"),
    // поэтому пишем пару только когда оба непустые.
    if (socksUser.isNotEmpty() && socksPassword.isNotEmpty()) {
        yaml.append("  username: ").append(yamlScalar(socksUser)).append('\n')
        yaml.append("  password: ").append(yamlScalar(socksPassword)).append('\n')
    }
    if (mapDns) {
        yaml.append("mapdns:\n")
        yaml.append("  address: $MAPDNS_ADDRESS\n")
        yaml.append("  port: $MAPDNS_PORT\n")
        yaml.append("  network: $MAPDNS_NETWORK\n")
        yaml.append("  netmask: $MAPDNS_NETMASK\n")
        yaml.append("  cache-size: $MAPDNS_CACHE_SIZE\n")
    }
    yaml.append("misc:\n")
    yaml.append("  log-level: warn\n")
    yaml.append("  connect-timeout: 15000\n")
    return yaml.toString()
}

/**
 * YAML-скаляр для строки из настроек (username/password SOCKS5): libyaml
 * разбирает одинарные кавычки с удвоением (`''`), а переводы строк и
 * управляющие символы в одинарном стиле не представимы — такие значения
 * пишутся в двойных кавычках с escape-последовательностями, чтобы конфиг
 * hev не ломался ни при каких логине и пароле.
 */
internal fun yamlScalar(value: String): String {
    val plain = value.none { ch ->
        ch == '\'' || ch == '\n' || ch == '\r' || ch == '\t' || ch.code < 0x20 || ch.code == 0x7F
    }
    if (plain) return "'$value'"
    return buildString(value.length + 2) {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20 || ch.code == 0x7F) {
                    append("\\x").append(ch.code.toString(16).padStart(2, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }
}

/**
 * Сообщение о сбое старта ядра, не открывшего SOCKS-порт. Приоритет:
 * фатальная причина (неверный пароль, капча), затем содержательная строка
 * лога ядра (WRAP_AUTH_TIMEOUT, отказ сервера), затем факт выхода процесса,
 * иначе — понятный таймаут. Сырое сообщение Java-исключения сокета
 * (ECONNREFUSED / connect failed) сюда не попадает и в UI не выводится.
 */
internal fun socksStartupError(
    failure: String?,
    lastCoreErrorLine: String?,
    processExit: Int?,
    processExitedMessage: (Int) -> String,
    timeoutMessage: String,
): String {
    failure?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    lastCoreErrorLine?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    if (processExit != null) return processExitedMessage(processExit)
    return timeoutMessage
}

/** Строка вывода ядра, похожая на причину сбоя (для диагностического сообщения). */
internal fun isCoreProblemLine(line: String): Boolean {
    val lower = line.lowercase()
    return PROBLEM_MARKERS.any { lower.contains(it) }
}

private val PROBLEM_MARKERS = listOf(
    "error", "fatal", "timeout", "timed out", "fail", "refused", "denied",
    "invalid", "wrong", "unreachable", "ошибк", "неверн", "таймаут", "не удал",
)

/** Русское сообщение, когда ядро так и не открыло SOCKS-порт за отведённое время. */
internal const val SOCKS_START_TIMEOUT_MESSAGE =
    "Ядро не подняло туннель: сервер не ответил — проверьте адрес, порт и пароль"

/**
 * Порядок элементов hev TProxyGetStats: [tx_packets, tx_bytes, rx_packets, rx_bytes].
 * Короткий или пустой массив трактуется как нулевые счётчики.
 */
internal fun parseBridgeStats(raw: LongArray?): SocksTunBridge.BridgeStats {
    if (raw == null || raw.size < 4) return SocksTunBridge.BridgeStats()
    return SocksTunBridge.BridgeStats(
        txPackets = raw[0].coerceAtLeast(0L),
        txBytes = raw[1].coerceAtLeast(0L),
        rxPackets = raw[2].coerceAtLeast(0L),
        rxBytes = raw[3].coerceAtLeast(0L),
    )
}
