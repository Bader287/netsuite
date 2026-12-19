package com.netfusionmax.android.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netfusionmax.android.engine.QuotaFupManager
import com.netfusionmax.android.model.AppSettings
import com.netfusionmax.android.model.InstalledAppItem
import com.netfusionmax.android.model.NetworkTelemetryState
import com.netfusionmax.android.model.RoutingMode
import com.netfusionmax.android.model.VpnRuntimeState
import com.netfusionmax.android.ui.theme.BgCard
import com.netfusionmax.android.ui.theme.BgCardAlt
import com.netfusionmax.android.ui.theme.BgObsidian
import com.netfusionmax.android.ui.theme.BgSurface
import com.netfusionmax.android.ui.theme.BorderSubtle
import com.netfusionmax.android.ui.theme.NeonAmber
import com.netfusionmax.android.ui.theme.NeonBlue
import com.netfusionmax.android.ui.theme.NeonCoral
import com.netfusionmax.android.ui.theme.NeonCyan
import com.netfusionmax.android.ui.theme.NeonGreen
import com.netfusionmax.android.ui.theme.TextMuted
import com.netfusionmax.android.ui.theme.TextPrimary

private enum class NavTab(val label: String, val icon: ImageVector) {
    DASHBOARD("Dashboard", Icons.Default.Dashboard),
    APPS_4G("4G Apps", Icons.Default.Apps),
    FUP("Wi-Fi & FUP", Icons.Default.DataUsage),
    SPEED_LAB("Speed Lab", Icons.Default.Speed),
    SETTINGS("Settings", Icons.Default.Settings)
}

