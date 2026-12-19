import SwiftUI

private let bgObsidian = Color(red: 0.027, green: 0.043, blue: 0.078)
private let bgCard = Color(red: 0.075, green: 0.110, blue: 0.192)
private let bgSurface = Color(red: 0.055, green: 0.082, blue: 0.149)
private let borderSubtle = Color(red: 0.137, green: 0.188, blue: 0.298)
private let neonCyan = Color(red: 0.0, green: 0.96, blue: 0.83)
private let neonGreen = Color(red: 0.0, green: 1.0, blue: 0.53)
private let neonAmber = Color(red: 1.0, green: 0.75, blue: 0.04)
private let neonCoral = Color(red: 0.96, green: 0.25, blue: 0.37)

struct ContentView: View {
    @EnvironmentObject var engine: NetworkEngine

    var body: some View {
        TabView {
            DashboardTab()
                .tabItem { Label("AI Dashboard", systemImage: "bolt.shield.fill") }
            SplitBoostTab()
                .tabItem { Label("4G / Boost", systemImage: "arrow.triangle.branch") }
            SpeedLabTab()
                .tabItem { Label("Speed Lab", systemImage: "speedometer") }
            FupTab()
                .tabItem { Label("Wi-Fi & FUP", systemImage: "chart.bar.fill") }
            DnsShieldTab()
                .tabItem { Label("DNS Shield", systemImage: "lock.shield.fill") }
        }
        .tint(neonCyan)
    }
}

