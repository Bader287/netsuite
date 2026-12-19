package com.netfusionmax.android.model

import android.graphics.drawable.Drawable

enum class RoutingMode(val title: String, val subtitle: String) {
    CONTROL_4G_SPLIT(
        "Divided Mode (Wi-Fi + 4G Split)",
        "Whole phone stays on Wi-Fi. Only your permitted apps use 4G/5G."
    ),
    BOOST_BONDING(
        "Boost Mode (Wi-Fi + 4G Bond)",
        "Alternates sockets across Wi-Fi & 4G/5G with instant failover."
    )
}

enum class DnsPreset(val label: String, val primary: String, val secondary: String) {
    SYSTEM("System Default", "", ""),
    CLOUDFLARE("Cloudflare", "1.1.1.1", "1.0.0.1"),
    QUAD9("Quad9", "9.9.9.9", "149.112.112.112"),
    GOOGLE("Google DNS", "8.8.8.8", "8.8.4.4"),
    OPENDNS("OpenDNS", "208.67.222.222", "208.67.220.220")
}

data class AppSettings(
    val routingMode: RoutingMode = RoutingMode.CONTROL_4G_SPLIT,
    val permitted4gApps: Set<String> = emptySet(),
    val blockedFupApps: Set<String> = emptySet(),
    val dnsPreset: DnsPreset = DnsPreset.CLOUDFLARE,
    val autoFailover: Boolean = true,
    val wifiFupWarningGb: Float = 20.0f,
    val wifiDailyCapGb: Float = 28.0f,
    val cellularDailyCapGb: Float = 2.0f,
    val autoBlockOnFup: Boolean = false
)

data class NetworkTelemetryState(
    val wifiAvailable: Boolean = false,
    val wifiSsid: String = "Disconnected",
    val wifiRssiDbm: Int = -100,
    val wifiSignalPercent: Int = 0,
    val wifiLinkSpeedMbps: Int = 0,
    val wifiFrequencyMhz: Int = 0,
    val wifiBand: String = "--",
    val cellularAvailable: Boolean = false,
    val cellularStateLabel: String = "Standby",
    val dualLinkReady: Boolean = false
)

data class VpnRuntimeState(
    val isRunning: Boolean = false,
    val mode: RoutingMode = RoutingMode.CONTROL_4G_SPLIT,
    val activeTcpFlows: Int = 0,
    val activeUdpFlows: Int = 0,
    val routed4gBytes: Long = 0L,
    val routedWifiBytes: Long = 0L,
    val blockedPackets: Long = 0L,
    val rxSpeedKbps: Float = 0f,
    val txSpeedKbps: Float = 0f,
    val statusMessage: String = "Idle — Whole phone on default Wi-Fi"
)

data class InstalledAppItem(
    val packageName: String,
    val appName: String,
    val uid: Int,
    val isGame: Boolean,
    val icon: Drawable? = null,
    val wifiBytesToday: Long = 0L,
    val cellularBytesToday: Long = 0L
)

data class QuotaSummary(
    val hasUsagePermission: Boolean = false,
    val wifiBytesToday: Long = 0L,
    val cellularBytesToday: Long = 0L,
    val perUidWifiBytes: Map<Int, Long> = emptyMap(),
    val perUidCellularBytes: Map<Int, Long> = emptyMap()
)

data class PingEndpointResult(
    val name: String,
    val host: String,
    val port: Int,
    val wifiMs: Int? = null,
    val cellularMs: Int? = null,
    val jitterMs: Int = 0
)

data class BufferbloatResult(
    val interfaceUsed: String,
    val downloadMbps: Float,
    val idlePingMs: Int,
    val loadedPingMs: Int,
    val bloatDeltaMs: Int,
    val grade: String
)

data class DnsBenchmarkResult(
    val preset: DnsPreset,
    val latencyMs: Int?
)
