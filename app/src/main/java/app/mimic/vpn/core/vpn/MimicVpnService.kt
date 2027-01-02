package app.mimic.vpn.core.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.mimic.vpn.MainActivity
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.R
import app.mimic.vpn.core.jorey.JoreyErrorMessages
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.mrtt.MrttErrorMessages
import app.mimic.vpn.core.csqtt.CsqttErrorMessages
import app.mimic.vpn.core.soar.SoarErrorMessages
import app.mimic.vpn.core.wdtt.WdttErrorMessages
import app.mimic.vpn.core.qwdtt.QwdttErrorMessages
import app.mimic.vpn.core.rovs.RovsErrorMessages
import app.mimic.vpn.core.tots.TotsDefaults
import app.mimic.vpn.core.tots.TotsErrorMessages
import app.mimic.vpn.core.tots.TotsVariant
import app.mimic.vpn.core.transport.Transport
import app.mimic.vpn.core.transport.TransportFactory
import app.mimic.vpn.core.transport.TransportStatus
import app.mimic.vpn.core.transport.TunConfig
import app.mimic.vpn.core.transport.TunProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Foreground-сервис VPN: поднимает TUN через [VpnService.Builder] и передаёт
 * его транспорту выбранного протокола.
 *
 * Параметры TUN по умолчанию: IPv4 10.111.222.1/24, MTU 1500, маршрут
 * 0.0.0.0/0, DNS 1.1.1.1 и 8.8.8.8. Для RoVS TUN создаётся после события
 * CONFIG/TUNCONF с параметрами из [TunConfig.rovs] (MTU 1040, адрес /32,
 * DNS сервера). Собственный пакет исключается из VPN
 * ([Builder.addDisallowedApplication]), чтобы дочерние процессы протоколов
 * (тот же UID) не заворачивали свой управляющий трафик обратно в TUN.
 *
 * Как в Rawline (bg/VpnService.kt openTun):
 *  - TUN IPv4-only ([TunConfig.plan]): без IPv6-адреса не добавляются ни IPv6-маршруты,
 *    ни IPv6-DNS, поэтому Android блокирует IPv6 для VPN, а не пускает его мимо;
 *  - опорная сеть для `setUnderlyingNetworks` отслеживается через ConnectivityManager,
 *    чтобы VPN переживал переключение Wi-Fi ↔ мобильный интернет;
 *  - `setMetered(false)` (API 29+): VPN наследует meteredness опорной сети.
 */
class MimicVpnService : VpnService() {

    private val logs: LogRepository
        get() = (application as MimicApplication).container.logs

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tunnelMutex = Mutex()

    /**
     * Поколение запроса подключения/отключения. Connect, запущенный для
     * устаревшего поколения (пользователь нажал «Отключить» во время
     * Connecting или пришёл новый ACTION_CONNECT), не имеет права перевести
     * статус в «Подключено» и обязан свернуть уже поднятый транспорт.
     */
    private val tunnelGeneration = AtomicLong(0L)

    @Volatile
    private var tun: ParcelFileDescriptor? = null
    @Volatile
    private var lastTunConfig: TunConfig? = null
    private var transport: Transport? = null
    private var currentProtocol: Protocol? = null
    private var notificationJob: Job? = null

    private val underlyingNetworks = UnderlyingNetworkTracker<Network>()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var networkThread: HandlerThread? = null

    private val autoReconnectPolicy = AutoReconnectPolicy()
    private var autoReconnectState = AutoReconnectState()
    private var reconnectJob: Job? = null
    private var lastProtocol: Protocol? = null
    private var lastProfileId: String? = null