struct SplitBoostTab: View {
    @EnvironmentObject var engine: NetworkEngine
    @State private var customDomainText: String = ""

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    // Engine Start / Stop Card
                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text(engine.proxyRunning ? "● ENGINE ACTIVE (127.0.0.1:8888)" : "○ LOCAL SPLIT ENGINE READY")
                                .font(.caption2.monospaced().bold())
                                .foregroundColor(engine.proxyRunning ? neonGreen : neonCyan)
                            Spacer()
                            Text("\(engine.proxyTunnels) tunnels")
                                .font(.caption2.monospaced())
                                .foregroundColor(.gray)
                        }
                        Text(engine.routingMode.title)
                            .font(.headline).foregroundColor(.white)
                        Text(engine.routingMode.subtitle)
                            .font(.caption).foregroundColor(.gray)

                        Button {
                            engine.toggleProxyEngine()
                        } label: {
                            Text(engine.proxyRunning ? "Stop Divided / Boost Engine" : "▶ Start Divided / Boost Engine")
                                .font(.subheadline.bold())
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(engine.proxyRunning ? neonCoral : neonCyan)
                                .foregroundColor(engine.proxyRunning ? .white : bgObsidian)
                                .cornerRadius(12)
                        }

                        HStack {
                            KpiTile(title: "4G ROUTED", value: NetworkEngine.formatBytes(engine.routed4gBytes), accent: neonGreen)
                            KpiTile(title: "WI-FI ROUTED", value: NetworkEngine.formatBytes(engine.routedWifiBytes), accent: neonCyan)
                            KpiTile(title: "BLOCKED", value: "\(engine.blockedRequests)", accent: neonCoral)
                        }
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke((engine.proxyRunning ? neonGreen : neonCyan).opacity(0.45), lineWidth: 1))
                    .cornerRadius(16)

                    // Mode Switcher (Divided Mode vs Boost Mode)
                    VStack(alignment: .leading, spacing: 10) {
                        Text("ROUTING MODE").font(.caption2.monospaced().bold()).foregroundColor(neonCyan)
                        ForEach(IosRoutingMode.allCases) { m in
                            let active = engine.routingMode == m
                            Button {
                                engine.setRoutingMode(m)
                            } label: {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(m.title).font(.subheadline.bold()).foregroundColor(.white)
                                    Text(m.subtitle).font(.caption).foregroundColor(.gray).multilineTextAlignment(.leading)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(12)
                                .background(active ? neonCyan.opacity(0.14) : bgSurface)
                                .overlay(RoundedRectangle(cornerRadius: 12).stroke(active ? neonCyan : borderSubtle, lineWidth: 1))
                                .cornerRadius(12)
                            }
                        }
                        Toggle(isOn: Binding(
                            get: { engine.autoFailover },
                            set: { engine.setAutoFailover($0) }
                        )) {
                            VStack(alignment: .leading) {
                                Text("Automatic Wi-Fi ↔ 4G Failover").font(.subheadline.bold()).foregroundColor(.white)
                                Text("Seamlessly falls back if either link drops").font(.caption2).foregroundColor(.gray)
                            }
                        }
                        .tint(neonCyan)
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                    .cornerRadius(16)

                    // 1-Step iPhone Wi-Fi Proxy Guide
                    VStack(alignment: .leading, spacing: 6) {
                        Text("📱 ENABLE ON iPHONE (ONE-TIME)").font(.caption2.monospaced().bold()).foregroundColor(neonAmber)
                        Text("Open iPhone Settings → Wi-Fi → tap (i) on your Wi-Fi → Configure Proxy → Manual → Server: 127.0.0.1  Port: 8888 → Save. Keep Mobile Data ON.")
                            .font(.caption).foregroundColor(.gray)
                    }
                    .padding(14)
                    .background(neonAmber.opacity(0.08))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(neonAmber.opacity(0.4), lineWidth: 1))
                    .cornerRadius(12)

                    // Permitted 4G Apps / Services & FUP Block List
                    VStack(alignment: .leading, spacing: 10) {
                        Text("PERMITTED 4G APPS & FUP BLOCKS").font(.caption2.monospaced().bold()).foregroundColor(neonCyan)
                        Text("In Divided Mode, whole phone stays on Wi-Fi — toggle 4G ON only for permitted apps, or tap ⛔ to block (0 B).")
                            .font(.caption).foregroundColor(.gray)

                        ForEach(LocalSplitProxy.appPresets) { preset in
                            let is4g = engine.permittedPresetIds.contains(preset.id)
                            let isBlk = engine.blockedPresetIds.contains(preset.id)
                            HStack(spacing: 10) {
                                Text(preset.icon).font(.title3)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(preset.name).font(.subheadline.bold()).foregroundColor(.white)
                                    Text(isBlk ? "BLOCKED (0 B)" : (is4g ? "4G / 5G PERMITTED" : "Wi-Fi (Default)"))
                                        .font(.caption2)
                                        .foregroundColor(isBlk ? neonCoral : (is4g ? neonGreen : .gray))
                                }
                                Spacer()
                                Button {
                                    engine.toggleBlockedPreset(preset.id)
                                } label: {
                                    Image(systemName: "nosign")
                                        .foregroundColor(isBlk ? neonCoral : .gray)
                                        .padding(6)
                                }
                                Toggle("", isOn: Binding(
                                    get: { is4g },
                                    set: { _ in engine.togglePermittedPreset(preset.id) }
                                ))
                                .labelsHidden()
                                .tint(neonGreen)
                            }
                            .padding(10)
                            .background(isBlk ? neonCoral.opacity(0.12) : (is4g ? neonGreen.opacity(0.10) : bgSurface))
                            .cornerRadius(10)
                        }

                        // Custom Domain Input
                        HStack(spacing: 8) {
                            TextField("Add custom domain (e.g. openai.com)", text: $customDomainText)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .padding(10)
                                .background(bgSurface)
                                .cornerRadius(8)
                                .font(.caption)
                            Button("Add 4G") {
                                engine.addCustomDomain(customDomainText)
                                customDomainText = ""
                            }
                            .padding(.horizontal, 12).padding(.vertical, 10)
                            .background(neonCyan).foregroundColor(bgObsidian)
                            .font(.caption.bold()).cornerRadius(8)
                        }

                        if !engine.custom4gDomains.isEmpty {
                            ForEach(Array(engine.custom4gDomains).sorted(), id: \.self) { dom in
                                HStack {
                                    Text("🌐 \(dom) → 4G").font(.caption.monospaced()).foregroundColor(neonGreen)
                                    Spacer()
                                    Button("Remove") { engine.removeCustomDomain(dom) }
                                        .font(.caption2).foregroundColor(neonCoral)
                                }
                                .padding(8).background(bgSurface).cornerRadius(8)
                            }
                        }
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                    .cornerRadius(16)
                }
                .padding(16)
            }
            .background(bgObsidian)
            .navigationTitle("Divided & Boost Mode")
        }
    }
}

