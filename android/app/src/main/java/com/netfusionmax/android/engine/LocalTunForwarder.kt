package com.netfusionmax.android.engine

import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import com.netfusionmax.android.model.RoutingMode
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Local offline userspace IPv4 TCP + UDP TUN packet router.
 *
 * - In [RoutingMode.CONTROL_4G_SPLIT], only permitted 4G apps and blocked FUP apps enter the TUN.
 *   Permitted apps are bound directly to 4G/5G via [Network.bindSocket]; blocked apps are dropped.
 *   All other apps bypass the VPN completely and remain on native Wi-Fi.
 * - In [RoutingMode.BOOST_BONDING], flows alternate across Wi-Fi and 4G/5G with automatic failover.
 */
class LocalTunForwarder(
    private val vpnService: VpnService,
    private val tunFd: FileDescriptor,
    private val dualNetworkManager: DualNetworkManager,
    private val connectivityManager: ConnectivityManager,
    private val mode: RoutingMode,
    private val autoFailover: Boolean,
    private val blockedUids: Set<Int>,
    private val onStatsUpdate: (tcp: Int, udp: Int, cellBytes: Long, wifiBytes: Long, blocked: Long, rxKbps: Float, txKbps: Float) -> Unit
) {

    data class FlowKey(val proto: Int, val srcPort: Int, val dstIp: String, val dstPort: Int)

    private class UdpSession(
        val key: FlowKey,
        val clientIp: ByteArray,
        val dstIpBytes: ByteArray,
        val socket: DatagramSocket,
        val usedCellular: Boolean,
        @Volatile var lastActiveMs: Long = System.currentTimeMillis()
    )

    private class TcpSession(
        val key: FlowKey,
        val clientIp: ByteArray,
        val dstIpBytes: ByteArray,
        val socket: Socket,
        val usedCellular: Boolean,
        var serverSeq: Long,
        var clientNextSeq: Long,
        @Volatile var closed: Boolean = false,
        @Volatile var lastActiveMs: Long = System.currentTimeMillis()
    )

    private val running = AtomicBoolean(false)
    private val writeLock = Any()
    private val tunIn = FileInputStream(tunFd)
    private val tunOut = FileOutputStream(tunFd)

    private val udpSessions = ConcurrentHashMap<FlowKey, UdpSession>()
    private val tcpSessions = ConcurrentHashMap<FlowKey, TcpSession>()
    private val roundRobinCounter = AtomicInteger(0)

    private val cellBytes = AtomicLong(0L)
    private val wifiBytes = AtomicLong(0L)
    private val blockedPackets = AtomicLong(0L)
    private val windowRxBytes = AtomicLong(0L)
    private val windowTxBytes = AtomicLong(0L)

    private val workerPool = Executors.newCachedThreadPool()
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    fun start() {
        if (!running.compareAndSet(false, true)) return

        // Periodic stats + idle flow reaper (1s interval)
        scheduler.scheduleWithFixedDelay({
            reapIdleSessions()
            val rxKbps = (windowRxBytes.getAndSet(0L) * 8f) / 1000f
            val txKbps = (windowTxBytes.getAndSet(0L) * 8f) / 1000f
            onStatsUpdate(
                tcpSessions.size,
                udpSessions.size,
                cellBytes.get(),
                wifiBytes.get(),
                blockedPackets.get(),
                rxKbps,
                txKbps
            )
        }, 1, 1, TimeUnit.SECONDS)

        workerPool.execute { readTunLoop() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { scheduler.shutdownNow() }
        udpSessions.values.forEach { runCatching { it.socket.close() } }
        udpSessions.clear()
        tcpSessions.values.forEach {
            it.closed = true
            runCatching { it.socket.close() }
        }
        tcpSessions.clear()
        runCatching { tunIn.close() }
        runCatching { tunOut.close() }
        runCatching { workerPool.shutdownNow() }
    }

    private fun readTunLoop() {
        val buf = ByteArray(32767)
        while (running.get()) {
            val len = try {
                tunIn.read(buf)
            } catch (_: Exception) {
                if (!running.get()) break
                continue
            }
            if (len <= 0) continue

            val ip = PacketParser.parseIpV4(buf, len) ?: continue
            when (ip.protocol) {
                PacketParser.PROTO_UDP -> {
                    val udp = PacketParser.parseUdp(ip) ?: continue
                    if (isBlockedConnection(PacketParser.PROTO_UDP, ip.srcInet, udp.srcPort, ip.dstInet, udp.dstPort)) {
                        blockedPackets.incrementAndGet()
                        continue
                    }
                    handleUdp(udp)
                }

                PacketParser.PROTO_TCP -> {
                    val tcp = PacketParser.parseTcp(ip) ?: continue
                    if (isBlockedConnection(PacketParser.PROTO_TCP, ip.srcInet, tcp.srcPort, ip.dstInet, tcp.dstPort)) {
                        blockedPackets.incrementAndGet()
                        sendTcpRst(tcp)
                        continue
                    }
                    handleTcp(tcp)
                }
            }
        }
    }

    private fun isBlockedConnection(
        proto: Int,
        src: InetAddress,
        srcPort: Int,
        dst: InetAddress,
        dstPort: Int
    ): Boolean {
        if (blockedUids.isEmpty()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uid = runCatching {
                connectivityManager.getConnectionOwnerUid(
                    proto,
                    InetSocketAddress(src, srcPort),
                    InetSocketAddress(dst, dstPort)
                )
            }.getOrDefault(-1)
            if (uid >= 0 && blockedUids.contains(uid)) return true
        }
        return false
    }

    private fun selectTargetNetwork(): Pair<Network?, Boolean> {
        val cell = dualNetworkManager.cellularNetwork
        val wifi = dualNetworkManager.wifiNetwork

        return when (mode) {
            RoutingMode.CONTROL_4G_SPLIT -> {
                if (cell != null) Pair(cell, true)
                else if (autoFailover && wifi != null) Pair(wifi, false)
                else Pair(null, false)
            }

            RoutingMode.BOOST_BONDING -> {
                if (wifi != null && cell != null) {
                    val useCell = (roundRobinCounter.getAndIncrement() % 2) == 1
                    if (useCell) Pair(cell, true) else Pair(wifi, false)
                } else if (cell != null) {
                    Pair(cell, true)
                } else {
                    Pair(wifi, false)
                }
            }
        }
    }

    private fun handleUdp(udp: PacketParser.UdpPacket) {
        val key = FlowKey(PacketParser.PROTO_UDP, udp.srcPort, udp.ip.dstIpString(), udp.dstPort)
        val payload = udp.payloadBytes()
        windowTxBytes.addAndGet(payload.size.toLong())

        val existing = udpSessions[key]
        if (existing != null && !existing.socket.isClosed) {
            existing.lastActiveMs = System.currentTimeMillis()
            recordBytes(existing.usedCellular, payload.size.toLong())
            workerPool.execute {
                runCatching {
                    val dg = DatagramPacket(payload, payload.size, udp.ip.dstInet, udp.dstPort)
                    existing.socket.send(dg)
                }
            }
            return
        }

        if (udpSessions.size >= MAX_UDP_SESSIONS) return

        workerPool.execute {
            val (net, isCell) = selectTargetNetwork()
            if (net == null && !autoFailover) return@execute
            val sock = DatagramSocket()
            try {
                vpnService.protect(sock)
                net?.bindSocket(sock)
                sock.soTimeout = UDP_SOCKET_TIMEOUT_MS
                val session = UdpSession(
                    key = key,
                    clientIp = udp.ip.srcIp,
                    dstIpBytes = udp.ip.dstIp,
                    socket = sock,
                    usedCellular = isCell
                )
                udpSessions[key] = session
                recordBytes(isCell, payload.size.toLong())
                sock.send(DatagramPacket(payload, payload.size, udp.ip.dstInet, udp.dstPort))

                val rxBuf = ByteArray(16384)
                while (running.get() && !sock.isClosed) {
                    val rxPkt = DatagramPacket(rxBuf, rxBuf.size)
                    try {
                        sock.receive(rxPkt)
                    } catch (_: java.net.SocketTimeoutException) {
                        if (System.currentTimeMillis() - session.lastActiveMs > UDP_IDLE_MS) break
                        continue
                    }
                    session.lastActiveMs = System.currentTimeMillis()
                    val data = rxBuf.copyOf(rxPkt.length)
                    windowRxBytes.addAndGet(data.size.toLong())
                    recordBytes(isCell, data.size.toLong())

                    val reply = PacketParser.buildUdpV4Packet(
                        srcIp = session.dstIpBytes,
                        dstIp = session.clientIp,
                        srcPort = key.dstPort,
                        dstPort = key.srcPort,
                        payload = data
                    )
                    writeTun(reply)
                }
            } catch (_: Exception) {
                // Socket closed or unreachable
            } finally {
                udpSessions.remove(key)
                runCatching { sock.close() }
            }
        }
    }

    private fun handleTcp(tcp: PacketParser.TcpPacket) {
        val key = FlowKey(PacketParser.PROTO_TCP, tcp.srcPort, tcp.ip.dstIpString(), tcp.dstPort)

        if (tcp.isRst) {
            closeTcpSession(key)
            return
        }

        if (tcp.isSyn && !tcp.isAck) {
            // New outgoing TCP connection
            if (tcpSessions.containsKey(key) || tcpSessions.size >= MAX_TCP_SESSIONS) return
            workerPool.execute { openTcpSession(key, tcp) }
            return
        }

        val session = tcpSessions[key] ?: run {
            if (!tcp.isFin) sendTcpRst(tcp)
            return
        }

        session.lastActiveMs = System.currentTimeMillis()

        if (tcp.payloadLength > 0) {
            val payload = tcp.payloadBytes()
            val expectedSeq = session.clientNextSeq
            if (tcp.seqNumber == expectedSeq) {
                session.clientNextSeq = (expectedSeq + payload.size) and 0xFFFFFFFFL
                windowTxBytes.addAndGet(payload.size.toLong())
                recordBytes(session.usedCellular, payload.size.toLong())

                workerPool.execute {
                    try {
                        session.socket.getOutputStream().write(payload)
                        session.socket.getOutputStream().flush()
                        val ackPkt = PacketParser.buildTcpV4Packet(
                            srcIp = session.dstIpBytes,
                            dstIp = session.clientIp,
                            srcPort = key.dstPort,
                            dstPort = key.srcPort,
                            seqNumber = session.serverSeq,
                            ackNumber = session.clientNextSeq,
                            flags = PacketParser.TCP_ACK
                        )
                        writeTun(ackPkt)
                    } catch (_: Exception) {
                        sendTcpRst(tcp)
                        closeTcpSession(key)
                    }
                }
            } else {
                // Duplicate / out-of-order retransmit: re-ACK current expected seq
                val ackPkt = PacketParser.buildTcpV4Packet(
                    srcIp = session.dstIpBytes,
                    dstIp = session.clientIp,
                    srcPort = key.dstPort,
                    dstPort = key.srcPort,
                    seqNumber = session.serverSeq,
                    ackNumber = session.clientNextSeq,
                    flags = PacketParser.TCP_ACK
                )
                writeTun(ackPkt)
            }
        }

        if (tcp.isFin) {
            session.clientNextSeq = (session.clientNextSeq + 1) and 0xFFFFFFFFL
            val finAck = PacketParser.buildTcpV4Packet(
                srcIp = session.dstIpBytes,
                dstIp = session.clientIp,
                srcPort = key.dstPort,
                dstPort = key.srcPort,
                seqNumber = session.serverSeq,
                ackNumber = session.clientNextSeq,
                flags = PacketParser.TCP_FIN or PacketParser.TCP_ACK
            )
            writeTun(finAck)
            closeTcpSession(key)
        }
    }

    private fun openTcpSession(key: FlowKey, syn: PacketParser.TcpPacket) {
        val (primaryNet, isCell) = selectTargetNetwork()
        if (primaryNet == null && !autoFailover) {
            sendTcpRst(syn)
            return
        }
        var sock = Socket()
        var usedCell = isCell
        try {
            vpnService.protect(sock)
            primaryNet?.bindSocket(sock)
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(syn.ip.dstInet, syn.dstPort), TCP_CONNECT_TIMEOUT_MS)
        } catch (_: Exception) {
            runCatching { sock.close() }
            // Automatic failover to alternate link if enabled
            val fallbackNet = if (isCell) dualNetworkManager.wifiNetwork else dualNetworkManager.cellularNetwork
            if (autoFailover && fallbackNet != null) {
                sock = Socket()
                usedCell = !isCell
                try {
                    vpnService.protect(sock)
                    fallbackNet.bindSocket(sock)
                    sock.tcpNoDelay = true
                    sock.connect(InetSocketAddress(syn.ip.dstInet, syn.dstPort), TCP_CONNECT_TIMEOUT_MS)
                } catch (_: Exception) {
                    runCatching { sock.close() }
                    sendTcpRst(syn)
                    return
                }
            } else {
                sendTcpRst(syn)
                return
            }
        }

        val initialServerSeq = (Random.nextLong(1000L, 0x7FFFFFFFL)) and 0xFFFFFFFFL
        val session = TcpSession(
            key = key,
            clientIp = syn.ip.srcIp,
            dstIpBytes = syn.ip.dstIp,
            socket = sock,
            usedCellular = usedCell,
            serverSeq = (initialServerSeq + 1) and 0xFFFFFFFFL,
            clientNextSeq = (syn.seqNumber + 1) and 0xFFFFFFFFL
        )
        tcpSessions[key] = session

        // Send SYN-ACK back to the Android app
        val synAck = PacketParser.buildTcpV4Packet(
            srcIp = session.dstIpBytes,
            dstIp = session.clientIp,
            srcPort = key.dstPort,
            dstPort = key.srcPort,
            seqNumber = initialServerSeq,
            ackNumber = session.clientNextSeq,
            flags = PacketParser.TCP_SYN or PacketParser.TCP_ACK
        )
        writeTun(synAck)

        // Downstream reader loop (upstream server -> Android app)
        try {
            val input = sock.getInputStream()
            val rxBuf = ByteArray(1360) // Safe MSS below 1500 MTU
            while (running.get() && !session.closed && !sock.isClosed) {
                val read = input.read(rxBuf)
                if (read < 0) break
                if (read == 0) continue
                session.lastActiveMs = System.currentTimeMillis()
                val chunk = rxBuf.copyOf(read)
                windowRxBytes.addAndGet(read.toLong())
                recordBytes(usedCell, read.toLong())

                val dataPkt = PacketParser.buildTcpV4Packet(
                    srcIp = session.dstIpBytes,
                    dstIp = session.clientIp,
                    srcPort = key.dstPort,
                    dstPort = key.srcPort,
                    seqNumber = session.serverSeq,
                    ackNumber = session.clientNextSeq,
                    flags = PacketParser.TCP_PSH or PacketParser.TCP_ACK,
                    payload = chunk
                )
                session.serverSeq = (session.serverSeq + read) and 0xFFFFFFFFL
                writeTun(dataPkt)
            }
            if (!session.closed) {
                val finPkt = PacketParser.buildTcpV4Packet(
                    srcIp = session.dstIpBytes,
                    dstIp = session.clientIp,
                    srcPort = key.dstPort,
                    dstPort = key.srcPort,
                    seqNumber = session.serverSeq,
                    ackNumber = session.clientNextSeq,
                    flags = PacketParser.TCP_FIN or PacketParser.TCP_ACK
                )
                writeTun(finPkt)
            }
        } catch (_: Exception) {
            // Connection closed
        } finally {
            closeTcpSession(key)
        }
    }

    private fun closeTcpSession(key: FlowKey) {
        val s = tcpSessions.remove(key) ?: return
        s.closed = true
        runCatching { s.socket.close() }
    }

    private fun sendTcpRst(tcp: PacketParser.TcpPacket) {
        val rst = PacketParser.buildTcpV4Packet(
            srcIp = tcp.ip.dstIp,
            dstIp = tcp.ip.srcIp,
            srcPort = tcp.dstPort,
            dstPort = tcp.srcPort,
            seqNumber = tcp.ackNumber,
            ackNumber = (tcp.seqNumber + 1) and 0xFFFFFFFFL,
            flags = PacketParser.TCP_RST or PacketParser.TCP_ACK
        )
        writeTun(rst)
    }

    private fun writeTun(packet: ByteArray) {
        if (!running.get()) return
        synchronized(writeLock) {
            runCatching { tunOut.write(packet) }
        }
    }

    private fun recordBytes(usedCellular: Boolean, count: Long) {
        if (usedCellular) cellBytes.addAndGet(count) else wifiBytes.addAndGet(count)
    }

    private fun reapIdleSessions() {
        val now = System.currentTimeMillis()
        udpSessions.entries.removeIf { (_, s) ->
            val expired = (now - s.lastActiveMs) > UDP_IDLE_MS
            if (expired) runCatching { s.socket.close() }
            expired
        }
        tcpSessions.entries.removeIf { (_, s) ->
            val expired = s.closed || (now - s.lastActiveMs) > TCP_IDLE_MS
            if (expired) {
                s.closed = true
                runCatching { s.socket.close() }
            }
            expired
        }
    }

    companion object {
        private const val MAX_UDP_SESSIONS = 256
        private const val MAX_TCP_SESSIONS = 256
        private const val TCP_CONNECT_TIMEOUT_MS = 6000
        private const val UDP_SOCKET_TIMEOUT_MS = 10000
        private const val UDP_IDLE_MS = 45_000L
        private const val TCP_IDLE_MS = 120_000L
    }
}