@Composable
fun NetFusionApp(
    viewModel: NetFusionViewModel,
    onRequestStartVpn: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val toast by viewModel.toastMessage.collectAsState()

    LaunchedEffect(toast) {
        toast?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearToast()
        }
    }

    Scaffold(
        containerColor = BgObsidian,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { TopCommandHeader(viewModel) },
        bottomBar = {
            NavigationBar(
                containerColor = BgSurface,
                tonalElevation = 0.dp
            ) {
                NavTab.entries.forEachIndexed { idx, tab ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, fontSize = 11.sp, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = NeonCyan,
                            selectedTextColor = NeonCyan,
                            unselectedIconColor = TextMuted,
                            unselectedTextColor = TextMuted,
                            indicatorColor = NeonCyan.copy(alpha = 0.14f)
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (NavTab.entries[selectedTab]) {
                NavTab.DASHBOARD -> DashboardScreen(viewModel, onRequestStartVpn) { selectedTab = 1 }
                NavTab.APPS_4G -> Apps4gScreen(viewModel, onRequestStartVpn)
                NavTab.FUP -> FupQuotaScreen(viewModel)
                NavTab.SPEED_LAB -> SpeedLabScreen(viewModel)
                NavTab.SETTINGS -> SettingsScreen(viewModel)
            }
        }
    }
}

@Composable
private fun TopCommandHeader(viewModel: NetFusionViewModel) {
    val vpn by viewModel.vpnState.collectAsState()
    val tel by viewModel.telemetry.collectAsState()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgSurface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bolt, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(6.dp))
            Column {
                Text("NetFusion Max", color = TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                Text(
                    text = if (tel.dualLinkReady) "Wi-Fi + 4G Dual-Link Ready" else "Android v2.5 Flagship",
                    color = if (tel.dualLinkReady) NeonGreen else TextMuted,
                    fontSize = 11.sp
                )
            }
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (vpn.isRunning) NeonGreen.copy(alpha = 0.16f) else BgCard)
                .padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Text(
                text = if (vpn.isRunning) "● ACTIVE" else "○ IDLE",
                color = if (vpn.isRunning) NeonGreen else TextMuted,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun DashboardScreen(
    viewModel: NetFusionViewModel,
    onRequestStartVpn: () -> Unit,
    onOpen4gApps: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val tel by viewModel.telemetry.collectAsState()
    val vpn by viewModel.vpnState.collectAsState()
    val rxHistory by viewModel.rxHistory.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Master Power Card
        item {
            MasterEngineCard(
                vpn = vpn,
                settings = settings,
                tel = tel,
                onToggle = { if (vpn.isRunning) viewModel.stopVpnEngine() else onRequestStartVpn() }
            )
        }

        // Dual-Link Status Cards (Wi-Fi + 4G SIM)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LinkStatusCard(
                    modifier = Modifier.weight(1f),
                    title = "WI-FI (PHONE)",
                    icon = Icons.Default.Wifi,
                    accent = NeonCyan,
                    online = tel.wifiAvailable,
                    primaryText = if (tel.wifiAvailable) "${tel.wifiBand} • ${tel.wifiSignalPercent}%" else "Offline",
                    secondaryText = if (tel.wifiAvailable) "${tel.wifiLinkSpeedMbps} Mbps • ${tel.wifiRssiDbm} dBm" else "Connect Wi-Fi"
                )
                LinkStatusCard(
                    modifier = Modifier.weight(1f),
                    title = "4G / 5G SIM",
                    icon = Icons.Default.CellTower,
                    accent = NeonGreen,
                    online = tel.cellularAvailable,
                    primaryText = if (tel.cellularAvailable) "Dual-Link Ready" else "Standby",
                    secondaryText = "${settings.permitted4gApps.size} permitted app(s)"
                )
            }
        }

        // Mode Switcher Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgCard),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ROUTING MODE", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                    RoutingMode.entries.forEach { mode ->
                        val active = settings.routingMode == mode
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setRoutingMode(mode) },
                            colors = CardDefaults.cardColors(
                                containerColor = if (active) NeonCyan.copy(alpha = 0.12f) else BgSurface
                            ),
                            border = BorderStroke(1.dp, if (active) NeonCyan else BorderSubtle),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(mode.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Spacer(Modifier.height(2.dp))
                                Text(mode.subtitle, color = TextMuted, fontSize = 12.sp)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Automatic Link Failover", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Fall back cleanly if 4G or Wi-Fi drops", color = TextMuted, fontSize = 12.sp)
                        }
                        Switch(
                            checked = settings.autoFailover,
                            onCheckedChange = { viewModel.setAutoFailover(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = BgObsidian, checkedTrackColor = NeonCyan)
                        )
                    }

                    OutlinedButton(
                        onClick = onOpen4gApps,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan)
                    ) {
                        Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose Permitted 4G Apps (${settings.permitted4gApps.size} selected)")
                    }
                }
            }
        }

        // Live Throughput Sparkline & Flow KPIs
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgCard),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("TUNNEL TELEMETRY", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                        Text(
                            text = "▼ ${String.format("%.1f", vpn.rxSpeedKbps)} kbps  ▲ ${String.format("%.1f", vpn.txSpeedKbps)} kbps",
                            color = NeonGreen,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    SparklineChart(values = rxHistory, modifier = Modifier.fillMaxWidth().height(72.dp))
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniKpi("4G Routed", QuotaFupManager.formatBytes(vpn.routed4gBytes), NeonGreen)
                        MiniKpi("Wi-Fi Bonded", QuotaFupManager.formatBytes(vpn.routedWifiBytes), NeonCyan)
                        MiniKpi("Active Flows", "${vpn.activeTcpFlows}T / ${vpn.activeUdpFlows}U", NeonBlue)
                        MiniKpi("FUP Blocked", "${vpn.blockedPackets} pkt", NeonCoral)
                    }
                }
            }
        }
    }
}

@Composable
private fun MasterEngineCard(
    vpn: VpnRuntimeState,
    settings: AppSettings,
    tel: NetworkTelemetryState,
    onToggle: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = BgCard),
        border = BorderStroke(1.2.dp, if (vpn.isRunning) NeonGreen.copy(alpha = 0.6f) else NeonCyan.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = if (vpn.isRunning) "ENGINE RUNNING" else "READY TO LAUNCH",
                color = if (vpn.isRunning) NeonGreen else NeonCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = vpn.statusMessage,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (!tel.cellularAvailable)
                    "Tip: Keep Mobile Data turned ON alongside Wi-Fi so permitted apps can bind directly to 4G/5G."
                else
                    "DNS: ${settings.dnsPreset.label} • 100% Local Offline Engine (No External VPN Server)",
                color = TextMuted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onToggle,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (vpn.isRunning) NeonCoral else NeonCyan,
                    contentColor = if (vpn.isRunning) Color.White else BgObsidian
                )
            ) {
                Icon(Icons.Default.PowerSettingsNew, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (vpn.isRunning) "Stop NetFusion Max Engine" else "Start Wi-Fi + 4G Split Engine",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp
                )
            }
        }
    }
}