struct DashboardTab: View {
    @EnvironmentObject var engine: NetworkEngine

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    // Connection Hero Card
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("⚡ ACTIVE LINK")
                                .font(.caption2.monospaced().bold())
                                .foregroundColor(neonCyan)
                            Spacer()
                            Text(engine.isConnected ? "● ONLINE" : "○ OFFLINE")
                                .font(.caption2.monospaced().bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 4)
                                .background((engine.isConnected ? neonGreen : neonCoral).opacity(0.18))
                                .foregroundColor(engine.isConnected ? neonGreen : neonCoral)
                                .clipShape(Capsule())
                        }
                        Text(engine.activeInterface)
                            .font(.title2.bold())
                            .foregroundColor(.white)
                        Text(engine.diagnosis)
                            .font(.caption)
                            .foregroundColor(.gray)
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(neonCyan.opacity(0.35), lineWidth: 1))
                    .cornerRadius(16)

                    // KPI Grid
                    HStack(spacing: 10) {
                        KpiTile(title: "LIVE PING", value: engine.currentPingMs > 0 ? String(format: "%.0f ms", engine.currentPingMs) : "--", accent: neonGreen)
                        KpiTile(title: "BASELINE", value: engine.ewmaPingMs > 0 ? String(format: "%.0f ms", engine.ewmaPingMs) : "--", accent: neonCyan)
                        KpiTile(title: "HEALTH", value: "\(engine.healthScore)/100", accent: engine.healthScore >= 80 ? neonGreen : neonAmber)
                    }

                    // Sparklines
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("📈 LIVE THROUGHPUT & PING")
                                .font(.caption2.monospaced().bold())
                                .foregroundColor(neonCyan)
                            Spacer()
                            Text(String(format: "▼ %.1f kbps • %@", engine.liveRxKbps, engine.pingTrend))
                                .font(.caption2.monospaced())
                                .foregroundColor(engine.spikeDetected ? neonCoral : neonGreen)
                        }
                        SparklineView(values: engine.speedHistory, color: neonCyan)
                            .frame(height: 64)
                        SparklineView(values: engine.latencyHistory, color: neonGreen)
                            .frame(height: 52)
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                    .cornerRadius(16)

                    // AI Decision Log
                    VStack(alignment: .leading, spacing: 8) {
                        Text("🧠 AI DECISION LOG")
                            .font(.caption2.monospaced().bold())
                            .foregroundColor(neonCyan)
                        ForEach(engine.aiLog.suffix(6).reversed()) { ev in
                            HStack(alignment: .top, spacing: 8) {
                                Text(ev.time)
                                    .font(.caption2.monospaced())
                                    .foregroundColor(.gray)
                                Text(ev.message)
                                    .font(.caption)
                                    .foregroundColor(.white.opacity(0.9))
                                Spacer()
                            }
                            .padding(8)
                            .background(bgSurface)
                            .cornerRadius(8)
                        }
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                    .cornerRadius(16)
                }
                .padding(16)
            }
            .background(bgObsidian)
            .navigationTitle("NetFusion Max")
        }
    }
}

struct SpeedLabTab: View {
    @EnvironmentObject var engine: NetworkEngine

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("⚡ SPEED & BUFFERBLOAT GRADER")
                            .font(.caption2.monospaced().bold())
                            .foregroundColor(neonCyan)
                        Button {
                            Task { await engine.runSpeedAndBufferbloatTest() }
                        } label: {
                            Text(engine.bloatBusy ? "Testing Throughput & Loaded Ping..." : "▶ Run Speed & Bufferbloat Test")
                                .font(.subheadline.bold())
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(neonCyan)
                                .foregroundColor(bgObsidian)
                                .cornerRadius(12)
                        }
                        .disabled(engine.bloatBusy)

