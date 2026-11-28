package app.ninjavpn.android.vpn

/**
 * Minimal IPv4 packet builder/parser. Every reply the tunnel writes back into the tun
 * device is assembled here with valid header and transport checksums, otherwise the
 * phone's network stack silently drops the packet (that is what "connected but no
 * internet" looks like).
 */
internal object Ip {

    const val PROTOCOL_ICMP = 1
    const val PROTOCOL_TCP = 6
    const val PROTOCOL_UDP = 17

    const val FLAG_FIN = 0x01
    const val FLAG_SYN = 0x02
    const val FLAG_RST = 0x04
    const val FLAG_PSH = 0x08
    const val FLAG_ACK = 0x10

    /** Largest TCP/UDP payload we push into the tun (20 IP + 20 TCP + 1400 = 1440 < MTU). */
    const val MAX_PAYLOAD = 1400

    fun isIpv4(packet: ByteArray, length: Int): Boolean =
        length >= 20 && (packet[0].toInt() and 0xF0) == 0x40

    fun headerLength(packet: ByteArray): Int = (packet[0].toInt() and 0x0F) * 4

    fun protocol(packet: ByteArray): Int = packet[9].toInt() and 0xFF

    fun source(packet: ByteArray): ByteArray = packet.copyOfRange(12, 16)

    fun destination(packet: ByteArray): ByteArray = packet.copyOfRange(16, 20)

    fun sourcePort(packet: ByteArray, header: Int): Int =
        ((packet[header].toInt() and 0xFF) shl 8) or (packet[header + 1].toInt() and 0xFF)

    fun destinationPort(packet: ByteArray, header: Int): Int =
        ((packet[header + 2].toInt() and 0xFF) shl 8) or (packet[header + 3].toInt() and 0xFF)

    fun tcpHeaderLength(packet: ByteArray, header: Int): Int =
        ((packet[header + 12].toInt() shr 4) and 0x0F) * 4

    fun readUInt(packet: ByteArray, offset: Int): Long {
        var value = 0L
        for (index in 0 until 4) {
            value = (value shl 8) or (packet[offset + index].toLong() and 0xFF)
        }
        return value
    }

    fun writeUInt(packet: ByteArray, offset: Int, value: Long) {
        for (index in 0 until 4) {
            packet[offset + index] = ((value shr (24 - index * 8)) and 0xFF).toByte()
        }
    }

