package com.netfusionmax.android

import com.netfusionmax.android.engine.PacketParser
import com.netfusionmax.android.engine.QuotaFupManager
import com.netfusionmax.android.engine.SpeedPingLab
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketParserTest {

    @Test
    fun buildAndParseUdpV4Packet_roundTripSucceeds() {
        val srcIp = byteArrayOf(10, 250.toByte(), 0, 2)
        val dstIp = byteArrayOf(1, 1, 1, 1)
        val payload = "netfusion-dns-query".toByteArray()

        val raw = PacketParser.buildUdpV4Packet(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 54321,
            dstPort = 53,
            payload = payload
        )

        val ip = PacketParser.parseIpV4(raw, raw.size)
        assertNotNull(ip)
        assertEquals(4, ip!!.version)
        assertEquals(PacketParser.PROTO_UDP, ip.protocol)
        assertEquals("10.250.0.2", ip.srcIpString())
        assertEquals("1.1.1.1", ip.dstIpString())
        assertEquals(0, PacketParser.computeChecksum(raw, 0, 20))

        val udp = PacketParser.parseUdp(ip)
        assertNotNull(udp)
        assertEquals(54321, udp!!.srcPort)
        assertEquals(53, udp.dstPort)
        assertArrayEquals(payload, udp.payloadBytes())
    }

    @Test
    fun buildAndParseTcpV4Packet_roundTripAndFlagsSucceed() {
        val srcIp = byteArrayOf(10, 250.toByte(), 0, 2)
        val dstIp = byteArrayOf(8, 8, 8, 8)
        val payload = "GET / HTTP/1.1\r\n\r\n".toByteArray()

        val raw = PacketParser.buildTcpV4Packet(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 44123,
            dstPort = 443,
            seqNumber = 1000200300L,
            ackNumber = 3000400500L,
            flags = PacketParser.TCP_PSH or PacketParser.TCP_ACK,
            payload = payload
        )

        val ip = PacketParser.parseIpV4(raw, raw.size)
        assertNotNull(ip)
        assertEquals(0, PacketParser.computeChecksum(raw, 0, 20))

        val tcp = PacketParser.parseTcp(ip!!)
        assertNotNull(tcp)
        assertEquals(44123, tcp!!.srcPort)
        assertEquals(443, tcp.dstPort)
        assertEquals(1000200300L, tcp.seqNumber)
        assertEquals(3000400500L, tcp.ackNumber)
        assertTrue(tcp.isAck)
        assertArrayEquals(payload, tcp.payloadBytes())
        assertEquals(
            0,
            PacketParser.computeTransportChecksum(
                srcIp, dstIp, PacketParser.PROTO_TCP, raw, 20, raw.size - 20
            )
        )
    }

    @Test
    fun parseIpV4_rejectsTruncatedAndIpv6Packets() {
        assertNull(PacketParser.parseIpV4(ByteArray(10), 10))
        val ipv6 = ByteArray(40)
        ipv6[0] = 0x60.toByte()
        assertNull(PacketParser.parseIpV4(ipv6, ipv6.size))
    }

    @Test
    fun tcpControlFlags_parseSynFinRstCorrectly() {
        val srcIp = byteArrayOf(10, 0, 0, 1)
        val dstIp = byteArrayOf(1, 1, 1, 1)
        val syn = PacketParser.buildTcpV4Packet(srcIp, dstIp, 1234, 443, 1L, 0L, PacketParser.TCP_SYN)
        val parsedSyn = PacketParser.parseTcp(PacketParser.parseIpV4(syn, syn.size)!!)!!
        assertTrue(parsedSyn.isSyn && !parsedSyn.isAck && !parsedSyn.isFin && !parsedSyn.isRst)

        val rst = PacketParser.buildTcpV4Packet(srcIp, dstIp, 443, 1234, 0L, 2L, PacketParser.TCP_RST or PacketParser.TCP_ACK)
        val parsedRst = PacketParser.parseTcp(PacketParser.parseIpV4(rst, rst.size)!!)!!
        assertTrue(parsedRst.isRst && parsedRst.isAck)
    }

    @Test
    fun bufferbloatGrading_assignsExpectedGrades() {
        assertEquals("A+", SpeedPingLab.gradeBufferbloat(3))
        assertEquals("A", SpeedPingLab.gradeBufferbloat(12))
        assertEquals("B", SpeedPingLab.gradeBufferbloat(28))
        assertEquals("C", SpeedPingLab.gradeBufferbloat(55))
        assertEquals("D", SpeedPingLab.gradeBufferbloat(95))
        assertEquals("F", SpeedPingLab.gradeBufferbloat(180))
    }

    @Test
    fun formatBytes_scalesUnitsProperly() {
        assertEquals("512 B", QuotaFupManager.formatBytes(512))
        assertEquals("1.0 KB", QuotaFupManager.formatBytes(1024))
        assertEquals("1.0 MB", QuotaFupManager.formatBytes(1024L * 1024L))
        assertEquals("2.00 GB", QuotaFupManager.formatBytes(2L * 1024L * 1024L * 1024L))
    }
}