                        if let r = engine.bloatResult {
                            HStack {
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(String(format: "%.1f Mbps Download", r.downloadMbps))
                                        .font(.headline).foregroundColor(.white)
                                    Text(String(format: "Idle %.0fms → Loaded %.0fms (+%.0fms)", r.idlePingMs, r.loadedPingMs, r.bloatDeltaMs))
                                        .font(.caption.monospaced()).foregroundColor(.gray)
                                }
                                Spacer()
                                Text(r.grade)
                                    .font(.largeTitle.weight(.black))
                                    .foregroundColor(r.grade.hasPrefix("A") ? neonGreen : neonAmber)
                            }
                            .padding(12)
                            .background(bgSurface)
                            .cornerRadius(12)
                        }
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                    .cornerRadius(16)

                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("🎮 GAME & CLOUD PING MATRIX")
                                .font(.caption2.monospaced().bold())
                                .foregroundColor(neonCyan)
                            Spacer()
                            Button(engine.pingBusy ? "Probing..." : "Probe 8 Servers") {
                                Task { await engine.runPingMatrix() }
                            }
                            .font(.caption.bold())
                            .disabled(engine.pingBusy)
                        }
                        if engine.pingMatrix.isEmpty {
                            Text("Tap 'Probe 8 Servers' to test Riot, Steam, Discord, Cloudflare, Google, and more.")
                                .font(.caption).foregroundColor(.gray)
                        } else {
                            ForEach(engine.pingMatrix) { row in
                                HStack {
                                    Text(row.name).font(.subheadline).foregroundColor(.white)
                                    Spacer()
                                    Text(row.latencyMs.map { String(format: "%.0f ms (±%.0f)", $0, row.jitterMs) } ?? "Timeout")
                                        .font(.caption.monospaced().bold())
                                        .foregroundColor(row.latencyMs != nil ? neonGreen : neonCoral)
                                }
                                .padding(10)
                                .background(bgSurface)
                                .cornerRadius(8)
                            }
                        }
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                    .cornerRadius(16)
                }
                .padding(16)
            }
            .background(bgObsidian)
            .navigationTitle("Speed & Ping Lab")
        }
    }
}

struct FupTab: View {
    @EnvironmentObject var engine: NetworkEngine

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    QuotaCard(
                        title: "📡 WI-FI SESSION DATA (en0)",
                        used: NetworkEngine.formatBytes(engine.wifiSessionBytes),
                        limit: "\(Int(engine.wifiDailyCapGb)) GB Cap (FUP \(Int(engine.wifiFupWarningGb)) GB)",
                        progress: min(1.0, Double(engine.wifiSessionBytes) / (engine.wifiDailyCapGb * 1073741824.0)),
                        tint: neonCyan
                    )

                    QuotaCard(
                        title: "📱 4G / 5G CELLULAR DATA (pdp_ip0)",
                        used: NetworkEngine.formatBytes(engine.cellSessionBytes),
                        limit: String(format: "%.1f GB Daily Safety Cap", engine.cellDailyCapGb),
                        progress: min(1.0, Double(engine.cellSessionBytes) / (engine.cellDailyCapGb * 1073741824.0)),
                        tint: neonGreen
                    )

                    VStack(alignment: .leading, spacing: 10) {
                        Text("FUP THRESHOLDS").font(.caption2.monospaced().bold()).foregroundColor(neonCyan)
                        Text("Wi-Fi FUP Warning: \(Int(engine.wifiFupWarningGb)) GB").font(.caption)
                        Slider(value: $engine.wifiFupWarningGb, in: 2...100, step: 1).tint(neonCyan)
                        Text("Wi-Fi Daily Cap: \(Int(engine.wifiDailyCapGb)) GB").font(.caption)
                        Slider(value: $engine.wifiDailyCapGb, in: 5...150, step: 1).tint(neonCyan)
                        Text(String(format: "4G/5G Cap: %.1f GB", engine.cellDailyCapGb)).font(.caption)
                        Slider(value: $engine.cellDailyCapGb, in: 0.5...50, step: 0.5).tint(neonGreen)

                        HStack(spacing: 10) {
                            Button("Save Quotas") { engine.saveQuotas() }
                                .frame(maxWidth: .infinity).padding(.vertical, 10)
                                .background(neonCyan).foregroundColor(bgObsidian).font(.subheadline.bold()).cornerRadius(10)
                            Button("Reset Counters") { engine.resetSessionCounters() }
                                .frame(maxWidth: .infinity).padding(.vertical, 10)
                                .background(bgSurface).foregroundColor(.white).font(.subheadline.bold()).cornerRadius(10)
                        }
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                    .cornerRadius(16)
                }
                .padding(16)
            }
            .background(bgObsidian)
            .navigationTitle("Wi-Fi & FUP")
        }
    }
}