    fun checksum(data: ByteArray, offset: Int, length: Int, initial: Int): Int {
        var sum = initial
        var index = offset
        var remaining = length
        while (remaining > 1) {
            sum += ((data[index].toInt() and 0xFF) shl 8) or (data[index + 1].toInt() and 0xFF)
            index += 2
            remaining -= 2
        }
        if (remaining == 1) {
            sum += (data[index].toInt() and 0xFF) shl 8
        }
        while ((sum shr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum shr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun pseudoHeader(src: ByteArray, dst: ByteArray, protocol: Int, length: Int): Int {
        var sum = 0
        sum += ((src[0].toInt() and 0xFF) shl 8) or (src[1].toInt() and 0xFF)
        sum += ((src[2].toInt() and 0xFF) shl 8) or (src[3].toInt() and 0xFF)
        sum += ((dst[0].toInt() and 0xFF) shl 8) or (dst[1].toInt() and 0xFF)
        sum += ((dst[2].toInt() and 0xFF) shl 8) or (dst[3].toInt() and 0xFF)
        sum += protocol
        sum += length
        return sum
    }

    fun writeIpv4Header(
        packet: ByteArray,
        totalLength: Int,
        protocol: Int,
        src: ByteArray,
        dst: ByteArray
    ) {
        packet[0] = 0x45
        packet[1] = 0x00
        packet[2] = ((totalLength shr 8) and 0xFF).toByte()
        packet[3] = (totalLength and 0xFF).toByte()
        packet[6] = 0x40
        packet[8] = 64
        packet[9] = protocol.toByte()
        System.arraycopy(src, 0, packet, 12, 4)
        System.arraycopy(dst, 0, packet, 16, 4)
        val sum = checksum(packet, 0, 20, 0)
        packet[10] = ((sum shr 8) and 0xFF).toByte()
        packet[11] = (sum and 0xFF).toByte()
    }

    fun buildUdp(
        src: ByteArray,
        srcPort: Int,
        dst: ByteArray,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val udpLength = 8 + payload.size
        val total = 20 + udpLength
        val packet = ByteArray(total)
        writeIpv4Header(packet, total, PROTOCOL_UDP, src, dst)
        packet[20] = ((srcPort shr 8) and 0xFF).toByte()
        packet[21] = (srcPort and 0xFF).toByte()
        packet[22] = ((dstPort shr 8) and 0xFF).toByte()
        packet[23] = (dstPort and 0xFF).toByte()
        packet[24] = ((udpLength shr 8) and 0xFF).toByte()
        packet[25] = (udpLength and 0xFF).toByte()
        System.arraycopy(payload, 0, packet, 28, payload.size)
        val sum = checksum(
            packet,
            20,
            udpLength,
            pseudoHeader(src, dst, PROTOCOL_UDP, udpLength)
        ).let { if (it == 0) 0xFFFF else it }
        packet[26] = ((sum shr 8) and 0xFF).toByte()
        packet[27] = (sum and 0xFF).toByte()
        return packet
    }

    fun buildTcp(
        src: ByteArray,
        srcPort: Int,
        dst: ByteArray,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        payload: ByteArray,
        options: ByteArray
    ): ByteArray {
        val tcpHeaderLength = 20 + options.size
        val segmentLength = tcpHeaderLength + payload.size
        val total = 20 + segmentLength
        val packet = ByteArray(total)
        writeIpv4Header(packet, total, PROTOCOL_TCP, src, dst)
        val base = 20
        packet[base] = ((srcPort shr 8) and 0xFF).toByte()
        packet[base + 1] = (srcPort and 0xFF).toByte()
        packet[base + 2] = ((dstPort shr 8) and 0xFF).toByte()
        packet[base + 3] = (dstPort and 0xFF).toByte()
        writeUInt(packet, base + 4, seq)
        writeUInt(packet, base + 8, ack)
        packet[base + 12] = ((tcpHeaderLength / 4) shl 4).toByte()
        packet[base + 13] = flags.toByte()
        packet[base + 14] = 0xFF.toByte()
        packet[base + 15] = 0xFF.toByte()
        if (options.isNotEmpty()) {
            System.arraycopy(options, 0, packet, base + 20, options.size)
        }
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, packet, base + tcpHeaderLength, payload.size)
        }
        val sum = checksum(
            packet,
            base,
            segmentLength,
            pseudoHeader(src, dst, PROTOCOL_TCP, segmentLength)
        ).let { if (it == 0) 0xFFFF else it }
        packet[base + 16] = ((sum shr 8) and 0xFF).toByte()
        packet[base + 17] = (sum and 0xFF).toByte()
        return packet
    }

    fun buildIcmpEchoReply(packet: ByteArray, headerLength: Int): ByteArray? {
        if (packet.size < headerLength + 8) return null
        val icmp = packet.copyOfRange(headerLength, packet.size)
        icmp[0] = 0
        icmp[1] = 0
        icmp[2] = 0
        icmp[3] = 0
        val sum = checksum(icmp, 0, icmp.size, 0)
        icmp[2] = ((sum shr 8) and 0xFF).toByte()
        icmp[3] = (sum and 0xFF).toByte()
        val total = 20 + icmp.size
        val reply = ByteArray(total)
        writeIpv4Header(reply, total, PROTOCOL_ICMP, destination(packet), source(packet))
        System.arraycopy(icmp, 0, reply, 20, icmp.size)
        return reply
    }

    fun addressKey(address: ByteArray): String {
        val builder = StringBuilder(16)
        for (index in address.indices) {
            if (index > 0) builder.append('.')
            builder.append(address[index].toInt() and 0xFF)
        }
        return builder.toString()
    }
}
