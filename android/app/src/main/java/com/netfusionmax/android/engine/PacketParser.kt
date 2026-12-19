package com.netfusionmax.android.engine

import java.net.InetAddress

/**
 * Pure-Kotlin IPv4 + TCP + UDP packet parser and RFC 1071 checksum builder.
 * Used by [LocalTunForwarder] to inspect and synthesize packets on the Android TUN interface.
 */
object PacketParser {

    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    const val TCP_FIN = 0x01
    const val TCP_SYN = 0x02
    const val TCP_RST = 0x04
    const val TCP_PSH = 0x08
    const val TCP_ACK = 0x10

    data class IpPacket(
        val version: Int,
        val headerLength: Int,
        val protocol: Int,
        val totalLength: Int,
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val raw: ByteArray
    ) {
        val srcInet: InetAddress get() = InetAddress.getByAddress(srcIp)
        val dstInet: InetAddress get() = InetAddress.getByAddress(dstIp)

        fun srcIpString(): String = ipToString(srcIp)
        fun dstIpString(): String = ipToString(dstIp)
    }

    data class UdpPacket(
        val ip: IpPacket,
        val srcPort: Int,
        val dstPort: Int,
        val payloadOffset: Int,
        val payloadLength: Int
    ) {
        fun payloadBytes(): ByteArray =
            ip.raw.copyOfRange(payloadOffset, payloadOffset + payloadLength)
    }

    data class TcpPacket(
        val ip: IpPacket,
        val srcPort: Int,
        val dstPort: Int,
        val seqNumber: Long,
        val ackNumber: Long,
        val headerLength: Int,
        val flags: Int,
        val windowSize: Int,
        val payloadOffset: Int,
        val payloadLength: Int
    ) {
        val isSyn: Boolean get() = (flags and TCP_SYN) != 0
        val isAck: Boolean get() = (flags and TCP_ACK) != 0
        val isFin: Boolean get() = (flags and TCP_FIN) != 0
        val isRst: Boolean get() = (flags and TCP_RST) != 0

        fun payloadBytes(): ByteArray =
            if (payloadLength <= 0) ByteArray(0)
            else ip.raw.copyOfRange(payloadOffset, payloadOffset + payloadLength)
    }

    fun parseIpV4(buffer: ByteArray, length: Int): IpPacket? {
        if (length < 20) return null
        val version = (buffer[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihl = (buffer[0].toInt() and 0x0F) * 4
        if (ihl < 20 || ihl > length) return null
        val totalLen = (((buffer[2].toInt() and 0xFF) shl 8) or (buffer[3].toInt() and 0xFF))
            .coerceAtMost(length)
        if (totalLen < ihl) return null
        val proto = buffer[9].toInt() and 0xFF
        val src = buffer.copyOfRange(12, 16)
        val dst = buffer.copyOfRange(16, 20)
        return IpPacket(
            version = 4,
            headerLength = ihl,
            protocol = proto,
            totalLength = totalLen,
            srcIp = src,
            dstIp = dst,
            raw = buffer.copyOf(totalLen)
        )
    }

    fun parseUdp(ip: IpPacket): UdpPacket? {
        if (ip.protocol != PROTO_UDP) return null
        val off = ip.headerLength
        if (ip.totalLength < off + 8) return null
        val srcPort = readUInt16(ip.raw, off)
        val dstPort = readUInt16(ip.raw, off + 2)
        val udpLen = readUInt16(ip.raw, off + 4)
        val payloadLen = (udpLen - 8).coerceIn(0, ip.totalLength - (off + 8))
        return UdpPacket(
            ip = ip,
            srcPort = srcPort,
            dstPort = dstPort,
            payloadOffset = off + 8,
            payloadLength = payloadLen
        )
    }

    fun parseTcp(ip: IpPacket): TcpPacket? {
        if (ip.protocol != PROTO_TCP) return null
        val off = ip.headerLength
        if (ip.totalLength < off + 20) return null
        val srcPort = readUInt16(ip.raw, off)
        val dstPort = readUInt16(ip.raw, off + 2)
        val seq = readUInt32(ip.raw, off + 4)
        val ack = readUInt32(ip.raw, off + 8)
        val dataOffset = ((ip.raw[off + 12].toInt() ushr 4) and 0x0F) * 4
        if (dataOffset < 20 || off + dataOffset > ip.totalLength) return null
        val flags = ip.raw[off + 13].toInt() and 0xFF
        val win = readUInt16(ip.raw, off + 14)
        val payloadOff = off + dataOffset
        val payloadLen = (ip.totalLength - payloadOff).coerceAtLeast(0)
        return TcpPacket(
            ip = ip,
            srcPort = srcPort,
            dstPort = dstPort,
            seqNumber = seq,
            ackNumber = ack,
            headerLength = dataOffset,
            flags = flags,
            windowSize = win,
            payloadOffset = payloadOff,
            payloadLength = payloadLen
        )
    }

    fun buildUdpV4Packet(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipLen = 20
        val udpLen = 8 + payload.size
        val totalLen = ipLen + udpLen
        val pkt = ByteArray(totalLen)

        writeIpV4Header(pkt, totalLen, PROTO_UDP, srcIp, dstIp)
        writeUInt16(pkt, ipLen, srcPort)
        writeUInt16(pkt, ipLen + 2, dstPort)
        writeUInt16(pkt, ipLen + 4, udpLen)
        writeUInt16(pkt, ipLen + 6, 0)
        System.arraycopy(payload, 0, pkt, ipLen + 8, payload.size)

        val udpChecksum = computeTransportChecksum(srcIp, dstIp, PROTO_UDP, pkt, ipLen, udpLen)
        writeUInt16(pkt, ipLen + 6, if (udpChecksum == 0) 0xFFFF else udpChecksum)
        return pkt
    }

    fun buildTcpV4Packet(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seqNumber: Long,
        ackNumber: Long,
        flags: Int,
        windowSize: Int = 65535,
        payload: ByteArray = ByteArray(0)
    ): ByteArray {
        val ipLen = 20
        val tcpLen = 20 + payload.size
        val totalLen = ipLen + tcpLen
        val pkt = ByteArray(totalLen)

        writeIpV4Header(pkt, totalLen, PROTO_TCP, srcIp, dstIp)
        writeUInt16(pkt, ipLen, srcPort)
        writeUInt16(pkt, ipLen + 2, dstPort)
        writeUInt32(pkt, ipLen + 4, seqNumber)
        writeUInt32(pkt, ipLen + 8, ackNumber)
        pkt[ipLen + 12] = 0x50.toByte() // 5 * 4 = 20 bytes TCP header
        pkt[ipLen + 13] = (flags and 0xFF).toByte()
        writeUInt16(pkt, ipLen + 14, windowSize)
        writeUInt16(pkt, ipLen + 16, 0) // checksum placeholder
        writeUInt16(pkt, ipLen + 18, 0) // urgent pointer
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, pkt, ipLen + 20, payload.size)
        }

        val tcpChecksum = computeTransportChecksum(srcIp, dstIp, PROTO_TCP, pkt, ipLen, tcpLen)
        writeUInt16(pkt, ipLen + 16, tcpChecksum)
        return pkt
    }

