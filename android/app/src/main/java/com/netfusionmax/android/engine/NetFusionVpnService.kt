package com.netfusionmax.android.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.netfusionmax.android.MainActivity
import com.netfusionmax.android.R
import com.netfusionmax.android.data.SettingsStore
import com.netfusionmax.android.model.RoutingMode
import com.netfusionmax.android.model.VpnRuntimeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local Offline Split-Routing & FUP Firewall VpnService.
 *
 * - Control Mode: Only adds user-permitted 4G apps (and FUP-blocked apps) to the TUN via
 *   [VpnService.Builder.addAllowedApplication]. Every other app stays on native Wi-Fi!
 * - Boost Mode: Routes traffic across both Wi-Fi and 4G/5G with automatic failover.
 */
class NetFusionVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var forwarder: LocalTunForwarder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopEngine()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START, ACTION_RELOAD, null -> {
                startOrReloadEngine()
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        stopEngine()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopEngine()
        super.onDestroy()
    }

    private fun startOrReloadEngine() {
        stopEngine(resetState = false)

        val settings = SettingsStore(this).load()
        val dualNet = DualNetworkManager.getInstance(this)
        dualNet.start()

        val pm = packageManager
        val blockedUids = settings.blockedFupApps.mapNotNull { pkg ->
            runCatching { pm.getApplicationInfo(pkg, 0).uid }.getOrNull()
        }.toSet()

        val builder = Builder()
            .setSession("NetFusion Max v2.5")
            .setMtu(1500)
            .addAddress("10.250.0.2", 32)
            .addRoute("0.0.0.0", 0)
            // Capture IPv6 for permitted apps too so traffic doesn't leak over Wi-Fi IPv6
            .addAddress("fd00:250::2", 128)
            .addRoute("::", 0)

        if (settings.dnsPreset.primary.isNotBlank()) {
            builder.addDnsServer(settings.dnsPreset.primary)
            if (settings.dnsPreset.secondary.isNotBlank()) {
                builder.addDnsServer(settings.dnsPreset.secondary)
            }
        } else {
            builder.addDnsServer("1.1.1.1")
            builder.addDnsServer("8.8.8.8")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        when (settings.routingMode) {
            RoutingMode.CONTROL_4G_SPLIT -> {
                val targetPackages = settings.permitted4gApps + settings.blockedFupApps
                if (targetPackages.isEmpty()) {
                    // Intercept zero third-party apps so the whole phone stays 100% on native Wi-Fi
                    runCatching { builder.addAllowedApplication(packageName) }
                } else {
                    targetPackages.forEach { pkg ->
                        if (pkg != packageName) {
                            runCatching { builder.addAllowedApplication(pkg) }
                        }
                    }
                }
            }

            RoutingMode.BOOST_BONDING -> {
                if (settings.permitted4gApps.isNotEmpty() || settings.blockedFupApps.isNotEmpty()) {
                    (settings.permitted4gApps + settings.blockedFupApps).forEach { pkg ->
                        if (pkg != packageName) {
                            runCatching { builder.addAllowedApplication(pkg) }
                        }
                    }
                } else {
                    // Bond all user traffic except NetFusion Max itself
                    runCatching { builder.addDisallowedApplication(packageName) }
                }
            }
        }

        val pfd = try {
            builder.establish()
        } catch (_: Exception) {
            null
        }

        if (pfd == null) {
            _runtimeState.value = VpnRuntimeState(
                isRunning = false,
                mode = settings.routingMode,
                statusMessage = "VPN permission required — tap Start to authorize"
            )
            stopSelf()
            return
        }

        vpnInterface = pfd
        startForegroundNotification(settings.routingMode, settings.permitted4gApps.size, settings.blockedFupApps.size)

        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val statusMsg = when (settings.routingMode) {
            RoutingMode.CONTROL_4G_SPLIT -> {
                if (settings.permitted4gApps.isEmpty()) {
                    "Active • Whole phone on Wi-Fi (Select apps in '4G Apps' tab)"
                } else {
                    "Active • Whole phone on Wi-Fi • ${settings.permitted4gApps.size} app(s) on 4G/5G"
                }
            }
            RoutingMode.BOOST_BONDING -> "Active • Wi-Fi + 4G/5G Multi-Socket Bonding"
        }

        _runtimeState.value = VpnRuntimeState(
            isRunning = true,
            mode = settings.routingMode,
            statusMessage = statusMsg
        )

        forwarder = LocalTunForwarder(
            vpnService = this,
            tunFd = pfd.fileDescriptor,
            dualNetworkManager = dualNet,
            connectivityManager = cm,
            mode = settings.routingMode,
            autoFailover = settings.autoFailover,
            blockedUids = blockedUids
        ) { tcp, udp, cellB, wifiB, blocked, rxKbps, txKbps ->
            _runtimeState.value = _runtimeState.value.copy(
                isRunning = true,
                activeTcpFlows = tcp,
                activeUdpFlows = udp,
                routed4gBytes = cellB,
                routedWifiBytes = wifiB,
                blockedPackets = blocked,
                rxSpeedKbps = rxKbps,
                txSpeedKbps = txKbps
            )
        }.also { it.start() }
    }

    private fun stopEngine(resetState: Boolean = true) {
        forwarder?.stop()
        forwarder = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        if (resetState) {
            _runtimeState.value = VpnRuntimeState(
                isRunning = false,
                statusMessage = "Stopped — Whole phone on default Wi-Fi"
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    private fun startForegroundNotification(mode: RoutingMode, apps4gCount: Int, blockedCount: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "NetFusion Max Routing Engine",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent status for Wi-Fi / 4G split routing and FUP shield"
            }
            nm.createNotificationChannel(ch)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, NetFusionVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val summary = when (mode) {
            RoutingMode.CONTROL_4G_SPLIT ->
                "Wi-Fi for phone • $apps4gCount app(s) on 4G • $blockedCount FUP-blocked"
            RoutingMode.BOOST_BONDING ->
                "Boost Mode active (Wi-Fi + 4G/5G Bonding) • $blockedCount blocked"
        }

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("⚡ NetFusion Max Active")
            .setContentText(summary)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    companion object {
        const val ACTION_START = "com.netfusionmax.android.action.START"
        const val ACTION_RELOAD = "com.netfusionmax.android.action.RELOAD"
        const val ACTION_STOP = "com.netfusionmax.android.action.STOP"

        private const val CHANNEL_ID = "netfusion_max_engine_channel"
        private const val NOTIF_ID = 2501

        private val _runtimeState = MutableStateFlow(VpnRuntimeState())
        val runtimeState: StateFlow<VpnRuntimeState> = _runtimeState.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, NetFusionVpnService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun reloadIfRunning(context: Context) {
            if (_runtimeState.value.isRunning) {
                val intent = Intent(context, NetFusionVpnService::class.java).setAction(ACTION_RELOAD)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, NetFusionVpnService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
