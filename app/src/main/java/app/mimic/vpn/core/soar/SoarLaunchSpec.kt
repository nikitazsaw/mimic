package app.mimic.vpn.core.soar

/** Готовая командная строка запуска ядра Soar (`libsoar.so --rawline-config`). */
object SoarLaunchSpec {
    const val BINARY_NAME = "libsoar.so"
    const val CONFIG_FLAG = "--rawline-config"
    const val MIN_API = 24

    fun build(binaryPath: String, configPath: String): List<String> =
        listOf(binaryPath, CONFIG_FLAG, configPath)
}
