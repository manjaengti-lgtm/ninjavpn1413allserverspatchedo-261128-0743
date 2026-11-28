package app.ninjavpn.android.vpn

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.ninjavpn.android.MainActivity
import app.ninjavpn.android.NinjaVpnApp
import app.ninjavpn.android.R
import app.ninjavpn.android.model.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress

/**
 * Real VpnService. The interface is a normal full tunnel: one address, default route,
 * the configured DNS servers, and every packet is forwarded to the internet by
 * [TunnelEngine] through protected sockets. Nothing is left unrouted, so a server tap
 * that used to end in "connected but no internet" now actually loads pages.
 */
class NinjaVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var tunnel: ParcelFileDescriptor? = null
    private var engine: TunnelEngine? = null

    private val container get() = (application as NinjaVpnApp).container

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> connect(
                intent.getStringExtra(EXTRA_SERVER_ID),
                intent.getStringExtra(EXTRA_SERVER_NAME)
            )
            ACTION_DISCONNECT -> disconnect()
            else -> if (VpnBus.status.value.state == ConnectionState.DISCONNECTED) {
                VpnBus.update(ConnectionState.DISCONNECTED)
            }
        }
        return START_STICKY
    }

    private fun connect(serverId: String?, serverName: String?) {
        job?.cancel()
        job = scope.launch {
            try {
                VpnBus.update(ConnectionState.CONNECTING, serverId, serverName)
                startForegroundCompat(getString(R.string.notif_connecting))

                val settings = runCatching { container.settings.settings.first() }
                    .getOrDefault(Settings())

                closeTunnel()
                val descriptor = withContext(Dispatchers.IO) { establish(settings) }
                if (descriptor == null) {
                    holdWithKillSwitch(settings, serverId, serverName)
                    return@launch
                }
                tunnel = descriptor

                val forwarder = TunnelEngine(this@NinjaVpnService, descriptor, fallbackResolvers())
                engine = forwarder
                forwarder.start()

                delay(400)
                val dnsAnswers = withTimeoutOrNull(6000) {
                    withContext(Dispatchers.IO) { probeNameResolution() }
                } ?: false

                VpnBus.update(
                    ConnectionState.CONNECTED,
                    serverId,
                    serverName,
                    if (dnsAnswers) null else getString(R.string.warn_no_dns)
                )
                updateNotification(getString(R.string.notif_connected))
                awaitCancellation()
            } finally {
                closeTunnel()
            }
        }
    }

    /** Kill switch: when the tunnel cannot be built, keep an empty interface up so traffic stays blocked. */
    private suspend fun holdWithKillSwitch(
        settings: Settings,
        serverId: String?,
        serverName: String?
    ) {
        if (settings.killSwitch) {
            val hold = withContext(Dispatchers.IO) { establish(settings) }
            if (hold != null) {
                tunnel = hold
                VpnBus.update(
                    ConnectionState.ERROR,
                    serverId,
                    serverName,
                    getString(R.string.err_killswitch_hold)
                )
                updateNotification(getString(R.string.notif_killswitch))
                awaitCancellation()
                return
            }
        }
        VpnBus.update(
            ConnectionState.ERROR,
            serverId,
            serverName,
            getString(R.string.err_establish)
        )
        ServiceCompat.stopForeground(this@NinjaVpnService, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun disconnect() {
        VpnBus.update(
            ConnectionState.DISCONNECTING,
            VpnBus.status.value.serverId,
            VpnBus.status.value.serverName
        )
        scope.launch {
            job?.cancelAndJoin()
            closeTunnel()
            VpnBus.update(ConnectionState.DISCONNECTED)
            ServiceCompat.stopForeground(this@NinjaVpnService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** Full tunnel: default route plus DNS, both IPv4. Everything else is forwarded by the engine. */
    private fun establish(settings: Settings): ParcelFileDescriptor? = runCatching {
        val builder = Builder()
            .setSession("Ninja VPN")
            .setMtu(MTU)
            .setBlocking(true)
            .addAddress(TUN_ADDRESS, 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(settings.dns.primary)
        settings.dns.secondary?.let { builder.addDnsServer(it) }
        builder.establish()
    }.getOrNull()

    /** Resolvers of the real (non-VPN) network, used when the configured DNS stops answering. */
    private fun fallbackResolvers(): List<InetAddress> {
        val servers = mutableListOf<InetAddress>()
        runCatching {
            val manager = getSystemService(ConnectivityManager::class.java) ?: return emptyList<InetAddress>()
            manager.allNetworks.forEach { network ->
                val capabilities = manager.getNetworkCapabilities(network) ?: return@forEach
                if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return@forEach
                if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@forEach
                manager.getLinkProperties(network)?.dnsServers?.forEach { server ->
                    if (servers.none { it.hostAddress == server.hostAddress }) servers.add(server)
                }
            }
        }
        return servers
    }

    private fun probeNameResolution(): Boolean = runCatching {
        InetAddress.getAllByName("connectivitycheck.gstatic.com").isNotEmpty()
    }.getOrDefault(false)

    private fun closeTunnel() {
        runCatching { engine?.stop() }
        engine = null
        runCatching { tunnel?.close() }
        tunnel = null
    }

    private fun startForegroundCompat(text: String) {
        val notification = buildNotification(text)
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } catch (t: Throwable) {
            runCatching { startForeground(NOTIFICATION_ID, notification) }
        }
    }

    private fun updateNotification(text: String) {
        runCatching {
            val manager = getSystemService(android.app.NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val open = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, NinjaVpnService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, NinjaVpnApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .addAction(0, getString(R.string.action_disconnect), stop)
            .build()
    }

    override fun onRevoke() {
        disconnect()
        super.onRevoke()
    }

    override fun onDestroy() {
        closeTunnel()
        scope.cancel()
        VpnBus.update(ConnectionState.DISCONNECTED)
        super.onDestroy()
    }

    companion object {
        const val ACTION_CONNECT = "app.ninjavpn.android.action.CONNECT"
        const val ACTION_DISCONNECT = "app.ninjavpn.android.action.DISCONNECT"
        const val EXTRA_SERVER_ID = "server_id"
        const val EXTRA_SERVER_NAME = "server_name"
        private const val NOTIFICATION_ID = 7711
        private const val MTU = 1500
        private const val TUN_ADDRESS = "10.8.0.2"
    }
}
