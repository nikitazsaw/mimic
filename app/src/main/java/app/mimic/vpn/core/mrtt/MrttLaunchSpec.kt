package app.mimic.vpn.core.mrtt

/** Готовая командная строка и окружение запуска `libmrtt.so`. */
data class MrttLaunchSpec(
    val argv: List<String>,
    val env: Map<String, String>,
    /** Аргументы с секретами, скрытые в логах (в MRTT их нет: пароль только в config.json). */
    val redactedArgs: List<String> = argv,
) {
    companion object {
        const val MODE_RAWTUN = "rawtun"

        /**
         * Режим rawtun: ядро само читает TUN (gVisor netstack) и слушает
         * `tun-fd-sock`, приложение подключается и передаёт fd (SCM_RIGHTS).
         */
        fun build(
            binaryPath: String,
            configPath: String,
            tunFdSocketName: String,
            sessionDirectory: String,
        ): MrttLaunchSpec = MrttLaunchSpec(
            argv = listOf(
                binaryPath,
                "-config=$configPath",
                "-mode=$MODE_RAWTUN",
                "-tun-fd-sock=$tunFdSocketName",
            ),
            env = mapOf(
                "MRTT_DIAGNOSTICS" to "1",
                "TMPDIR" to sessionDirectory,
            ),
        )
    }
}
