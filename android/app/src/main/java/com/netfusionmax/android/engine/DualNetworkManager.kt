package com.netfusionmax.android.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.netfusionmax.android.model.NetworkTelemetryState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Manages simultaneous Wi-Fi and 4G/5G cellular network handles on Android without root.
 *
 * Calling [requestCellularNetwork] with TRANSPORT_CELLULAR + NET_CAPABILITY_INTERNET asks
 * Android to keep the SIM cellular radio active alongside Wi-Fi so that permitted apps can
 * bind sockets directly to 4G/5G via [cellularNetwork]?.bindSocket(socket) while the rest
 * of the phone stays on Wi-Fi.
 */
class DualNetworkManager(context: Context) {

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager =
        appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    private val wifiNetRef = AtomicReference<Network?>(null)
    private val cellNetRef = AtomicReference<Network?>(null)
    private val started = AtomicBoolean(false)

    private val _telemetry = MutableStateFlow(NetworkTelemetryState())
    val telemetry: StateFlow<NetworkTelemetryState> = _telemetry.asStateFlow()

    val wifiNetwork: Network?
        get() = wifiNetRef.get()

    val cellularNetwork: Network?
        get() = cellNetRef.get()

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            wifiNetRef.set(network)
            refreshTelemetry()
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            wifiNetRef.set(network)
            refreshTelemetry(caps)
        }

        override fun onLost(network: Network) {
            if (wifiNetRef.get() == network) {
                wifiNetRef.set(null)
            }
            refreshTelemetry()
        }
    }

    private val cellularCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            cellNetRef.set(network)
            refreshTelemetry()
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            cellNetRef.set(network)
            refreshTelemetry()
        }

        override fun onLost(network: Network) {
            if (cellNetRef.get() == network) {
                cellNetRef.set(null)
            }
            refreshTelemetry()
        }

        override fun onUnavailable() {
            cellNetRef.set(null)
            refreshTelemetry()
        }
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return

        val wifiReq = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        val cellReq = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        runCatching { connectivityManager.registerNetworkCallback(wifiReq, wifiCallback) }
        // requestNetwork (not just register) actively brings up 4G/5G alongside Wi-Fi!
        runCatching { connectivityManager.requestNetwork(cellReq, cellularCallback) }
        refreshTelemetry()
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        runCatching { connectivityManager.unregisterNetworkCallback(wifiCallback) }
        runCatching { connectivityManager.unregisterNetworkCallback(cellularCallback) }
        wifiNetRef.set(null)
        cellNetRef.set(null)
        _telemetry.value = NetworkTelemetryState()
    }

    @Suppress("DEPRECATION")
    fun refreshTelemetry(latestWifiCaps: NetworkCapabilities? = null) {
        val wNet = wifiNetRef.get()
        val cNet = cellNetRef.get()

        var ssid = "Disconnected"
        var rssi = -100
        var linkSpeed = 0
        var freq = 0

        if (wNet != null) {
            val caps = latestWifiCaps ?: runCatching {
                connectivityManager.getNetworkCapabilities(wNet)
            }.getOrNull()

            val info: WifiInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                (caps?.transportInfo as? WifiInfo) ?: runCatching { wifiManager.connectionInfo }.getOrNull()
            } else {
                runCatching { wifiManager.connectionInfo }.getOrNull()
            }

            if (info != null) {
                val rawSsid = info.ssid?.trim('"').orEmpty()
                ssid = if (rawSsid.isBlank() || rawSsid == "<unknown ssid>") "Wi-Fi Connected" else rawSsid
                rssi = info.rssi.takeIf { it > -127 } ?: -70
                linkSpeed = info.linkSpeed.coerceAtLeast(0)
                freq = info.frequency.coerceAtLeast(0)
            } else {
                ssid = "Wi-Fi Connected"
                rssi = -65
            }
        }

        val band = when {
            freq in 2400..2500 -> "2.4 GHz"
            freq in 4900..5900 -> "5 GHz"
            freq >= 5925 -> "6 GHz"
            wNet != null -> "Active"
            else -> "--"
        }

        val signalPct = if (wNet != null) {
            ((rssi + 100).coerceIn(0, 50) * 2).coerceIn(0, 100)
        } else {
            0
        }

        val cellLabel = when {
            cNet != null -> "4G/5G Ready (Dual-Link Active)"
            else -> "Standby — Enable Mobile Data"
        }

        _telemetry.value = NetworkTelemetryState(
            wifiAvailable = wNet != null,
            wifiSsid = ssid,
            wifiRssiDbm = rssi,
            wifiSignalPercent = signalPct,
            wifiLinkSpeedMbps = linkSpeed,
            wifiFrequencyMhz = freq,
            wifiBand = band,
            cellularAvailable = cNet != null,
            cellularStateLabel = cellLabel,
            dualLinkReady = (wNet != null && cNet != null)
        )
    }

    companion object {
        @Volatile
        private var instance: DualNetworkManager? = null

        fun getInstance(context: Context): DualNetworkManager {
            return instance ?: synchronized(this) {
                instance ?: DualNetworkManager(context).also { instance = it }
            }
        }
    }
}