    @Volatile
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel(this)
        registerUnderlyingNetworkCallback()
        notificationJob = scope.launch {
            VpnStatusStore.status.collect { status ->
                if (!foregroundStarted) return@collect
                if (status.state == ConnectionState.Connecting || status.state == ConnectionState.Connected) {
                    notificationManager().notify(NOTIFICATION_ID, buildNotification(status))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val protocol = Protocol.fromId(intent.getStringExtra(EXTRA_PROTOCOL_ID)) ?: Protocol.DEFAULT
                val profileId = intent.getStringExtra(EXTRA_PROFILE_ID)
                cancelReconnectJob()
                autoReconnectState = AutoReconnectState()
                lastProtocol = protocol
                lastProfileId = profileId
                val generation = tunnelGeneration.incrementAndGet()
                promoteToForeground(buildNotification(VpnStatus(ConnectionState.Connecting, protocol)))
                scope.launch { connect(protocol, profileId, generation) }
            }

            ACTION_DISCONNECT -> {
                cancelReconnectJob()
                autoReconnectState = autoReconnectPolicy.onUserDisconnected(autoReconnectState).state
                lastProtocol = null
                lastProfileId = null
                tunnelGeneration.incrementAndGet()
                cancelPendingConnectStatus()
                promoteToForeground(
                    buildNotification(
                        VpnStatusStore.status.value.copy(state = ConnectionState.Disconnected),
                    ),
                )
                scope.launch { disconnect(userInitiated = true) }
            }

            else -> {
                logs.log(TAG, "Сервис запущен без действия — остановка", LogLevel.WARN)
                promoteToForeground(buildNotification(VpnStatusStore.status.value))
                stopForegroundCompat()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        logs.log(TAG, "VPN отозван системой", LogLevel.WARN)
        cancelReconnectJob()
        autoReconnectState = autoReconnectPolicy.onUserDisconnected(autoReconnectState).state
        lastProtocol = null
        lastProfileId = null
        tunnelGeneration.incrementAndGet()
        cancelPendingConnectStatus()
        scope.launch { disconnect(userInitiated = false) }
    }

    /**
     * Отмена во время Connecting: пользователь не должен ждать окончания
     * запуска ядра (до минуты), поэтому статус «Отключено» выставляется сразу;
     * connect() увидит устаревшее поколение и молча свернёт транспорт.
     */
    private fun cancelPendingConnectStatus() {
        if (VpnStatusStore.status.value.state == ConnectionState.Connecting) {
            VpnStatusStore.setDisconnected()
        }
    }

    override fun onDestroy() {
        cancelReconnectJob()
        autoReconnectState = AutoReconnectState()
        notificationJob?.cancel()
        scope.cancel()
        unregisterUnderlyingNetworkCallback()
        closeTunnel()
        val state = VpnStatusStore.status.value.state
        if (state == ConnectionState.Connected || state == ConnectionState.Connecting) {
            VpnStatusStore.setDisconnected()
            logs.log(TAG, "VPN остановлен")
        }
        stopForegroundCompat()
        super.onDestroy()
    }

    private suspend fun connect(
        protocol: Protocol,
        profileId: String?,
        generation: Long,
        force: Boolean = false,
    ) = tunnelMutex.withLock {
        if (tunnelGeneration.get() != generation) return@withLock
        val status = VpnStatusStore.status.value
        if (!force &&
            status.state == ConnectionState.Connected &&
            currentProtocol == protocol &&
            transport?.status() == TransportStatus.RUNNING
        ) {
            notificationManager().notify(NOTIFICATION_ID, buildNotification(status))
            return@withLock
        }

        withContext(Dispatchers.IO) { closeTunnel() }
        if (tunnelGeneration.get() != generation) return@withLock
        VpnStatusStore.setConnecting(protocol)
        logs.log(TAG, "Подключение: ${getString(protocol.titleRes)}")

        try {
            withContext(Dispatchers.IO) {
                val container = (application as MimicApplication).container
                val profile = profileId?.let { id ->
                    container.profiles.load().firstOrNull { it.id == id }
                }
                val tunProvider = TunProvider { config -> establishTun(config) }
                val newTransport: Transport = when (protocol) {
                    Protocol.ROVS -> {
                        if (profile == null || profile.protocol != Protocol.ROVS) {
                            throw IOException(RovsErrorMessages.NO_PROFILE)
                        }
                        StaleCoreCleaner.killStaleCores(applicationContext)
                        TransportFactory.createRovs(
                            context = this@MimicVpnService,
                            config = profile.config,
                            logs = logs,
                            tunProvider = tunProvider,
                        )
                    }

                    Protocol.TOTS_VB_CHAT, Protocol.TOTS_VK_WORKSPACE_MAX -> {
                        if (profile == null || profile.protocol != protocol) {
                            throw IOException(TotsErrorMessages.NO_PROFILE)
                        }
                        StaleCoreCleaner.killStaleCores(applicationContext)
                        val variant = if (protocol == Protocol.TOTS_VB_CHAT) {
                            TotsVariant.WB_CHAT
                        } else {
                            TotsVariant.VK_WORKSPACE_MAX
                        }
                        TransportFactory.createTots(
                            context = this@MimicVpnService,
                            configJson = profile.config,
                            variant = variant,
                            workers = TotsDefaults.WORKERS,
                            logs = logs,
                            tunProvider = tunProvider,
                        )
                    }

                    Protocol.JOREY -> {
                        if (profile == null || profile.protocol != Protocol.JOREY) {
                            throw IOException(JoreyErrorMessages.NO_PROFILE)
                        }
                        StaleCoreCleaner.killStaleCores(applicationContext)
                        // TUN для Jorey статичен и создаётся до запуска ядра.
                        val fd = establishTun(TunConfig.jorey())
                        TransportFactory.createJorey(
                            context = this@MimicVpnService,
                            config = profile.config,
                            logs = logs,
                            tunFd = fd,
                        )
                    }

                    Protocol.MRTT -> {
                        if (profile == null || profile.protocol != Protocol.MRTT) {
                            throw IOException(MrttErrorMessages.NO_PROFILE)
                        }
                        StaleCoreCleaner.killStaleCores(applicationContext)
                        TransportFactory.createMrtt(
                            context = this@MimicVpnService,
                            config = profile.config,
                            logs = logs,
                            tunProvider = tunProvider,
                        )
                    }

                    Protocol.QWDTT -> {
                        if (profile == null || profile.protocol != Protocol.QWDTT) {
                            throw IOException(QwdttErrorMessages.NO_PROFILE)
                        }
                        StaleCoreCleaner.killStaleCores(applicationContext)
                        TransportFactory.createQwdtt(
                            context = this@MimicVpnService,
                            config = profile.config,
                            logs = logs,
                            tunProvider = tunProvider,
                        )
                    }

                    Protocol.WDTT -> {
                        if (profile == null || profile.protocol != Protocol.WDTT) {
                            throw IOException(WdttErrorMessages.NO_PROFILE)
                        }
                        StaleCoreCleaner.killStaleCores(applicationContext)
                        TransportFactory.createWdtt(
                            context = this@MimicVpnService,
                            config = profile.config,
                            logs = logs,
                            tunProvider = tunProvider,
                        )
                    }

                    Protocol.CSQTT -> {
                        if (profile == null || profile.protocol != Protocol.CSQTT) {
                            throw IOException(CsqttErrorMessages.NO_PROFILE)
                        }
                        StaleCoreCleaner.killStaleCores(applicationContext)
                        TransportFactory.createCsqtt(
                            context = this@MimicVpnService,
                            config = profile.config,
                            logs = logs,
                            tunProvider = tunProvider,
                        )
                    }

                    Protocol.SOAR -> {
                        if (profile == null || profile.protocol != Protocol.SOAR) {
                            throw IOException(SoarErrorMessages.PROFILE_NOT_FOUND)
                        }
                        StaleCoreCleaner.killStaleCores(applicationContext)
                        TransportFactory.createSoar(
                            context = this@MimicVpnService,
                            config = profile.config,
                            logs = logs,
                            tunProvider = tunProvider,
                        )
                    }

                    else -> {
                        if (!TransportFactory.isImplemented(protocol)) {
                            throw IOException(
                                getString(
                                    R.string.error_protocol_not_ready,
                                    getString(protocol.titleRes),
                                ),
                            )
                        }
                        val fd = establishTun(TunConfig.default())
                        TransportFactory.create(this@MimicVpnService, protocol, fd, logs)
                    }
                }
                transport = newTransport
                currentProtocol = protocol
                try {
                    newTransport.start()
                } catch (e: Throwable) {
                    runCatching { newTransport.stop() }
                    throw e
                }
            }
            if (tunnelGeneration.get() != generation) {
                // Подключение отменено (ACTION_DISCONNECT/onRevoke) или заменено новым запросом,
                // пока стартовало ядро: не показываем «Защищено», а сразу всё сворачиваем.
                withContext(Dispatchers.IO) { closeTunnel() }
                return@withLock
            }
            VpnStatusStore.setConnected(protocol, System.currentTimeMillis())
            autoReconnectState = autoReconnectPolicy.onConnected(autoReconnectState).state
            val tunConfig = lastTunConfig ?: TunConfig.default()
            logs.log(
                TAG,
                "Туннель поднят: ${getString(protocol.titleRes)} " +
                    "(${tunConfig.address}/${tunConfig.prefixLength}, MTU ${tunConfig.mtu})",
            )
        } catch (e: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { closeTunnel() }
            throw e
        } catch (e: Throwable) {
            withContext(Dispatchers.IO) { closeTunnel() }
            if (tunnelGeneration.get() != generation) return@withLock
            val message = e.message?.takeIf { it.isNotBlank() } ?: getString(R.string.error_vpn_unknown)
            logs.log(TAG, "Ошибка подключения: $message", LogLevel.ERROR)
            val step = autoReconnectPolicy.onAttemptFailed(autoReconnectState, autoReconnectEnabled())
            autoReconnectState = step.state
            val action = step.action
            if (action is AutoReconnectAction.Schedule) {
                logs.log(
                    TAG,
                    "Автопереподключение: повтор через ${action.delayMs / 1000} с " +
                        "(попытка ${action.attempt} из ${autoReconnectPolicy.maxAttempts})",
                    LogLevel.WARN,
                )
                scheduleReconnect(action.attempt, action.delayMs)
            } else {
                VpnStatusStore.setError(message, protocol)
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    private suspend fun disconnect(userInitiated: Boolean) = tunnelMutex.withLock {
        val hadTunnel = transport != null || tun != null
        val previousState = VpnStatusStore.status.value.state
        withContext(Dispatchers.IO) { closeTunnel() }
        currentProtocol = null
        if (userInitiated || hadTunnel ||
            previousState == ConnectionState.Connecting || previousState == ConnectionState.Connected
        ) {
            VpnStatusStore.setDisconnected()
            logs.log(TAG, if (userInitiated) "VPN отключён пользователем" else "VPN остановлен")
        }
        stopForegroundCompat()
        stopSelf()
    }

    private fun establishTun(config: TunConfig): ParcelFileDescriptor {
        val effective = config.copy(allowLan = lanBypassEnabled())
        val plan = effective.plan()
        val builder = Builder()
            .setSession(config.sessionName)
            .setMtu(config.mtu)
        plan.addresses.forEach { address ->
            builder.addAddress(address.address, address.prefixLength)
        }
        plan.routes.forEach { route ->
            builder.addRoute(route.address, route.prefixLength)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            plan.excludedRoutes.forEach { route ->
                builder.excludeRoute(IpPrefix(InetAddress.getByName(route.address), route.prefixLength))
            }
        }
        plan.dnsServers.forEach { dns ->
            builder.addDnsServer(dns)
        }
        if (config.disallowOwnPackage) {
            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
            }
        }
        val network = underlyingNetworks.current()
        if (network != null) {
            builder.setUnderlyingNetworks(arrayOf(network))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Как Rawline по умолчанию: VPN наследует meteredness опорной сети, а не
            // считается платным всегда (для targetSdk 29+ VPN по умолчанию metered).
            builder.setMetered(false)
        }
        val fd = builder.establish()
            ?: throw IOException(getString(R.string.error_vpn_establish_null))
        tun = fd
        lastTunConfig = effective
        // Сеть могла смениться или пропасть, пока строился Builder: синхронизируем живой VPN.
        applyUnderlyingNetworks(underlyingNetworks.current()?.let { arrayOf(it) })
        return fd
    }

    private fun registerUnderlyingNetworkCallback() {
        val manager = connectivityManager() ?: return
        val thread = HandlerThread("MimicUnderlyingNetwork").apply { start() }
        val handler = Handler(thread.looper)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = handleNetworkAvailable(network)

            override fun onLost(network: Network) = handleNetworkLost(network)
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                    manager.registerBestMatchingNetworkCallback(request, callback, handler)

                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                    manager.requestNetwork(request, callback, handler)

                else ->
                    manager.registerDefaultNetworkCallback(callback, handler)
            }
            networkCallback = callback
            networkThread = thread
        } catch (e: Throwable) {
            runCatching { thread.quitSafely() }
            logs.log(TAG, "Не удалось подписаться на опорную сеть: ${e.message}", LogLevel.WARN)
            return
        }
        val active = runCatching { manager.activeNetwork }.getOrNull()
        if (active != null) handleNetworkAvailable(active)
    }

    private fun unregisterUnderlyingNetworkCallback() {
        val callback = networkCallback
        networkCallback = null
        if (callback != null) {
            runCatching { connectivityManager()?.unregisterNetworkCallback(callback) }
        }
        val thread = networkThread
        networkThread = null
        runCatching { thread?.quitSafely() }
    }

    private fun handleNetworkAvailable(network: Network) {
        if (!isUnderlyingNetwork(network)) return
        val update = underlyingNetworks.onAvailable(network)
        if (update is UnderlyingNetworkUpdate.Set) {
            applyUnderlyingNetworks(arrayOf(update.network))
            onUnderlyingNetworkEvent(lost = false)
        }
    }

    private fun handleNetworkLost(network: Network) {
        // В onLost capabilities сети уже может быть не было, поэтому фильтруем только onAvailable:
        // трекер сам игнорирует потерю сети, которая не была опорной.
        val update = underlyingNetworks.onLost(network)
        if (update is UnderlyingNetworkUpdate.Clear) {
            applyUnderlyingNetworks(null)
            onUnderlyingNetworkEvent(lost = true)
        }
    }

    /**
     * Опорная сеть пропала или сменилась (Wi-Fi ↔ мобильный): если VPN был Connected
     * и автопереподключение включено, переподключаемся с тем же профилем.
     */
    private fun onUnderlyingNetworkEvent(lost: Boolean) {
        val enabled = autoReconnectEnabled()
        val step = when {
            lost -> autoReconnectPolicy.onNetworkLost(autoReconnectState, enabled)
            autoReconnectState.pending -> autoReconnectPolicy.onNetworkAvailable(autoReconnectState, enabled)
            else -> autoReconnectPolicy.onNetworkLost(autoReconnectState, enabled)
        }
        autoReconnectState = step.state
        when (val action = step.action) {
            is AutoReconnectAction.Schedule -> scheduleReconnect(action.attempt, action.delayMs)
            AutoReconnectAction.ReconnectNow -> {
                cancelReconnectJob()
                startReconnectAttempt(autoReconnectState.attempts)
            }
            AutoReconnectAction.Cancel -> cancelReconnectJob()
            AutoReconnectAction.GiveUp, AutoReconnectAction.None -> Unit
        }
    }

    private fun scheduleReconnect(attempt: Int, delayMs: Long) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            reconnectJob = null
            startReconnectAttempt(attempt)
        }
    }

