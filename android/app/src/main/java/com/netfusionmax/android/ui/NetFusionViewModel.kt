package com.netfusionmax.android.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netfusionmax.android.data.AppInventoryRepository
import com.netfusionmax.android.data.SettingsStore
import com.netfusionmax.android.engine.DualNetworkManager
import com.netfusionmax.android.engine.NetFusionVpnService
import com.netfusionmax.android.engine.QuotaFupManager
import com.netfusionmax.android.engine.SpeedPingLab
import com.netfusionmax.android.model.AppSettings
import com.netfusionmax.android.model.BufferbloatResult
import com.netfusionmax.android.model.DnsBenchmarkResult
import com.netfusionmax.android.model.DnsPreset
import com.netfusionmax.android.model.InstalledAppItem
import com.netfusionmax.android.model.NetworkTelemetryState
import com.netfusionmax.android.model.PingEndpointResult
import com.netfusionmax.android.model.QuotaSummary
import com.netfusionmax.android.model.RoutingMode
import com.netfusionmax.android.model.VpnRuntimeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class NetFusionViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsStore = SettingsStore(appContext)
    private val dualNet = DualNetworkManager.getInstance(appContext)
    private val quotaManager = QuotaFupManager(appContext)
    private val appRepo = AppInventoryRepository(appContext)

    val settings: StateFlow<AppSettings> = settingsStore.settings
    val telemetry: StateFlow<NetworkTelemetryState> = dualNet.telemetry
    val vpnState: StateFlow<VpnRuntimeState> = NetFusionVpnService.runtimeState

    private val _apps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val apps: StateFlow<List<InstalledAppItem>> = _apps.asStateFlow()

    private val _appsLoading = MutableStateFlow(true)
    val appsLoading: StateFlow<Boolean> = _appsLoading.asStateFlow()

    private val _quota = MutableStateFlow(QuotaSummary())
    val quota: StateFlow<QuotaSummary> = _quota.asStateFlow()

    private val _rxHistory = MutableStateFlow(List(24) { 0f })
    val rxHistory: StateFlow<List<Float>> = _rxHistory.asStateFlow()

    private val _pingResults = MutableStateFlow<List<PingEndpointResult>>(emptyList())
    val pingResults: StateFlow<List<PingEndpointResult>> = _pingResults.asStateFlow()

    private val _pingBusy = MutableStateFlow(false)
    val pingBusy: StateFlow<Boolean> = _pingBusy.asStateFlow()

    private val _bloatResult = MutableStateFlow<BufferbloatResult?>(null)
    val bloatResult: StateFlow<BufferbloatResult?> = _bloatResult.asStateFlow()

    private val _bloatBusy = MutableStateFlow(false)
    val bloatBusy: StateFlow<Boolean> = _bloatBusy.asStateFlow()

    private val _dnsResults = MutableStateFlow<List<DnsBenchmarkResult>>(emptyList())
    val dnsResults: StateFlow<List<DnsBenchmarkResult>> = _dnsResults.asStateFlow()

    private val _dnsBusy = MutableStateFlow(false)
    val dnsBusy: StateFlow<Boolean> = _dnsBusy.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        dualNet.start()
        refreshAppsAndQuota()
        startTelemetryTicker()
    }

    private fun startTelemetryTicker() {
        viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                dualNet.refreshTelemetry()
                val curRx = vpnState.value.rxSpeedKbps
                _rxHistory.value = (_rxHistory.value.drop(1) + curRx)
                delay(1200L)
            }
        }
    }

    fun refreshAppsAndQuota() {
        viewModelScope.launch(Dispatchers.IO) {
            _appsLoading.value = true
            val q = quotaManager.readTodayQuota()
            _quota.value = q
            _apps.value = appRepo.loadLaunchableApps(q.perUidWifiBytes, q.perUidCellularBytes)
            _appsLoading.value = false
        }
    }

    fun refreshQuotaOnly() {
        viewModelScope.launch(Dispatchers.IO) {
            val q = quotaManager.readTodayQuota()
            _quota.value = q
            if (_apps.value.isNotEmpty()) {
                _apps.value = _apps.value.map { item ->
                    item.copy(
                        wifiBytesToday = q.perUidWifiBytes[item.uid] ?: 0L,
                        cellularBytesToday = q.perUidCellularBytes[item.uid] ?: 0L
                    )
                }
            }
        }
    }

    fun setRoutingMode(mode: RoutingMode) {
        settingsStore.update { it.copy(routingMode = mode) }
        NetFusionVpnService.reloadIfRunning(appContext)
        showToast("Switched to ${mode.title}")
    }

    fun setAutoFailover(enabled: Boolean) {
        settingsStore.update { it.copy(autoFailover = enabled) }
        NetFusionVpnService.reloadIfRunning(appContext)
    }

    fun setDnsPreset(preset: DnsPreset) {
        settingsStore.update { it.copy(dnsPreset = preset) }
        NetFusionVpnService.reloadIfRunning(appContext)
        showToast("DNS set to ${preset.label}")
    }

    fun toggle4gApp(packageName: String, appName: String) {
        val next = settingsStore.toggle4gApp(packageName)
        NetFusionVpnService.reloadIfRunning(appContext)
        val enabled = next.permitted4gApps.contains(packageName)
        showToast(if (enabled) "$appName → Routed to 4G/5G" else "$appName → Back on Wi-Fi")
    }

    fun toggleBlockedApp(packageName: String, appName: String) {
        val next = settingsStore.toggleBlockedApp(packageName)
        NetFusionVpnService.reloadIfRunning(appContext)
        val blocked = next.blockedFupApps.contains(packageName)
        showToast(if (blocked) "$appName → Internet Blocked (0 B)" else "$appName → Unblocked")
    }

    fun updateQuotas(wifiFupGb: Float, wifiCapGb: Float, cellCapGb: Float, autoBlock: Boolean) {
        settingsStore.update {
            it.copy(
                wifiFupWarningGb = wifiFupGb.coerceIn(1f, 500f),
                wifiDailyCapGb = wifiCapGb.coerceIn(wifiFupGb, 1000f),
                cellularDailyCapGb = cellCapGb.coerceIn(0.2f, 200f),
                autoBlockOnFup = autoBlock
            )
        }
        showToast("FUP & quota thresholds saved")
    }

    fun startVpnEngine() {
        NetFusionVpnService.start(appContext)
    }

    fun stopVpnEngine() {
        NetFusionVpnService.stop(appContext)
        showToast("NetFusion Max stopped — whole phone on Wi-Fi")
    }

    fun runPingMatrix() {
        if (_pingBusy.value) return
        viewModelScope.launch {
            _pingBusy.value = true
            _pingResults.value = SpeedPingLab.runPingMatrix(
                wifiNet = dualNet.wifiNetwork,
                cellNet = dualNet.cellularNetwork
            )
            _pingBusy.value = false
        }
    }

    fun runBufferbloat(useCellular: Boolean) {
        if (_bloatBusy.value) return
        viewModelScope.launch {
            _bloatBusy.value = true
            val net = if (useCellular) dualNet.cellularNetwork else dualNet.wifiNetwork
            val label = if (useCellular) "4G/5G Cellular" else "Wi-Fi"
            if (net == null) {
                showToast("$label is not currently active")
            } else {
                _bloatResult.value = SpeedPingLab.runBufferbloatTest(label, net)
            }
            _bloatBusy.value = false
        }
    }

    fun runDnsBenchmark() {
        if (_dnsBusy.value) return
        viewModelScope.launch {
            _dnsBusy.value = true
            _dnsResults.value = SpeedPingLab.runDnsBenchmark(dualNet.wifiNetwork ?: dualNet.cellularNetwork)
            _dnsBusy.value = false
        }
    }

    fun factoryReset() {
        NetFusionVpnService.stop(appContext)
        settingsStore.factoryReset()
        showToast("Factory Reset complete — all 4G rules & blocks cleared")
    }

    fun buildDiagnosticJson(): String {
        val s = settings.value
        val t = telemetry.value
        val v = vpnState.value
        val q = quota.value
        val root = JSONObject().apply {
            put("app", "NetFusion Max Android v2.5.0")
            put("routingMode", s.routingMode.name)
            put("dnsPreset", s.dnsPreset.label)
            put("autoFailover", s.autoFailover)
            put("permitted4gApps", JSONArray(s.permitted4gApps.toList()))
            put("blockedFupApps", JSONArray(s.blockedFupApps.toList()))
            put("wifiAvailable", t.wifiAvailable)
            put("wifiBand", t.wifiBand)
            put("wifiRssiDbm", t.wifiRssiDbm)
            put("wifiLinkSpeedMbps", t.wifiLinkSpeedMbps)
            put("cellularAvailable", t.cellularAvailable)
            put("dualLinkReady", t.dualLinkReady)
            put("vpnRunning", v.isRunning)
            put("routed4gBytes", v.routed4gBytes)
            put("routedWifiBytes", v.routedWifiBytes)
            put("blockedPackets", v.blockedPackets)
            put("wifiBytesToday", q.wifiBytesToday)
            put("cellularBytesToday", q.cellularBytesToday)
        }
        return root.toString(2)
    }

    fun shareDiagnosticReport(): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "NetFusion Max Android Diagnostic Report")
            putExtra(Intent.EXTRA_TEXT, buildDiagnosticJson())
        }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    private fun showToast(msg: String) {
        _toastMessage.value = msg
    }
}
