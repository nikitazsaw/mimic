package app.mimic.vpn.core.transport

import android.content.Context
import android.os.ParcelFileDescriptor
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.R
import app.mimic.vpn.core.data.AndroidKeystoreSecretCipher
import app.mimic.vpn.core.data.RovsProfileException
import app.mimic.vpn.core.data.RovsProfileStore
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.mrtt.MrttAdapter
import app.mimic.vpn.core.mrtt.MrttConfig
import app.mimic.vpn.core.mrtt.MrttCoreConfig
import app.mimic.vpn.core.mrtt.MrttErrorMessages
import app.mimic.vpn.core.mrtt.MrttIdentity
import app.mimic.vpn.core.mrtt.MrttLink
import app.mimic.vpn.core.qwdtt.QwdttAdapter
import app.mimic.vpn.core.qwdtt.QwdttConfig
import app.mimic.vpn.core.qwdtt.QwdttCoreConfig
import app.mimic.vpn.core.qwdtt.QwdttErrorMessages
import app.mimic.vpn.core.qwdtt.QwdttLink
import app.mimic.vpn.core.rovs.RovsErrorMessages
import app.mimic.vpn.core.tots.TotsAdapter
import app.mimic.vpn.core.tots.TotsDefaults
import app.mimic.vpn.core.tots.TotsEffectiveConfigBuilder
import app.mimic.vpn.core.tots.TotsErrorMessages
import app.mimic.vpn.core.tots.TotsLinkException
import app.mimic.vpn.core.tots.TotsLinkParser
import app.mimic.vpn.core.tots.TotsVariant
import app.mimic.vpn.core.tots.max.MaxTurnBridge
import app.mimic.vpn.core.tots.wb.WbSessionException
import java.io.IOException

/**
 * Точка расширения для подключения нативных клиентов протоколов.
 *
 * RoVS получает собственный адаптер [RovsAdapter]: TUN для него создаётся
 * после события CONFIG/TUNCONF через [TunProvider], а не заранее. Для остальных
 * протоколов, чьи нативные ядра ещё не подключены, подключение завершается
 * понятной ошибкой: приложение не должно показывать «Защищено», удерживая TUN,
 * через который трафик никуда не уходит.
 */
object TransportFactory {

    /** Подключён ли протокол к реальному транспорту (иначе — ошибка, а не заглушка). */
    fun isImplemented(protocol: Protocol): Boolean = when (protocol) {
        Protocol.ROVS,
        Protocol.TOTS_VB_CHAT,
        Protocol.TOTS_VK_WORKSPACE_MAX,
        Protocol.MRTT,
        Protocol.QWDTT -> true
        else -> false
    }

    fun create(
        context: Context,
        protocol: Protocol,
        tunFd: ParcelFileDescriptor,
        logs: LogRepository,
    ): Transport = when (protocol) {
        Protocol.ROVS -> throw IllegalArgumentException(
            "Для RoVS TUN создаётся после CONFIG; используйте createRovs",
        )

        else -> {
            runCatching { tunFd.close() }
            throw IOException(
                context.getString(
                    R.string.error_protocol_not_ready,
                    context.getString(protocol.titleRes),
                ),
            )
        }
    }

    /**
     * Транспорт ToTS: разбирает `tots://` из профиля, собирает эффективный
     * конфиг варианта, проверяет предпосылки провайдеров (сессия ВБ Чата,
     * привязка и свежий `max-turn.json` для MAX) и возвращает адаптер ядра.
     * Вызывать из фонового потока: ожидание TURN MAX блокирует до 45 с.
     */
    fun createTots(
        context: Context,
        configJson: String?,
        variant: TotsVariant,
        workers: Int = TotsDefaults.WORKERS,
        logs: LogRepository,
        tunProvider: TunProvider,
    ): Transport {
        val app = context.applicationContext as? MimicApplication
            ?: throw IOException(TotsErrorMessages.CORE_START_FAILED)
        val container = app.container
        val link = try {
            TotsLinkParser.parse(configJson)
        } catch (e: TotsLinkException) {
            throw IOException(e.message ?: TotsErrorMessages.LINK_SCHEME, e)
        }
        val effective = try {
            TotsEffectiveConfigBuilder.build(
                link = link,
                variant = variant,
                maxGroupId = container.totsMaxBinding.groupId(),
            )
        } catch (e: TotsLinkException) {
            throw IOException(e.message ?: TotsErrorMessages.NO_WORKSPACE_PROVIDERS, e)
        }

        val wbSessionFile = if (effective.needsWbSession) {
            try {
                container.totsWbSessions.requireFor(effective.wbClientUserId.orEmpty())
            } catch (e: WbSessionException) {
                throw IOException(e.message ?: TotsErrorMessages.WB_SESSION_MISSING, e)
            }
            container.totsWbSessions.file
        } else {
            null
        }

        val maxTurnFile = if (effective.needsMaxTurn) {
            val group = effective.maxGroupId ?: throw IOException(TotsErrorMessages.MAX_NOT_BOUND)
            container.totsMaxBridge.start(group)
            val fresh = container.totsMaxBridge.awaitFresh(group, MaxTurnBridge.AWAIT_TIMEOUT_MS)
            if (fresh.isEmpty()) {
                container.totsMaxBridge.stop()
                throw IOException(TotsErrorMessages.MAX_TURN_NOT_READY)
            }
            container.totsMaxTurn.file
        } else {
            null
        }

        return TotsAdapter(
            context = context,
            config = effective,
            workers = workers,
            logs = logs,
            tunProvider = tunProvider,
            tunConfig = TunConfig.tots(effective.virtualIpv4, effective.mtu),
            wbSessionFile = wbSessionFile,
            maxTurnFile = maxTurnFile,
        )
    }