    private fun writeIpV4Header(
        pkt: ByteArray,
        totalLen: Int,
        protocol: Int,
        srcIp: ByteArray,
        dstIp: ByteArray
    ) {
        pkt[0] = 0x45.toByte() // IPv4, IHL=5 (20 bytes)
        pkt[1] = 0x00
        writeUInt16(pkt, 2, totalLen)
        writeUInt16(pkt, 4, (System.nanoTime() and 0xFFFF).toInt())
        pkt[6] = 0x40.toByte() // Don't Fragment
        pkt[7] = 0x00
        pkt[8] = 64.toByte() // TTL
        pkt[9] = protocol.toByte()
        writeUInt16(pkt, 10, 0)
        System.arraycopy(srcIp, 0, pkt, 12, 4)
        System.arraycopy(dstIp, 0, pkt, 16, 4)
        val ipChecksum = computeChecksum(pkt, 0, 20)
        writeUInt16(pkt, 10, ipChecksum)
    }

    fun computeChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val word = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < end) {
            sum += (data[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    fun computeTransportChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        protocol: Int,
        packet: ByteArray,
        transportOffset: Int,
        transportLength: Int
    ): Int {
        var sum = 0L
        sum += ((srcIp[0].toInt() and 0xFF) shl 8) or (srcIp[1].toInt() and 0xFF)
        sum += ((srcIp[2].toInt() and 0xFF) shl 8) or (srcIp[3].toInt() and 0xFF)
        sum += ((dstIp[0].toInt() and 0xFF) shl 8) or (dstIp[1].toInt() and 0xFF)
        sum += ((dstIp[2].toInt() and 0xFF) shl 8) or (dstIp[3].toInt() and 0xFF)
        sum += protocol.toLong()
        sum += transportLength.toLong()

        var i = transportOffset
        val end = transportOffset + transportLength
        while (i + 1 < end) {
            sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (packet[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    fun ipToString(ip: ByteArray): String =
        "${ip[0].toInt() and 0xFF}.${ip[1].toInt() and 0xFF}.${ip[2].toInt() and 0xFF}.${ip[3].toInt() and 0xFF}"

    private fun readUInt16(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 8) or (buf[off + 1].toInt() and 0xFF)

    private fun readUInt32(buf: ByteArray, off: Int): Long =
        ((buf[off].toLong() and 0xFF) shl 24) or
            ((buf[off + 1].toLong() and 0xFF) shl 16) or
            ((buf[off + 2].toLong() and 0xFF) shl 8) or
            (buf[off + 3].toLong() and 0xFF)

    private fun writeUInt16(buf: ByteArray, off: Int, value: Int) {
        buf[off] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 1] = (value and 0xFF).toByte()
    }

    private fun writeUInt32(buf: ByteArray, off: Int, value: Long) {
        buf[off] = ((value ushr 24) and 0xFF).toByte()
        buf[off + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[off + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 3] = (value and 0xFF).toByte()
    }
}