    private fun startReconnectAttempt(attempt: Int) {
        val protocol = lastProtocol ?: return
        if (autoReconnectState.userDisconnected || !autoReconnectEnabled()) {
            autoReconnectState = AutoReconnectState()
            return
        }
        val profileLabel = getString(protocol.titleRes)
        logs.log(
            TAG,
            "Автопереподключение (попытка $attempt из ${autoReconnectPolicy.maxAttempts}): $profileLabel",
            LogLevel.INFO,
        )
        val generation = tunnelGeneration.incrementAndGet()
        promoteToForeground(buildNotification(VpnStatus(ConnectionState.Connecting, protocol)))
        scope.launch { connect(protocol, lastProfileId, generation, force = true) }
    }

    private fun cancelReconnectJob() {
        reconnectJob?.cancel()
        reconnectJob = null
    }

    private fun autoReconnectEnabled(): Boolean =
        runCatching { (application as MimicApplication).container.settings.loadSettings().autoReconnect }
            .getOrDefault(false)

    private fun lanBypassEnabled(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            runCatching { (application as MimicApplication).container.settings.loadSettings().allowLan }
                .getOrDefault(false)

    private fun isUnderlyingNetwork(network: Network): Boolean {
        val manager = connectivityManager() ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return isUnderlyingNetworkCandidate(
            hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            hasNotVpnCapability = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN),
            isVpnTransport = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
        )
    }

