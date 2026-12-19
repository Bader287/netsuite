package com.netfusionmax.android.engine

import android.net.Network
import com.netfusionmax.android.model.BufferbloatResult
import com.netfusionmax.android.model.DnsBenchmarkResult
import com.netfusionmax.android.model.DnsPreset
import com.netfusionmax.android.model.PingEndpointResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs

/**
 * Speed & Bufferbloat Grader, Side-by-Side Wi-Fi vs. 4G Game Ping Matrix, and Smart DNS Benchmarker.
 */
object SpeedPingLab {

    private val GAME_ENDPOINTS = listOf(
        Triple("Cloudflare", "1.1.1.1", 443),
        Triple("Google DNS", "8.8.8.8", 443),
        Triple("Quad9", "9.9.9.9", 443),
        Triple("Riot Games", "riotgames.com", 443),
        Triple("Steam CDN", "steampowered.com", 443),
        Triple("Discord", "discord.com", 443),
        Triple("Twitch", "twitch.tv", 443),
        Triple("GitHub", "github.com", 443)
    )

    fun gradeBufferbloat(deltaMs: Int): String = when {
        deltaMs <= 5 -> "A+"
        deltaMs <= 15 -> "A"
        deltaMs <= 35 -> "B"
        deltaMs <= 65 -> "C"
        deltaMs <= 120 -> "D"
        else -> "F"
    }

    suspend fun probeTcpLatencyMs(host: String, port: Int, network: Network?, timeoutMs: Int = 2500): Int? =
        withContext(Dispatchers.IO) {
            runCatching {
                val sock = network?.socketFactory?.createSocket() ?: Socket()
                sock.use { s ->
                    val start = System.nanoTime()
                    s.connect(InetSocketAddress(host, port), timeoutMs)
                    ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
                }
            }.getOrNull()
        }

    suspend fun runPingMatrix(wifiNet: Network?, cellNet: Network?): List<PingEndpointResult> =
        coroutineScope {
            GAME_ENDPOINTS.map { (name, host, port) ->
                async(Dispatchers.IO) {
                    val w1 = if (wifiNet != null) probeTcpLatencyMs(host, port, wifiNet) else null
                    val w2 = if (wifiNet != null && w1 != null) probeTcpLatencyMs(host, port, wifiNet) else null
                    val c1 = if (cellNet != null) probeTcpLatencyMs(host, port, cellNet) else null
                    val avgWifi = when {
                        w1 != null && w2 != null -> (w1 + w2) / 2
                        else -> w1
                    }
                    val jitter = if (w1 != null && w2 != null) abs(w1 - w2) else 0
                    PingEndpointResult(
                        name = name,
                        host = host,
                        port = port,
                        wifiMs = avgWifi,
                        cellularMs = c1,
                        jitterMs = jitter
                    )
                }
            }.awaitAll()
        }

    suspend fun runDnsBenchmark(preferredNet: Network?): List<DnsBenchmarkResult> = coroutineScope {
        DnsPreset.entries
            .filter { it.primary.isNotBlank() }
            .map { preset ->
                async(Dispatchers.IO) {
                    val ms = probeTcpLatencyMs(preset.primary, 53, preferredNet, timeoutMs = 2000)
                        ?: probeTcpLatencyMs(preset.primary, 443, preferredNet, timeoutMs = 2000)
                    DnsBenchmarkResult(preset, ms)
                }
            }
            .awaitAll()
            .sortedBy { it.latencyMs ?: Int.MAX_VALUE }
    }

    suspend fun runBufferbloatTest(label: String, network: Network?): BufferbloatResult =
        withContext(Dispatchers.IO) {
            val idleSamples = (1..3).mapNotNull { probeTcpLatencyMs("1.1.1.1", 443, network) }
            val idlePing = if (idleSamples.isNotEmpty()) idleSamples.average().toInt() else 25

            val loadedPings = mutableListOf<Int>()
            var downloadedBytes = 0L
            val startNs = System.nanoTime()

            coroutineScope {
                val loadJob = async(Dispatchers.IO) {
                    val url = URL("https://speed.cloudflare.com/__down?bytes=6000000")
                    val conn = ((network?.openConnection(url) ?: url.openConnection()) as HttpsURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 8000
                    }
                    try {
                        conn.inputStream.use { stream ->
                            val buf = ByteArray(16384)
                            while (true) {
                                val r = stream.read(buf)
                                if (r <= 0) break
                                downloadedBytes += r
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }

                val pingJob = async(Dispatchers.IO) {
                    repeat(4) {
                        probeTcpLatencyMs("1.1.1.1", 443, network)?.let { loadedPings.add(it) }
                    }
                }

                runCatching { loadJob.await() }
                runCatching { pingJob.await() }
            }

            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.1)
            val mbps = ((downloadedBytes * 8.0) / (elapsedSec * 1_000_000.0)).toFloat()
            val loadedPing = if (loadedPings.isNotEmpty()) loadedPings.average().toInt() else idlePing
            val delta = (loadedPing - idlePing).coerceAtLeast(0)

            BufferbloatResult(
                interfaceUsed = label,
                downloadMbps = mbps,
                idlePingMs = idlePing,
                loadedPingMs = loadedPing,
                bloatDeltaMs = delta,
                grade = gradeBufferbloat(delta)
            )
        }
}
