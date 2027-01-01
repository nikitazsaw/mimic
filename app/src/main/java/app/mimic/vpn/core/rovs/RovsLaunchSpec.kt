package app.mimic.vpn.core.rovs

import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsProvider
import org.json.JSONObject
import java.util.Base64

/** Готовая командная строка и окружение для запуска ядра RoVS. */
data class RovsLaunchSpec(
    val argv: List<String>,
    val env: Map<String, String>,
) {
    companion object {
        const val VK_JS_BOOTSTRAP_PREFIX = "VK_JS_BOOTSTRAP:"

        /**
         * Строка stdin для режима auto_js: ядро RoVS читает её первой строкой
         * (`VK_JS_BOOTSTRAP:<base64(json{"token":...})>`) и без неё не стартует.
         * Токен не попадает в argv и логи.
         */
        fun vkJsBootstrapLine(token: String): String {
            val json = JSONObject().put("token", token).toString()
            val encoded = Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))
            return VK_JS_BOOTSTRAP_PREFIX + encoded
        }

        fun build(
            config: RovsConfig,
            handoffName: String,
            binaryPath: String,
            nativeLibraryDir: String,
        ): RovsLaunchSpec {
            val args = mutableListOf<String>()
            args += binaryPath
            args += listOf("--peer", config.peerAddress())
            args += listOf("--provider", config.provider.wire)
            args += listOf("-n", config.normalizedWorkers().toString())
            args += listOf("--tun-uds", handoffName)
            args += listOf("--vk-hash-mode", config.effectiveVkHashMode().wire)
            args += listOf("--vk-auth-mode", config.effectiveVkAuthMode().wire)
            args += listOf("--obfs", config.obfs.wire)
            args += listOf("--turn-transport", config.turnTransport.wire)
            args += listOf("--srtp-mode", config.srtpMode.wire)
            args += listOf("--fingerprint", config.fingerprint.wire)
            if (config.clientIds.isNotBlank()) {
                args += listOf("--client-ids", config.clientIds.trim())
            }
            args += listOf("--captcha-mode", config.captchaMode.wire)

            val hashes = config.effectiveHashes()
            if (config.provider == RovsProvider.VK_CALLS && hashes.isNotEmpty()) {
                args += listOf("--vk", hashes.joinToString(","))
            }

            config.turnHost?.takeIf { it.isNotBlank() }?.let { args += listOf("--turn", it.trim()) }
            config.turnPort?.let { args += listOf("--port", it.toString()) }
            config.customTurnIps?.takeIf { it.isNotBlank() }?.let {
                args += listOf("--custom-turn-ips", it.trim())
            }

            if (config.domainRouting.active) {
                args += "--domain-routing"
                if (config.domainRouting.whitelist) {
                    args += "--domain-whitelist"
                } else {
                    if (config.domainRouting.excludeRuZones) args += "--exclude-ru-zones"
                    if (config.domainRouting.templateDomains) args += "--template-domains"
                }
                config.domainRouting.domainFiles
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { file -> args += listOf("--domains-file", file) }
                if (config.domainRouting.directDomains.isNotBlank()) {
                    args += listOf("--direct-domains", config.domainRouting.directDomains.trim())
                }
            }

            if (config.ipRouting.active) {
                args += "--ip-routing"
                if (config.ipRouting.whitelist) args += "--ip-whitelist"
                if (config.ipRouting.directIps.isNotBlank()) {
                    args += listOf("--direct-ips", config.ipRouting.directIps.trim())
                }
            }

            config.generationId?.takeIf { it > 0 }?.let { args += listOf("--gen", it.toString()) }
            config.sessionSalt?.takeIf { it.isNotBlank() }?.let { args += listOf("--salt", it.trim()) }

            val env = linkedMapOf(
                "ROVS_PASSWORD" to config.password,
                "ROVS_EVENTS" to "1",
                "RAYON_NUM_THREADS" to "2",
                "LD_LIBRARY_PATH" to nativeLibraryDir,
            )
            return RovsLaunchSpec(argv = args, env = env)
        }
    }
}
