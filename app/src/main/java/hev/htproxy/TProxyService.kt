package hev.htproxy

/**
 * Привязка к нативному туннелю hev-socks5-tunnel (AAR 2.21.0, JNI-контракт
 * без переопределений: пакет hev.htproxy, класс TProxyService).
 *
 * `TProxyStartService` запускает рабочий поток внутри библиотеки и возвращается
 * сразу; туннель читает TUN через переданный fd и перенаправляет трафик в
 * SOCKS5 из YAML-конфига. Остановка — [TProxyStopService], она дожидается
 * завершения рабочего потока.
 */
class TProxyService private constructor() {
    companion object {
        init {
            System.loadLibrary("hev-socks5-tunnel")
        }

        /** Запускает туннель: конфиг YAML по пути [configPath], TUN fd [fd]. */
        @JvmStatic
        external fun TProxyStartService(configPath: String, fd: Int): Boolean

        /** Останавливает туннель и дожидается рабочего потока. */
        @JvmStatic
        external fun TProxyStopService(): Boolean

        /** Работает ли туннель сейчас. */
        @JvmStatic
        external fun TProxyIsRunning(): Boolean

        /** [txPackets, txBytes, rxPackets, rxBytes]. */
        @JvmStatic
        external fun TProxyGetStats(): LongArray
    }
}