    private fun applyUnderlyingNetworks(networks: Array<Network>?) {
        runCatching { setUnderlyingNetworks(networks) }
            .onFailure { logs.log(TAG, "Не удалось обновить опорную сеть VPN: ${it.message}", LogLevel.WARN) }
    }

    private fun connectivityManager(): ConnectivityManager? =
        runCatching { getSystemService(ConnectivityManager::class.java) }.getOrNull()

    private fun closeTunnel() {
        val active = transport
        transport = null
        if (active != null) {
            runCatching { active.stop() }
                .onFailure { logs.log(TAG, "Ошибка остановки транспорта: ${it.message}", LogLevel.WARN) }
        }
        val fd = tun
        tun = null
        if (fd != null) {
            runCatching { fd.close() }
                .onFailure { logs.log(TAG, "Ошибка закрытия TUN: ${it.message}", LogLevel.WARN) }
        }
        currentProtocol = null
        lastTunConfig = null
        runCatching { (application as MimicApplication).container.totsMaxBridge.stop() }
        runCatching { (application as MimicApplication).container.captchaUi.clear() }
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
    }

    private fun stopForegroundCompat() {
        foregroundStarted = false
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun buildNotification(status: VpnStatus): Notification {
        val protocolName = status.protocol?.let { getString(it.titleRes) }
        val title = when (status.state) {
            ConnectionState.Connecting -> getString(R.string.notification_connecting)
            ConnectionState.Connected -> getString(R.string.notification_connected)
            else -> getString(R.string.notification_disconnecting)
        }
        val text = when {
            protocolName != null && status.state == ConnectionState.Connected -> {
                val base = getString(R.string.notification_connected_text, protocolName)
                val traffic = status.traffic
                if (traffic != null) {
                    "$base · ↑ ${formatBytes(traffic.bytesUp)} ↓ ${formatBytes(traffic.bytesDown)}"
                } else {
                    base
                }
            }

            protocolName != null && status.state == ConnectionState.Connecting ->
                getString(R.string.notification_connecting_text, protocolName)

            else -> getString(R.string.notification_channel_description)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mimic)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (status.state == ConnectionState.Connecting || status.state == ConnectionState.Connected) {
            val disconnectIntent = PendingIntent.getForegroundService(
                this,
                1,
                Intent(this, MimicVpnService::class.java).setAction(ACTION_DISCONNECT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, getString(R.string.notification_action_disconnect), disconnectIntent)
        }
        return builder.build()
    }

    private fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe Б"
            safe < 1024L * 1024L -> String.format(Locale.ROOT, "%.1f КБ", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.ROOT, "%.1f МБ", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.ROOT, "%.2f ГБ", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(NotificationManager::class.java)

    companion object {
        const val ACTION_CONNECT = "app.mimic.vpn.action.CONNECT"
        const val ACTION_DISCONNECT = "app.mimic.vpn.action.DISCONNECT"
        const val EXTRA_PROTOCOL_ID = "app.mimic.vpn.extra.PROTOCOL_ID"
        const val EXTRA_PROFILE_ID = "app.mimic.vpn.extra.PROFILE_ID"

        const val TUN_ADDRESS = TunConfig.DEFAULT_ADDRESS
        const val TUN_PREFIX_LENGTH = TunConfig.DEFAULT_PREFIX_LENGTH
        const val TUN_MTU = TunConfig.DEFAULT_MTU
        const val PRIMARY_DNS = TunConfig.DEFAULT_DNS_PRIMARY
        const val SECONDARY_DNS = TunConfig.DEFAULT_DNS_SECONDARY

        private const val TAG = "VPN"
        private const val CHANNEL_ID = "mimic_vpn"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context, protocol: Protocol, profileId: String? = null) {
            val intent = Intent(context, MimicVpnService::class.java)
                .setAction(ACTION_CONNECT)
                .putExtra(EXTRA_PROTOCOL_ID, protocol.id)
            if (profileId != null) {
                intent.putExtra(EXTRA_PROFILE_ID, profileId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MimicVpnService::class.java)
                .setAction(ACTION_DISCONNECT)
            ContextCompat.startForegroundService(context, intent)
        }

        fun createNotificationChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
