package app.mimic.vpn.core.qwdtt

/** Готовая командная строка и окружение запуска `libqwdtt.so`. */
data class QwdttLaunchSpec(
    val argv: List<String>,
    val env: Map<String, String>,
    /** Аргументы с секретами, скрытые в логах (в qWDTT секреты только в config.json). */
    val redactedArgv: List<String> = argv,
) {
    companion object {
        const val BINARY_NAME = "libqwdtt.so"
        const val CONFIG_FLAG = "-config"
        const val CSQTT_CONFIG_FLAG = "-csqtt-config"

        /**
         * Запуск qWDTT: режим `-mode rawtun` + `-tun-fd-sock` (abstract UDS),
         * приложение передаёт TUN fd push-handoff'ом
         * ([app.mimic.vpn.core.transport.TunHandoff]).
         */
        fun build(
            binaryPath: String,
            configPath: String,
            tunFdSocketName: String,
            isCsqtt: Boolean = false,
        ): QwdttLaunchSpec {
            val flag = if (isCsqtt) CSQTT_CONFIG_FLAG else CONFIG_FLAG
            return QwdttLaunchSpec(
                argv = listOf(
                    binaryPath,
                    flag,
                    configPath,
                    "-mode=rawtun",
                    "-tun-fd-sock=$tunFdSocketName",
                ),
                env = emptyMap(),
            )
        }
    }
}