@Composable
private fun LinkStatusCard(
    modifier: Modifier,
    title: String,
    icon: ImageVector,
    accent: Color,
    online: Boolean,
    primaryText: String,
    secondaryText: String
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = BgCard),
        border = BorderStroke(1.dp, if (online) accent.copy(alpha = 0.45f) else BorderSubtle),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = if (online) accent else TextMuted, modifier = Modifier.size(18.dp))
                Text(title, color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
            }
            Spacer(Modifier.height(6.dp))
            Text(primaryText, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(secondaryText, color = if (online) accent else TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MiniKpi(label: String, value: String, color: Color) {
    Column {
        Text(label, color = TextMuted, fontSize = 10.sp)
        Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun SparklineChart(values: List<Float>, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(BgSurface)
            .padding(6.dp)
    ) {
        if (values.size < 2) return@Canvas
        val maxVal = (values.maxOrNull() ?: 10f).coerceAtLeast(10f)
        val stepX = size.width / (values.size - 1)
        val linePath = Path()
        val fillPath = Path()

        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = size.height - ((v / maxVal) * (size.height - 8f)) - 4f
            if (i == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(size.width, size.height)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(listOf(NeonCyan.copy(alpha = 0.30f), Color.Transparent))
        )
        drawPath(
            path = linePath,
            color = NeonCyan,
            style = Stroke(width = 3f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun Apps4gScreen(
    viewModel: NetFusionViewModel,
    onRequestStartVpn: () -> Unit
) {
    val apps by viewModel.apps.collectAsState()
    val loading by viewModel.appsLoading.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val vpn by viewModel.vpnState.collectAsState()

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) } // 0=All, 1=On 4G, 2=Blocked, 3=Games

    val filtered = remember(apps, query, filter, settings.permitted4gApps, settings.blockedFupApps) {
        apps.filter { app ->
            val matchText = query.isBlank() ||
                app.appName.contains(query, ignoreCase = true) ||
                app.packageName.contains(query, ignoreCase = true)
            val matchFilter = when (filter) {
                1 -> settings.permitted4gApps.contains(app.packageName)
                2 -> settings.blockedFupApps.contains(app.packageName)
                3 -> app.isGame
                else -> true
            }
            matchText && matchFilter
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = NeonCyan.copy(alpha = 0.09f)),
            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Wi-Fi for Whole Phone • 4G Only for Permitted Apps", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        "${settings.permitted4gApps.size} on 4G/5G  •  ${settings.blockedFupApps.size} FUP-blocked",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
                if (!vpn.isRunning && (settings.permitted4gApps.isNotEmpty() || settings.blockedFupApps.isNotEmpty())) {
                    Button(
                        onClick = onRequestStartVpn,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonGreen, contentColor = BgObsidian)
                    ) {
                        Text("Activate", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search installed apps or games...", color = TextMuted, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = NeonCyan) },
            trailingIcon = {
                IconButton(onClick = { viewModel.refreshAppsAndQuota() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = TextMuted)
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = NeonCyan,
                unfocusedBorderColor = BorderSubtle,
                focusedContainerColor = BgCard,
                unfocusedContainerColor = BgCard,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            )
        )

        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All (${apps.size})", "On 4G (${settings.permitted4gApps.size})", "Blocked (${settings.blockedFupApps.size})", "Games")
                .forEachIndexed { idx, label ->
                    FilterChip(
                        selected = filter == idx,
                        onClick = { filter = idx },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NeonCyan.copy(alpha = 0.2f),
                            selectedLabelColor = NeonCyan,
                            containerColor = BgCard,
                            labelColor = TextMuted
                        )
                    )
                }
        }

        Spacer(Modifier.height(8.dp))

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = NeonCyan)
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    AppRouteRow(
                        app = app,
                        is4gPermitted = settings.permitted4gApps.contains(app.packageName),
                        isBlocked = settings.blockedFupApps.contains(app.packageName),
                        onToggle4g = { viewModel.toggle4gApp(app.packageName, app.appName) },
                        onToggleBlock = { viewModel.toggleBlockedApp(app.packageName, app.appName) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AppRouteRow(
    app: InstalledAppItem,
    is4gPermitted: Boolean,
    isBlocked: Boolean,
    onToggle4g: () -> Unit,
    onToggleBlock: () -> Unit
) {
    val iconBitmap = remember(app.packageName) { app.icon?.toSafeBitmap()?.asImageBitmap() }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = when {
                isBlocked -> NeonCoral.copy(alpha = 0.12f)
                is4gPermitted -> NeonGreen.copy(alpha = 0.10f)
                else -> BgCard
            }
        ),
        border = BorderStroke(
            1.dp,
            when {
                isBlocked -> NeonCoral.copy(alpha = 0.5f)
                is4gPermitted -> NeonGreen.copy(alpha = 0.5f)
                else -> BorderSubtle
            }
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = app.appName,
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier.size(38.dp).clip(CircleShape).background(BgCardAlt),
                    contentAlignment = Alignment.Center
                ) {
                    Text(app.appName.take(1).uppercase(), color = NeonCyan, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(app.appName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val routeTag = when {
                    isBlocked -> "BLOCKED (0 B)"
                    is4gPermitted -> "4G / 5G PERMITTED"
                    else -> "Wi-Fi (Default)"
                }
                val usageInfo = if (app.wifiBytesToday + app.cellularBytesToday > 0) {
                    " • W:${QuotaFupManager.formatBytes(app.wifiBytesToday)} C:${QuotaFupManager.formatBytes(app.cellularBytesToday)}"
                } else ""
                Text(
                    text = "$routeTag$usageInfo",
                    color = when {
                        isBlocked -> NeonCoral
                        is4gPermitted -> NeonGreen
                        else -> TextMuted
                    },
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onToggleBlock) {
                Icon(
                    Icons.Default.Block,
                    contentDescription = "Block Internet",
                    tint = if (isBlocked) NeonCoral else TextMuted.copy(alpha = 0.6f)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("4G", color = if (is4gPermitted) NeonGreen else TextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Switch(
                    checked = is4gPermitted,
                    onCheckedChange = { onToggle4g() },
                    colors = SwitchDefaults.colors(checkedThumbColor = BgObsidian, checkedTrackColor = NeonGreen)
                )
            }
        }
    }
}

@Composable
private fun FupQuotaScreen(viewModel: NetFusionViewModel) {
    val context = LocalContext.current
    val quota by viewModel.quota.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val apps by viewModel.apps.collectAsState()

    var wifiFup by remember(settings.wifiFupWarningGb) { mutableFloatStateOf(settings.wifiFupWarningGb) }
    var wifiCap by remember(settings.wifiDailyCapGb) { mutableFloatStateOf(settings.wifiDailyCapGb) }
    var cellCap by remember(settings.cellularDailyCapGb) { mutableFloatStateOf(settings.cellularDailyCapGb) }

    val wifiGb = quota.wifiBytesToday / (1024f * 1024f * 1024f)
    val cellGb = quota.cellularBytesToday / (1024f * 1024f * 1024f)

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!quota.hasUsagePermission) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = NeonAmber.copy(alpha = 0.12f)),
                    border = BorderStroke(1.dp, NeonAmber.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Enable Usage Access for Exact Wi-Fi & 4G Quotas", color = NeonAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("Android requires Usage Access permission to read daily per-app Wi-Fi and 4G GB totals.", color = TextMuted, fontSize = 12.sp)
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { openUsageAccessSettings(context) },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonAmber, contentColor = BgObsidian)
                        ) {
                            Text("Grant Usage Access", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Wi-Fi FUP Card
        item {
            QuotaGaugeCard(
                title = "📡 WI-FI DAILY FUP & CAP",
                usedText = "${String.format("%.2f", wifiGb)} GB / ${String.format("%.0f", settings.wifiDailyCapGb)} GB",
                subText = "FUP Slowdown Warning at ${String.format("%.0f", settings.wifiFupWarningGb)} GB",
                progress = (wifiGb / settings.wifiDailyCapGb).coerceIn(0f, 1f),
                barColor = if (wifiGb >= settings.wifiFupWarningGb) NeonCoral else NeonCyan
            )
        }

        // 4G SIM Safety Card
        item {
            QuotaGaugeCard(
                title = "📱 4G / 5G SIM SAFETY CAP",
                usedText = "${QuotaFupManager.formatBytes(quota.cellularBytesToday)} / ${String.format("%.1f", settings.cellularDailyCapGb)} GB",
                subText = "Tracks cellular spend strictly from permitted 4G apps",
                progress = (cellGb / settings.cellularDailyCapGb).coerceIn(0f, 1f),
                barColor = if (cellGb >= settings.cellularDailyCapGb * 0.85f) NeonAmber else NeonGreen
            )
        }

        // Threshold Controls
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgCard),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("QUOTA THRESHOLDS", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                    Text("Wi-Fi FUP Warning: ${wifiFup.toInt()} GB", color = TextPrimary, fontSize = 13.sp)
                    Slider(
                        value = wifiFup,
                        onValueChange = { wifiFup = it; if (wifiCap < it) wifiCap = it },
                        valueRange = 2f..100f,
                        colors = SliderDefaults.colors(thumbColor = NeonCyan, activeTrackColor = NeonCyan)
                    )
                    Text("Wi-Fi Daily Hard Cap: ${wifiCap.toInt()} GB", color = TextPrimary, fontSize = 13.sp)
                    Slider(
                        value = wifiCap,
                        onValueChange = { wifiCap = it },
                        valueRange = wifiFup..150f,
                        colors = SliderDefaults.colors(thumbColor = NeonBlue, activeTrackColor = NeonBlue)
                    )
                    Text("4G/5G Daily Limit: ${String.format("%.1f", cellCap)} GB", color = TextPrimary, fontSize = 13.sp)
                    Slider(
                        value = cellCap,
                        onValueChange = { cellCap = it },
                        valueRange = 0.5f..50f,
                        colors = SliderDefaults.colors(thumbColor = NeonGreen, activeTrackColor = NeonGreen)
                    )
                    Button(
                        onClick = { viewModel.updateQuotas(wifiFup, wifiCap, cellCap, settings.autoBlockOnFup) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = BgObsidian)
                    ) {
                        Text("Save FUP & Quota Settings", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Top Data Consumers Today
        val topConsumers = apps.filter { it.wifiBytesToday + it.cellularBytesToday > 0 }
            .sortedByDescending { it.wifiBytesToday + it.cellularBytesToday }
            .take(10)

        if (topConsumers.isNotEmpty()) {
            item {
                Text("TOP APPS TODAY", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
            }
            items(topConsumers, key = { "top_${it.packageName}" }) { app ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgCard),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(app.appName, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "Wi-Fi ${QuotaFupManager.formatBytes(app.wifiBytesToday)} • 4G ${QuotaFupManager.formatBytes(app.cellularBytesToday)}",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuotaGaugeCard(
    title: String,
    usedText: String,
    subText: String,
    progress: Float,
    barColor: Color
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = BgCard),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                Text(usedText, color = barColor, fontWeight = FontWeight.Bold, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(99.dp)),
                color = barColor,
                trackColor = BgSurface
            )
            Spacer(Modifier.height(6.dp))
            Text(subText, color = TextMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SpeedLabScreen(viewModel: NetFusionViewModel) {
    val pingResults by viewModel.pingResults.collectAsState()
    val pingBusy by viewModel.pingBusy.collectAsState()
    val bloat by viewModel.bloatResult.collectAsState()
    val bloatBusy by viewModel.bloatBusy.collectAsState()
    val dnsResults by viewModel.dnsResults.collectAsState()
    val dnsBusy by viewModel.dnsBusy.collectAsState()
    val settings by viewModel.settings.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Bufferbloat Grader
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgCard),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("⚡ SPEED & BUFFERBLOAT GRADER", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { viewModel.runBufferbloat(useCellular = false) },
                            enabled = !bloatBusy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = BgObsidian)
                        ) {
                            Text(if (bloatBusy) "Testing..." else "Test Wi-Fi", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { viewModel.runBufferbloat(useCellular = true) },
                            enabled = !bloatBusy,
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, NeonGreen),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonGreen)
                        ) {
                            Text("Test 4G/5G", fontWeight = FontWeight.Bold)
                        }
                    }

                    bloat?.let { r ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(BgSurface).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("${r.interfaceUsed} • ${String.format("%.1f", r.downloadMbps)} Mbps", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Idle ${r.idlePingMs}ms → Loaded ${r.loadedPingMs}ms (+${r.bloatDeltaMs}ms)", color = TextMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                            }
                            Text(
                                text = r.grade,
                                color = when (r.grade) {
                                    "A+", "A" -> NeonGreen
                                    "B" -> NeonCyan
                                    "C" -> NeonAmber
                                    else -> NeonCoral
                                },
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
            }
        }

        // Game Ping Matrix (Wi-Fi vs 4G Side-by-Side)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgCard),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🎮 GAME PING MATRIX (WI-FI vs 4G)", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                        Button(
                            onClick = { viewModel.runPingMatrix() },
                            enabled = !pingBusy,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = Color.White)
                        ) {
                            Text(if (pingBusy) "Probing..." else "Probe 8 Servers", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (pingResults.isEmpty()) {
                        Text("Compare real latency on Wi-Fi vs. 4G/5G side-by-side before gaming.", color = TextMuted, fontSize = 12.sp)
                    } else {
                        pingResults.forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(BgSurface).padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(row.name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "Wi-Fi: ${row.wifiMs?.let { "${it}ms" } ?: "--"}  |  4G: ${row.cellularMs?.let { "${it}ms" } ?: "--"}",
                                    color = NeonGreen,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }

        // Smart DNS Benchmarker
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgCard),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🌐 SMART DNS BENCHMARK", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                        OutlinedButton(
                            onClick = { viewModel.runDnsBenchmark() },
                            enabled = !dnsBusy,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, NeonCyan),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan)
                        ) {
                            Text(if (dnsBusy) "Testing..." else "Benchmark DNS", fontSize = 11.sp)
                        }
                    }

                    val listToRender = if (dnsResults.isNotEmpty()) dnsResults
                    else com.netfusionmax.android.model.DnsPreset.entries.filter { it.primary.isNotBlank() }
                        .map { com.netfusionmax.android.model.DnsBenchmarkResult(it, null) }

                    listToRender.forEach { entry ->
                        val active = settings.dnsPreset == entry.preset
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) NeonCyan.copy(alpha = 0.14f) else BgSurface)
                                .clickable { viewModel.setDnsPreset(entry.preset) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(entry.preset.label, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("${entry.preset.primary} / ${entry.preset.secondary}", color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                            Text(
                                text = when {
                                    active -> "ACTIVE ✓"
                                    entry.latencyMs != null -> "${entry.latencyMs} ms"
                                    else -> "Apply"
                                },
                                color = if (active) NeonCyan else NeonGreen,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(viewModel: NetFusionViewModel) {
    val context = LocalContext.current

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgCard),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ANDROID DUAL-LINK SETUP", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                    Text(
                        "For instant zero-drop 4G switching while Wi-Fi is connected, make sure Mobile Data is enabled and NetFusion Max is exempt from battery kill.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    OutlinedButton(
                        onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)) } },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, BorderSubtle),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                    ) {
                        Text("Open Mobile Data / SIM Settings")
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, BorderSubtle),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                    ) {
                        Text("Allow Background Running (Battery Exemption)")
                    }
                    OutlinedButton(
                        onClick = { openUsageAccessSettings(context) },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, BorderSubtle),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                    ) {
                        Text("Open Usage Access Settings (FUP Quotas)")
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgCard),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("DIAGNOSTICS & FACTORY RESET", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent.createChooser(viewModel.shareDiagnosticReport(), "Export NetFusion Max Report"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, NeonCyan),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Export Diagnostic JSON Report")
                    }
                    Button(
                        onClick = { viewModel.factoryReset() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCoral, contentColor = Color.White)
                    ) {
                        Text("Restore to Default (Factory Reset)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private fun openUsageAccessSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun Drawable.toSafeBitmap(): Bitmap {
    if (this is BitmapDrawable && bitmap != null) return bitmap
    val w = intrinsicWidth.takeIf { it > 0 } ?: 72
    val h = intrinsicHeight.takeIf { it > 0 } ?: 72
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bmp
}