struct DnsShieldTab: View {
    @EnvironmentObject var engine: NetworkEngine
    @Environment(\.openURL) var openURL

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("🛡️ NATIVE iOS ENCRYPTED DNS (DoH)")
                            .font(.caption2.monospaced().bold())
                            .foregroundColor(neonGreen)
                        Text("Install NetFusion Max's free Cloudflare 1.1.1.1 DNS-over-HTTPS Apple profile to bypass ISP UDP/53 DNS interception on both Wi-Fi and 4G/5G with zero battery drain.")
                            .font(.caption)
                            .foregroundColor(.gray)
                        Button {
                            if let url = URL(string: "https://netsuite-one.vercel.app/downloads/NetFusionMax_iOS_DNS.mobileconfig") {
                                openURL(url)
                            }
                        } label: {
                            Text("⚡ Install Encrypted DNS Profile (Safari)")
                                .font(.subheadline.bold())
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(neonGreen)
                                .foregroundColor(bgObsidian)
                                .cornerRadius(12)
                        }
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(neonGreen.opacity(0.45), lineWidth: 1))
                    .cornerRadius(16)

                    VStack(alignment: .leading, spacing: 10) {
                        Text("DIAGNOSTICS & RESET")
                            .font(.caption2.monospaced().bold())
                            .foregroundColor(neonCyan)
                        ShareLink(item: engine.buildDiagnosticJson()) {
                            Label("Export Diagnostic JSON Report", systemImage: "square.and.arrow.up")
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 11)
                                .background(bgSurface)
                                .foregroundColor(neonCyan)
                                .cornerRadius(10)
                        }
                        Button {
                            engine.factoryReset()
                        } label: {
                            Text("Restore to Default (Factory Reset)")
                                .font(.subheadline.bold())
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 11)
                                .background(neonCoral)
                                .foregroundColor(.white)
                                .cornerRadius(10)
                        }
                    }
                    .padding(16)
                    .background(bgCard)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                    .cornerRadius(16)
                }
                .padding(16)
            }
            .background(bgObsidian)
            .navigationTitle("DNS Shield")
        }
    }
}

struct KpiTile: View {
    let title: String
    let value: String
    let accent: Color

    var body: some View {
        VStack(spacing: 4) {
            Text(title).font(.system(size: 9, weight: .heavy, design: .monospaced)).foregroundColor(.gray)
            Text(value).font(.headline.monospaced().bold()).foregroundColor(accent)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .background(bgCard)
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(borderSubtle, lineWidth: 1))
        .cornerRadius(12)
    }
}

struct QuotaCard: View {
    let title: String
    let used: String
    let limit: String
    let progress: Double
    let tint: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(title).font(.caption2.monospaced().bold()).foregroundColor(.gray)
                Spacer()
                Text(used).font(.caption.monospaced().bold()).foregroundColor(tint)
            }
            ProgressView(value: progress).tint(tint)
            Text(limit).font(.caption2).foregroundColor(.gray)
        }
        .padding(16)
        .background(bgCard)
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(borderSubtle, lineWidth: 1))
        .cornerRadius(14)
    }
}

struct SparklineView: View {
    let values: [Double]
    let color: Color

    var body: some View {
        GeometryReader { geo in
            let maxV = max(10.0, values.max() ?? 10.0)
            let stepX = values.count > 1 ? geo.size.width / CGFloat(values.count - 1) : geo.size.width
            Path { path in
                for (i, v) in values.enumerated() {
                    let x = CGFloat(i) * stepX
                    let y = geo.size.height - CGFloat(v / maxV) * (geo.size.height - 6) - 3
                    if i == 0 { path.move(to: CGPoint(x: x, y: y)) }
                    else { path.addLine(to: CGPoint(x: x, y: y)) }
                }
            }
            .stroke(color, style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
        }
        .padding(6)
        .background(bgSurface)
        .cornerRadius(10)
    }
}
