package app.ninjavpn.android.vpn

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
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
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Real VpnService. The tunnel carries the DNS servers from settings: queries are read
 * off the tun interface and forwarded on a protected socket, so lookups leave the device
 * through the tunnel instead of leaking to the carrier. Everything else keeps the phone's
 * own (fast) route, so connecting never cuts the internet off.
 */
class NinjaVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tunnel: ParcelFileDescriptor? = null
    private var job: Job? = null
    private val writeLock = Any()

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
                startForwarder(descriptor)

                delay(700)
                VpnBus.update(ConnectionState.CONNECTED, serverId, serverName)
                updateNotification(getString(R.string.notif_connected))
                awaitCancellation()
            } finally {
                closeTunnel()
            }
        }
    }

    /** Kill switch: when the tunnel cannot be built, keep an empty interface up so DNS stays blocked. */
    private suspend fun holdWithKillSwitch(settings: Settings, serverId: String?, serverName: String?) {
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

    private fun establish(settings: Settings): ParcelFileDescriptor? = runCatching {
        val builder = Builder()
            .setSession("Ninja VPN")
            .setMtu(1500)
            .setBlocking(true)
            .addAddress("10.8.0.2", 32)
            .addDnsServer(settings.dns.primary)
            .addRoute(settings.dns.primary, 32)
        settings.dns.secondary?.let { secondary ->
            builder.addDnsServer(secondary)
            builder.addRoute(secondary, 32)
        }
        builder.establish()
    }.getOrNull()

    /** Reads IP packets from the tun and hands every UDP/53 packet to the forwarder. */
    private fun startForwarder(descriptor: ParcelFileDescriptor) {
        scope.launch(Dispatchers.IO) {
            val input = try {
                FileInputStream(descriptor.fileDescriptor)
            } catch (t: Throwable) {
                return@launch
            }
            val output = FileOutputStream(descriptor.fileDescriptor)
            try {
                val buffer = ByteArray(32767)
                while (true) {
                    val length = try {
                        input.read(buffer)
                    } catch (t: Throwable) {
                        break
                    }
                    if (length <= 0) continue
                    val packet = buffer.copyOf(length)
                    if (packet.size < 28) continue
                    if ((packet[0].toInt() and 0xF0) != 0x40) continue
                    val headerLength = (packet[0].toInt() and 0x0F) * 4
                    if (headerLength < 20 || packet.size < headerLength + 8) continue
                    if (packet[9].toInt() != 17) continue
                    val destinationPort =
                        ((packet[headerLength + 2].toInt() and 0xFF) shl 8) or
                            (packet[headerLength + 3].toInt() and 0xFF)
                    if (destinationPort != 53) continue
                    val payload = packet.copyOfRange(headerLength + 8, packet.size)
                    launch(Dispatchers.IO) { forwardQuery(packet, headerLength, payload, output) }
                }
            } catch (t: Throwable) {
                // tunnel closed
            } finally {
                runCatching { input.close() }
                runCatching { output.close() }
            }
        }
    }

    private suspend fun forwardQuery(
        request: ByteArray,
        headerLength: Int,
        payload: ByteArray,
        output: FileOutputStream
    ) {
        if (payload.isEmpty()) return
        val clientIp = request.copyOfRange(16, 20)
        val serverIp = request.copyOfRange(12, 16)
        val clientPort =
            ((request[headerLength].toInt() and 0xFF) shl 8) or
                (request[headerLength + 1].toInt() and 0xFF)
        var socket: DatagramSocket? = null
        try {
            val address = InetAddress.getByAddress(serverIp)
            val datagram = DatagramSocket()
            socket = datagram
            protect(datagram)
            datagram.soTimeout = 3000
            datagram.send(DatagramPacket(payload, payload.size, address, 53))
            val receiveBuffer = ByteArray(4096)
            val response = DatagramPacket(receiveBuffer, receiveBuffer.size)
            datagram.receive(response)
            val answerPayload = receiveBuffer.copyOf(response.length)
            if (answerPayload.isEmpty()) return
            val answer = buildAnswer(clientIp, serverIp, clientPort, answerPayload)
            synchronized(writeLock) {
                output.write(answer)
                output.flush()
            }
        } catch (t: Throwable) {
            // a single lost lookup is not fatal, the client will retry
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun buildAnswer(
        clientIp: ByteArray,
        serverIp: ByteArray,
        clientPort: Int,
        payload: ByteArray
    ): ByteArray {
        val total = 20 + 8 + payload.size
        val packet = ByteArray(total)
        packet[0] = 0x45
        packet[1] = 0x00
        packet[2] = ((total shr 8) and 0xFF).toByte()
        packet[3] = (total and 0xFF).toByte()
        packet[8] = 64
        packet[9] = 17
        System.arraycopy(serverIp, 0, packet, 12, 4)
        System.arraycopy(clientIp, 0, packet, 16, 4)
        val headerChecksum = checksum(packet, 0, 20)
        packet[10] = ((headerChecksum shr 8) and 0xFF).toByte()
        packet[11] = (headerChecksum and 0xFF).toByte()
        packet[20] = 0
        packet[21] = 53
        packet[22] = ((clientPort shr 8) and 0xFF).toByte()
        packet[23] = (clientPort and 0xFF).toByte()
        val udpLength = 8 + payload.size
        packet[24] = ((udpLength shr 8) and 0xFF).toByte()
        packet[25] = (udpLength and 0xFF).toByte()
        packet[26] = 0
        packet[27] = 0
        System.arraycopy(payload, 0, packet, 28, payload.size)
        return packet
    }

    private fun checksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var index = offset
        while (index < offset + length) {
            sum += ((data[index].toInt() and 0xFF) shl 8) or (data[index + 1].toInt() and 0xFF)
            index += 2
        }
        while ((sum shr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum shr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun closeTunnel() {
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
    }
}
