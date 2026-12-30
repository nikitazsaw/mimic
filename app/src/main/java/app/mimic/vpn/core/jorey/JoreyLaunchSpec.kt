package app.mimic.vpn.core.jorey

/** Готовая командная строка, окружение и stdin-строка для запуска ядра Jorey. */
data class JoreyLaunchSpec(
    val argv: List<String>,
    val env: Map<String, String>,
    val stdinLine: String,
) {
    companion object {
        fun build(
            config: JoreyConfig,
            handoffName: String,
            binaryPath: String,
            nativeLibraryDir: String,
        ): JoreyLaunchSpec = JoreyLaunchSpec(
            argv = listOf(binaryPath, handoffName),
            env = linkedMapOf("LD_LIBRARY_PATH" to nativeLibraryDir),
            // Ссылка содержит секреты (psk, seed): только stdin, не argv и не логи.
            stdinLine = JoreyConfigCodec.toLink(config) + "\n",
        )
    }
}
