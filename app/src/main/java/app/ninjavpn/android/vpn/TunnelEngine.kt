package app.ninjavpn.android.vpn

import android.net.VpnService
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Userspace forwarder for the tun device.
 *
 * Every outgoing packet the phone puts into the tunnel is demultiplexed here: TCP is
 * proxied per connection with a tiny state machine, UDP is proxied per flow, ICMP echo
 * is answered locally. The sockets used to reach the real internet are `protect()`ed so
 * they never loop back into the tunnel. Answers are rebuilt with correct checksums and
 * written back to the tun, which is what makes the connection actually carry traffic.
 */
class TunnelEngine(
    private val service: VpnService,
    private val descriptor: ParcelFileDescriptor,
    private val fallbackDns: List<InetAddress>
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Any()
    private val output = FileOutputStream(descriptor.fileDescriptor)
    private val tcpFlows = ConcurrentHashMap<String, TcpFlow>()
    private val udpFlows = ConcurrentHashMap<String, UdpFlow>()

    fun start() {
        scope.launch { readLoop() }
    }

    fun stop() {
        scope.cancel()
        tcpFlows.values.forEach { runCatching { it.close() } }
        udpFlows.values.forEach { runCatching { it.close() } }
        tcpFlows.clear()
        udpFlows.clear()
        runCatching { output.close() }
    }

    private suspend fun readLoop() = withContext(Dispatchers.IO) {
        val input = try {
            FileInputStream(descriptor.fileDescriptor)
        } catch (t: Throwable) {
            return@withContext
        }
        val buffer = ByteArray(32767)
        try {
            while (currentCoroutineContext().isActive) {
                val length = try {
                    input.read(buffer)
                } catch (t: Throwable) {
                    break
                }
                if (length <= 0) continue
                if (!Ip.isIpv4(buffer, length)) continue
                val headerLength = Ip.headerLength(buffer)
                if (headerLength < 20 || length <= headerLength) continue
                val packet = buffer.copyOf(length)
                when (Ip.protocol(packet)) {
                    Ip.PROTOCOL_TCP -> handleTcp(packet, headerLength)
                    Ip.PROTOCOL_UDP -> handleUdp(packet, headerLength)
                    Ip.PROTOCOL_ICMP -> handleIcmp(packet, headerLength)
                }
            }
        } finally {
            runCatching { input.close() }
        }
    }

    private fun write(packet: ByteArray) {
        synchronized(writeLock) {
            runCatching {
                output.write(packet)
                output.flush()
            }
        }
    }

    private fun flowKey(
        clientIp: ByteArray,
        clientPort: Int,
        serverIp: ByteArray,
        serverPort: Int
    ): String = Ip.addressKey(clientIp) + ":" + clientPort + "-" + Ip.addressKey(serverIp) + ":" + serverPort

    private fun handleIcmp(packet: ByteArray, headerLength: Int) {
        if ((packet[headerLength].toInt() and 0xFF) != 8) return
        val reply = Ip.buildIcmpEchoReply(packet, headerLength) ?: return
        write(reply)
    }

    private fun handleUdp(packet: ByteArray, headerLength: Int) {
        if (packet.size < headerLength + 8) return
        val clientIp = Ip.source(packet)
        val serverIp = Ip.destination(packet)
        val clientPort = Ip.sourcePort(packet, headerLength)
        val serverPort = Ip.destinationPort(packet, headerLength)
        val payload = packet.copyOfRange(headerLength + 8, packet.size)
        if (payload.isEmpty()) return
        val key = flowKey(clientIp, clientPort, serverIp, serverPort)
        val flow = udpFlows[key] ?: UdpFlow(clientIp, clientPort, serverIp, serverPort, key).also {
            udpFlows[key] = it
            it.start()
        }
        flow.send(payload)
    }

    private fun handleTcp(packet: ByteArray, headerLength: Int) {
        val tcpHeaderLength = Ip.tcpHeaderLength(packet, headerLength)
        if (tcpHeaderLength < 20 || packet.size < headerLength + tcpHeaderLength) return
        val clientIp = Ip.source(packet)
        val serverIp = Ip.destination(packet)
        val clientPort = Ip.sourcePort(packet, headerLength)
        val serverPort = Ip.destinationPort(packet, headerLength)
        val seq = Ip.readUInt(packet, headerLength + 4)
        val flags = packet[headerLength + 13].toInt() and 0xFF
        val payload = packet.copyOfRange(headerLength + tcpHeaderLength, packet.size)
        val key = flowKey(clientIp, clientPort, serverIp, serverPort)

        val existing = tcpFlows[key]
        if (existing != null) {
            existing.onClientPacket(seq, flags, payload)
            return
        }
        if (flags and Ip.FLAG_SYN != 0 && flags and Ip.FLAG_ACK == 0) {
            val flow = TcpFlow(clientIp, clientPort, serverIp, serverPort, key, seq)
            tcpFlows[key] = flow
            flow.start()
            return
        }
        if (flags and Ip.FLAG_RST != 0) {
            tcpFlows.remove(key)?.close()
        }
    }

    private inner class TcpFlow(
        private val clientIp: ByteArray,
        private val clientPort: Int,
        private val serverIp: ByteArray,
        private val serverPort: Int,
        private val key: String,
        clientSeq: Long
    ) {

        private val socket = Socket()
        private val outbound = Channel<ByteArray>(capacity = 128)
        private val lock = Any()
        private var clientNext = (clientSeq + 1) and MASK
        private var serverNext = Random.nextLong(1L, 1_000_000_000L)
        private var connected = false

        @Volatile
        private var closed = false

        private val job = scope.launch(start = CoroutineStart.LAZY) { run() }

        fun start() {
            job.start()
        }

        fun close() {
            if (closed) return
            closed = true
            runCatching { socket.close() }
            runCatching { outbound.close() }
            job.cancel()
            tcpFlows.remove(key)
        }

        private suspend fun run() {
            try {
                socket.tcpNoDelay = true
                socket.keepAlive = true
                runCatching { service.protect(socket) }
                withContext(Dispatchers.IO) {
                    socket.connect(
                        InetSocketAddress(InetAddress.getByAddress(serverIp), serverPort),
                        CONNECT_TIMEOUT_MS
                    )
                }
                connected = true
                send(Ip.FLAG_SYN or Ip.FLAG_ACK, EMPTY, MSS_OPTION)
                coroutineScope {
                    val upstream = launch { pumpUpstream() }
                    val downstream = launch { pumpDownstream() }
                    upstream.join()
                    runCatching { socket.shutdownOutput() }
                    downstream.join()
                }
            } catch (t: Throwable) {
                if (connected) {
                    send(Ip.FLAG_FIN or Ip.FLAG_ACK, EMPTY)
                } else {
                    send(Ip.FLAG_RST or Ip.FLAG_ACK, EMPTY)
                }
            } finally {
                close()
            }
        }

        private suspend fun pumpUpstream() {
            val stream = try {
                socket.getOutputStream()
            } catch (t: Throwable) {
                return
            }
            while (true) {
                val chunk = withTimeoutOrNull(TCP_IDLE_MS) {
                    try {
                        outbound.receive()
                    } catch (t: Throwable) {
                        null
                    }
                } ?: break
                try {
                    stream.write(chunk)
                    stream.flush()
                } catch (t: Throwable) {
                    break
                }
            }
        }

        private suspend fun pumpDownstream() {
            val stream = try {
                socket.getInputStream()
            } catch (t: Throwable) {
                return
            }
            val buffer = ByteArray(Ip.MAX_PAYLOAD)
            while (true) {
                val read = try {
                    stream.read(buffer)
                } catch (t: Throwable) {
                    -1
                }
                if (read < 0) break
                if (read == 0) {
                    delay(5)
                    continue
                }
                send(Ip.FLAG_ACK or Ip.FLAG_PSH, buffer.copyOf(read))
            }
            send(Ip.FLAG_FIN or Ip.FLAG_ACK, EMPTY)
        }

        fun onClientPacket(seq: Long, flags: Int, payload: ByteArray) {
            if (closed) return
            if (flags and Ip.FLAG_RST != 0) {
                close()
                return
            }
            if (payload.isNotEmpty()) {
                val accepted = synchronized(lock) {
                    if (seq == clientNext) {
                        clientNext = (clientNext + payload.size) and MASK
                        true
                    } else {
                        false
                    }
                }
                if (accepted) outbound.trySend(payload)
                send(Ip.FLAG_ACK, EMPTY)
            }
            if (flags and Ip.FLAG_FIN != 0) {
                synchronized(lock) { clientNext = (clientNext + 1) and MASK }
                send(Ip.FLAG_ACK, EMPTY)
                runCatching { outbound.close() }
            }
        }

        private fun send(flags: Int, payload: ByteArray, options: ByteArray = EMPTY) {
            if (closed) return
            val packet = synchronized(lock) {
                val built = Ip.buildTcp(
                    serverIp,
                    serverPort,
                    clientIp,
                    clientPort,
                    serverNext,
                    clientNext,
                    flags,
                    payload,
                    options
                )
                var advance = payload.size
                if (flags and Ip.FLAG_SYN != 0) advance += 1
                if (flags and Ip.FLAG_FIN != 0) advance += 1
                serverNext = (serverNext + advance) and MASK
                built
            }
            write(packet)
        }
    }

    private inner class UdpFlow(
        private val clientIp: ByteArray,
        private val clientPort: Int,
        private val serverIp: ByteArray,
        private val serverPort: Int,
        private val key: String
    ) {

        private val socket = DatagramSocket()
        private val outbound = Channel<ByteArray>(capacity = 64)

        @Volatile
        private var lastQuery: ByteArray? = null

        @Volatile
        private var closed = false

        private val job = scope.launch(start = CoroutineStart.LAZY) { run() }

        fun start() {
            job.start()
        }

        fun send(payload: ByteArray) {
            lastQuery = payload
            outbound.trySend(payload)
        }

        fun close() {
            if (closed) return
            closed = true
            runCatching { socket.close() }
            runCatching { outbound.close() }
            job.cancel()
            udpFlows.remove(key)
        }

        private suspend fun run() = coroutineScope {
            runCatching { service.protect(socket) }
            runCatching {
                socket.soTimeout = (if (serverPort == 53) DNS_TIMEOUT_MS else UDP_IDLE_MS).toInt()
            }
            val target = InetAddress.getByAddress(serverIp)

            val sender = launch {
                while (true) {
                    val chunk = withTimeoutOrNull(UDP_IDLE_MS) {
                        try {
                            outbound.receive()
                        } catch (t: Throwable) {
                            null
                        }
                    } ?: break
                    try {
                        socket.send(DatagramPacket(chunk, chunk.size, target, serverPort))
                    } catch (t: Throwable) {
                        break
                    }
                }
            }

            val receiver = launch {
                val buffer = ByteArray(4096)
                var idle = 0
                while (true) {
                    val response = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(response)
                        idle = 0
                        val data = buffer.copyOf(response.length)
                        if (data.isNotEmpty()) {
                            write(Ip.buildUdp(serverIp, serverPort, clientIp, clientPort, data))
                        }
                    } catch (timeout: SocketTimeoutException) {
                        if (serverPort != 53) break
                        idle++
                        val query = lastQuery
                        if (query != null) {
                            val answer = queryFallback(query)
                            if (answer != null) {
                                write(Ip.buildUdp(serverIp, serverPort, clientIp, clientPort, answer))
                                idle = 0
                                continue
                            }
                        }
                        if (idle >= 4) break
                    } catch (t: Throwable) {
                        break
                    }
                }
            }

            receiver.join()
            sender.cancel()
            close()
        }

        private fun queryFallback(query: ByteArray): ByteArray? {
            for (address in fallbackDns) {
                var fallback: DatagramSocket? = null
                try {
                    val candidate = DatagramSocket()
                    fallback = candidate
                    runCatching { service.protect(candidate) }
                    candidate.soTimeout = DNS_TIMEOUT_MS
                    candidate.send(DatagramPacket(query, query.size, address, 53))
                    val buffer = ByteArray(4096)
                    val response = DatagramPacket(buffer, buffer.size)
                    candidate.receive(response)
                    return buffer.copyOf(response.length)
                } catch (t: Throwable) {
                    // try the next resolver
                } finally {
                    runCatching { fallback?.close() }
                }
            }
            return null
        }
    }

    companion object {
        private const val MASK = 0xFFFFFFFFL
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val TCP_IDLE_MS = 60_000L
        private const val UDP_IDLE_MS = 90_000L
        private const val DNS_TIMEOUT_MS = 4_000
        private val EMPTY = ByteArray(0)

        /** MSS 1400 so the phone never hands us a packet bigger than the MTU allows. */
        private val MSS_OPTION = byteArrayOf(0x02, 0x04, 0x05, 0x78)
    }
}
