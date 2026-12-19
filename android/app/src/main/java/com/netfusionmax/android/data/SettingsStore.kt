package com.netfusionmax.android.data

import android.content.Context
import com.netfusionmax.android.model.AppSettings
import com.netfusionmax.android.model.DnsPreset
import com.netfusionmax.android.model.RoutingMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun load(): AppSettings {
        val modeName = prefs.getString(KEY_MODE, RoutingMode.CONTROL_4G_SPLIT.name)
        val mode = runCatching { RoutingMode.valueOf(modeName ?: "") }
            .getOrDefault(RoutingMode.CONTROL_4G_SPLIT)
        val dnsName = prefs.getString(KEY_DNS, DnsPreset.CLOUDFLARE.name)
        val dns = runCatching { DnsPreset.valueOf(dnsName ?: "") }
            .getOrDefault(DnsPreset.CLOUDFLARE)

        return AppSettings(
            routingMode = mode,
            permitted4gApps = prefs.getStringSet(KEY_4G_APPS, emptySet())?.toSet() ?: emptySet(),
            blockedFupApps = prefs.getStringSet(KEY_BLOCKED_APPS, emptySet())?.toSet() ?: emptySet(),
            dnsPreset = dns,
            autoFailover = prefs.getBoolean(KEY_FAILOVER, true),
            wifiFupWarningGb = prefs.getFloat(KEY_WIFI_FUP_GB, 20.0f),
            wifiDailyCapGb = prefs.getFloat(KEY_WIFI_CAP_GB, 28.0f),
            cellularDailyCapGb = prefs.getFloat(KEY_CELL_CAP_GB, 2.0f),
            autoBlockOnFup = prefs.getBoolean(KEY_AUTO_BLOCK_FUP, false)
        )
    }

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val updated = transform(_settings.value)
        save(updated)
        _settings.value = updated
        return updated
    }

    fun toggle4gApp(packageName: String): AppSettings = update { cur ->
        val next4g = cur.permitted4gApps.toMutableSet()
        val nextBlocked = cur.blockedFupApps.toMutableSet()
        if (next4g.contains(packageName)) {
            next4g.remove(packageName)
        } else {
            next4g.add(packageName)
            nextBlocked.remove(packageName) // Cannot be simultaneously permitted and blocked
        }
        cur.copy(permitted4gApps = next4g, blockedFupApps = nextBlocked)
    }

    fun toggleBlockedApp(packageName: String): AppSettings = update { cur ->
        val nextBlocked = cur.blockedFupApps.toMutableSet()
        val next4g = cur.permitted4gApps.toMutableSet()
        if (nextBlocked.contains(packageName)) {
            nextBlocked.remove(packageName)
        } else {
            nextBlocked.add(packageName)
            next4g.remove(packageName)
        }
        cur.copy(permitted4gApps = next4g, blockedFupApps = nextBlocked)
    }

    fun factoryReset(): AppSettings {
        val defaults = AppSettings()
        prefs.edit().clear().apply()
        save(defaults)
        _settings.value = defaults
        return defaults
    }

    private fun save(s: AppSettings) {
        prefs.edit()
            .putString(KEY_MODE, s.routingMode.name)
            .putStringSet(KEY_4G_APPS, s.permitted4gApps)
            .putStringSet(KEY_BLOCKED_APPS, s.blockedFupApps)
            .putString(KEY_DNS, s.dnsPreset.name)
            .putBoolean(KEY_FAILOVER, s.autoFailover)
            .putFloat(KEY_WIFI_FUP_GB, s.wifiFupWarningGb)
            .putFloat(KEY_WIFI_CAP_GB, s.wifiDailyCapGb)
            .putFloat(KEY_CELL_CAP_GB, s.cellularDailyCapGb)
            .putBoolean(KEY_AUTO_BLOCK_FUP, s.autoBlockOnFup)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "netfusion_max_android_prefs"
        private const val KEY_MODE = "routing_mode"
        private const val KEY_4G_APPS = "permitted_4g_apps"
        private const val KEY_BLOCKED_APPS = "blocked_fup_apps"
        private const val KEY_DNS = "dns_preset"
        private const val KEY_FAILOVER = "auto_failover"
        private const val KEY_WIFI_FUP_GB = "wifi_fup_gb"
        private const val KEY_WIFI_CAP_GB = "wifi_cap_gb"
        private const val KEY_CELL_CAP_GB = "cell_cap_gb"
        private const val KEY_AUTO_BLOCK_FUP = "auto_block_fup"
    }
}
