package app.mimic.vpn.core.mrtt

/** Готовая командная строка и окружение запуска `libmrtt.so`. */
data class MrttLaunchSpec(
    val argv: List<String>,
    val env: Map<String, String>,
    /** Аргументы с секретами, скрытые в логах (в MRTT их нет: пароль только в config.json). */
    val redactedArgs: List<String> = argv,
) {
    companion object {
        const val CONFIG_FLAG = "-config"

        /**
         * Как в референсе (CarrierKind.MRTT): `libmrtt.so -config <файл>`, ядро
         * поднимает локальный SOCKS5 (`listen`/`socks`/`socks_user`/`socks_pass`
         * в конфиге), TUN обслуживает SocksTunBridge.
         */
        fun build(
            binaryPath: String,
            configPath: String,
            sessionDirectory: String,
        ): MrttLaunchSpec = MrttLaunchSpec(
            argv = listOf(binaryPath, CONFIG_FLAG, configPath),
            env = mapOf(
                "XDG_CACHE_HOME" to sessionDirectory,
                "MRTT_DIAGNOSTICS" to "1",
                "TMPDIR" to sessionDirectory,
            ),
        )
    }
}