    fun createRovs(
        context: Context,
        config: String?,
        logs: LogRepository,
        tunProvider: TunProvider,
    ): Transport {
        val app = context.applicationContext as? MimicApplication
        val store = app?.container?.rovsProfiles ?: RovsProfileStore(AndroidKeystoreSecretCipher())
        val rovConfig = try {
            store.decode(config.orEmpty())
        } catch (e: RovsProfileException) {
            throw IOException(e.message ?: RovsErrorMessages.PROFILE_CORRUPT, e)
        }
        return RovsAdapter(context = context, config = rovConfig, logs = logs, tunProvider = tunProvider)
    }

    /**
     * Транспорт MRTT: разбирает `mrtt://` (или JSON профиля) из профиля,
     * собирает приватный конфиг ядра и возвращает адаптер режима rawtun.
     */
    fun createMrtt(
        context: Context,
        config: String?,
        logs: LogRepository,
        tunProvider: TunProvider,
    ): Transport {
        val raw = config?.trim().orEmpty()
        if (raw.isEmpty()) throw IOException(MrttErrorMessages.NO_PROFILE)
        val configModel = if (MrttLink.isLink(raw)) {
            val fields = MrttLink.importLink(raw)
                ?: throw IOException(MrttErrorMessages.LINK_INVALID)
            MrttConfig(
                name = fields.name,
                server = fields.server,
                serverPort = fields.serverPort,
                password = fields.password,
                provider = fields.provider,
                serverAccess = fields.serverAccess,
                binding = fields.binding,
                useServer = fields.useServer,
                workers = fields.workers,
                clientPort = fields.clientPort,
                diagKey = fields.diagKey,
            )
        } else {
            try {
                val obj = org.json.JSONObject(raw)
                MrttConfig.fromJson(obj)
            } catch (e: org.json.JSONException) {
                throw IOException(MrttErrorMessages.PROFILE_CORRUPT, e)
            } ?: throw IOException(MrttErrorMessages.PROFILE_CORRUPT)
        }
        val coreConfig = try {
            MrttCoreConfig.build(
                config = configModel,
                deviceId = MrttIdentity.deviceId(context),
                turnAccount = null,
            )
        } catch (e: IllegalStateException) {
            throw IOException(e.message ?: MrttErrorMessages.ACCOUNT_REQUIRED, e)
        }
        return MrttAdapter(
            context = context,
            coreConfig = coreConfig,
            logs = logs,
            tunProvider = tunProvider,
            tunConfig = TunConfig.mrtt(),
        )
    }

    /**
     * Транспорт qWDTT: разбирает `wdtt://` (legacy), `qwdtt://config` или
     * JSON профиля, собирает приватный конфиг ядра и возвращает адаптер
     * режима rawtun.
     */
    fun createQwdtt(
        context: Context,
        config: String?,
        logs: LogRepository,
        tunProvider: TunProvider,
    ): Transport {
        val raw = config?.trim().orEmpty()
        if (raw.isEmpty()) throw IOException(QwdttErrorMessages.NO_PROFILE)
        val configModel = if (QwdttLink.isLink(raw)) {
            val fields = QwdttLink.importLink(raw)
                ?: throw IOException(QwdttErrorMessages.LINK_INVALID)
            QwdttConfig.fromJson(fields)
                ?: throw IOException(QwdttErrorMessages.PROFILE_CORRUPT)
        } else {
            try {
                val obj = org.json.JSONObject(raw)
                QwdttConfig.fromJson(obj)
            } catch (e: org.json.JSONException) {
                throw IOException(QwdttErrorMessages.PROFILE_CORRUPT, e)
            } ?: throw IOException(QwdttErrorMessages.PROFILE_CORRUPT)
        }
        val coreConfig = try {
            QwdttCoreConfig.build(
                config = configModel,
                deviceId = "", // device_id подставляется ядром из окружения
            )
        } catch (e: IllegalStateException) {
            throw IOException(e.message ?: QwdttErrorMessages.PROFILE_CORRUPT, e)
        }
        return QwdttAdapter(
            context = context,
            coreConfig = coreConfig,
            logs = logs,
            tunProvider = tunProvider,
            tunConfig = TunConfig.mrtt(),
        )
    }
}
