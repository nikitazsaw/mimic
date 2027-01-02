package app.mimic.vpn.core.tots

import org.json.JSONObject

object TotsDefaults {
    const val WORKERS = 10
}

/** Два варианта интеграции ToTS в Mimic. */
enum class TotsVariant(val id: String) {
    WB_CHAT("wb-chat"),
    VK_WORKSPACE_MAX("vk-workspace-max"),
}

/**
 * Эффективный конфиг для запуска ядра: та же схема `ConnectionConfig`, что и
 * в ссылке, но только с провайдерами выбранного варианта и клиентскими
 * данными Mimic (группа MAX). [uri] — готовый `tots://` для `--config`.
 */
data class TotsEffectiveConfig(
    val variant: TotsVariant,
    val link: TotsLink,
    val uri: String,
    val providers: List<String>,
    val weights: Map<String, Int>,
    val primaryProvider: String,
    val wbClientUserId: String? = null,
    val maxGroupId: String? = null,
) {
    val mtu: Int get() = link.mtu
    val virtualIpv4: String get() = link.virtualIpv4
    val needsWbSession: Boolean get() = variant == TotsVariant.WB_CHAT
    val needsMaxTurn: Boolean get() = "max" in providers
}

object TotsMaxGroup {
    val GROUP_ID_REGEX = Regex("^-[0-9]{1,19}$")

    /** Принимает `-<цифры>` или `https://web.max.ru/-<цифры>`; иначе null. */
    fun normalize(raw: String?): String? {
        var value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.startsWith("https://web.max.ru/")) {
            value = value.removePrefix("https://web.max.ru/").trimEnd('/')
        }
        return value.takeIf { GROUP_ID_REGEX.matches(it) }
    }
}

object TotsEffectiveConfigBuilder {

    private const val PROVIDER_WB_CHAT = "wb-chat"
    private const val PROVIDER_WORKSPACE = "vk-workspace"
    private const val PROVIDER_MAX = "max"

    private val ID_REGEX = Regex("^[A-Za-z0-9_.:-]{1,256}$")

    @Throws(TotsLinkException::class)
    fun build(
        link: TotsLink,
        variant: TotsVariant,
        maxGroupId: String? = null,
        weights: Map<String, Int>? = null,
    ): TotsEffectiveConfig = when (variant) {
        TotsVariant.WB_CHAT -> buildWbChat(link)
        TotsVariant.VK_WORKSPACE_MAX -> buildWorkspaceMax(link, maxGroupId, weights)
    }

    private fun buildWbChat(link: TotsLink): TotsEffectiveConfig {
        val wbData = link.providerData.optJSONObject(PROVIDER_WB_CHAT)
            ?: throw TotsLinkException(TotsErrorMessages.NO_WB_CHAT_PROVIDER)
        val clientId = TotsProviderData.string(wbData, "client_user_id")
        val serverId = TotsProviderData.string(wbData, "server_user_id")
        if (clientId == null || serverId == null || clientId == serverId ||
            !ID_REGEX.matches(clientId) || !ID_REGEX.matches(serverId)
        ) {
            throw TotsLinkException(TotsErrorMessages.WB_CHAT_ACCOUNTS)
        }
        val effectiveData = JSONObject(wbData.toString())
        val effectiveLink = link.copy(
            provider = PROVIDER_WB_CHAT,
            providerData = JSONObject().put(PROVIDER_WB_CHAT, effectiveData),
        )
        return TotsEffectiveConfig(
            variant = TotsVariant.WB_CHAT,
            link = effectiveLink,
            uri = effectiveLink.encodeUri(),
            providers = listOf(PROVIDER_WB_CHAT),
            weights = mapOf(PROVIDER_WB_CHAT to 100),
            primaryProvider = PROVIDER_WB_CHAT,
            wbClientUserId = clientId,
        )
    }

    private fun buildWorkspaceMax(
        link: TotsLink,
        maxGroupId: String?,
        weights: Map<String, Int>?,
    ): TotsEffectiveConfig {
        val hasWorkspace = link.providerData.optJSONObject(PROVIDER_WORKSPACE) != null
        val hasMax = link.providerData.optJSONObject(PROVIDER_MAX) != null
        if (!hasWorkspace && !hasMax) throw TotsLinkException(TotsErrorMessages.NO_WORKSPACE_PROVIDERS)

        val effectiveData = JSONObject()
        val providers = mutableListOf<String>()
        if (hasWorkspace) {
            effectiveData.put(PROVIDER_WORKSPACE, JSONObject())
            providers.add(PROVIDER_WORKSPACE)
        }
        var groupId: String? = null
        if (hasMax) {
            val normalized = TotsMaxGroup.normalize(maxGroupId)
                ?: throw TotsLinkException(TotsErrorMessages.MAX_NOT_BOUND)
            groupId = normalized
            effectiveData.put(PROVIDER_MAX, JSONObject().put("group_id", normalized))
            providers.add(PROVIDER_MAX)
        }

        val primary = if (link.provider in providers) {
            link.provider
        } else if (hasWorkspace) {
            PROVIDER_WORKSPACE
        } else {
            PROVIDER_MAX
        }

        val effectiveWeights = resolveWeights(providers, weights)
        val effectiveLink = link.copy(provider = primary, providerData = effectiveData)
        return TotsEffectiveConfig(
            variant = TotsVariant.VK_WORKSPACE_MAX,
            link = effectiveLink,
            uri = effectiveLink.encodeUri(),
            providers = providers,
            weights = effectiveWeights,
            primaryProvider = primary,
            maxGroupId = groupId,
        )
    }

    @Throws(TotsLinkException::class)
    private fun resolveWeights(providers: List<String>, requested: Map<String, Int>?): Map<String, Int> {
        if (providers.size == 1) {
            val only = providers.first()
            if (requested != null) {
                if (requested.keys.any { it != only }) throw TotsLinkException(TotsErrorMessages.WEIGHTS_PROVIDER)
                requested[only]?.let { weight ->
                    if (weight != 100) throw TotsLinkException(TotsErrorMessages.WEIGHTS_SUM)
                }
            }
            return mapOf(only to 100)
        }
        if (requested == null) return mapOf(PROVIDER_WORKSPACE to 50, PROVIDER_MAX to 50)
        if (requested.keys.any { it !in providers }) {
            throw TotsLinkException(TotsErrorMessages.WEIGHTS_PROVIDER)
        }
        val total = providers.sumOf { requested[it] ?: 0 }
        if (total != 100) throw TotsLinkException(TotsErrorMessages.WEIGHTS_SUM)
        if (providers.any { (requested[it] ?: 0) < 0 || (requested[it] ?: 0) > 100 }) {
            throw TotsLinkException(TotsErrorMessages.WEIGHTS_SUM)
        }
        return providers.associateWith { requested[it] ?: 0 }
    }
}
