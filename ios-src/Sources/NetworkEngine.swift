import Foundation
import Network
import Darwin

struct PingServerResult: Identifiable {
    let id = UUID()
    let name: String
    let host: String
    let latencyMs: Double?
    let jitterMs: Double
}

struct BufferbloatSummary {
    let downloadMbps: Double
    let idlePingMs: Double
    let loadedPingMs: Double
    let bloatDeltaMs: Double
    let grade: String
}

struct AiEventItem: Identifiable {
    let id = UUID()
    let time: String
    let level: String
    let message: String
}

struct InterfaceByteSnapshot {
    let wifiRx: UInt64
    let wifiTx: UInt64
    let cellRx: UInt64
    let cellTx: UInt64

    var wifiTotal: UInt64 { wifiRx &+ wifiTx }
    var cellTotal: UInt64 { cellRx &+ cellTx }
}

final class NetworkEngine: ObservableObject {

    // Live connectivity state
    @Published var isConnected: Bool = false
    @Published var activeInterface: String = "Scanning..."
    @Published var isExpensive: Bool = false
    @Published var isConstrained: Bool = false

    // Live kernel interface counters & speeds
    @Published var wifiSessionBytes: UInt64 = 0
    @Published var cellSessionBytes: UInt64 = 0
    @Published var liveRxKbps: Double = 0.0
    @Published var liveTxKbps: Double = 0.0
    @Published var speedHistory: [Double] = Array(repeating: 0.0, count: 28)

    // AI EWMA Latency & Health State
    @Published var currentPingMs: Double = 0.0
    @Published var currentJitterMs: Double = 0.0
    @Published var ewmaPingMs: Double = 0.0
    @Published var pingTrend: String = "Learning"
    @Published var spikeDetected: Bool = false
    @Published var healthScore: Int = 100
    @Published var diagnosis: String = "Learning connection baseline..."
    @Published var recommendation: String = "Keep Wi-Fi strong and install Encrypted DoH DNS to bypass ISP proxies."
    @Published var latencyHistory: [Double] = Array(repeating: 0.0, count: 28)
    @Published var aiLog: [AiEventItem] = []

    // Speed & Ping Lab
    @Published var pingMatrix: [PingServerResult] = []
    @Published var pingBusy: Bool = false
    @Published var bloatResult: BufferbloatSummary?
    @Published var bloatBusy: Bool = false

    // Divided Mode & Boost Mode Local Split Proxy (127.0.0.1:8888)
    @Published var routingMode: IosRoutingMode = .divided4gSplit
    @Published var autoFailover: Bool = true
    @Published var permittedPresetIds: Set<String> = ["riot", "discord"]
    @Published var blockedPresetIds: Set<String> = []
    @Published var custom4gDomains: Set<String> = []
    @Published var proxyRunning: Bool = false
    @Published var proxyTunnels: Int = 0
    @Published var routed4gBytes: UInt64 = 0
    @Published var routedWifiBytes: UInt64 = 0
    @Published var blockedRequests: UInt64 = 0

    // FUP Quotas (persisted via UserDefaults)
    @Published var wifiFupWarningGb: Double = 20.0
    @Published var wifiDailyCapGb: Double = 28.0
    @Published var cellDailyCapGb: Double = 2.0

    private let splitProxy = LocalSplitProxy(port: 8888)
    private let monitor = NWPathMonitor()
    private let monitorQueue = DispatchQueue(label: "com.netfusionmax.ios.path")
    private var timer: Timer?
    private var baseCounters: InterfaceByteSnapshot?
    private var lastCounters: InterfaceByteSnapshot?
    private var ewmaVar: Double = 4.0
    private var hasEwma: Bool = false
    private var tickCount: Int = 0

    static let gameEndpoints: [(String, String, UInt16)] = [
        ("Cloudflare Edge", "1.1.1.1", 443),
        ("Google Cloud", "8.8.8.8", 443),
        ("Quad9 DNS", "9.9.9.9", 443),
        ("Riot Games", "riotgames.com", 443),
        ("Steam CDN", "steampowered.com", 443),
        ("Discord", "discord.com", 443),
        ("Twitch", "twitch.tv", 443),
        ("GitHub", "github.com", 443)
    ]

    init() {
        loadQuotas()
        splitProxy.onStatsChange = { [weak self] running, tunnels, cellB, wifiB, blocked in
            DispatchQueue.main.async {
                guard let self = self else { return }
                self.proxyRunning = running
                self.proxyTunnels = tunnels
                self.routed4gBytes = cellB
                self.routedWifiBytes = wifiB
                self.blockedRequests = blocked
            }
        }
        syncProxyRules()
        appendLog("INFO", "NetFusion Max iOS AI + Divided/Boost Split Engine initialized.")
        startMonitoring()
    }

    deinit {
        splitProxy.stop()
        timer?.invalidate()
        monitor.cancel()
    }

    func syncProxyRules() {
        splitProxy.updateRules(
            mode: routingMode,
            autoFailover: autoFailover,
            permittedPresetIds: permittedPresetIds,
            blockedPresetIds: blockedPresetIds,
            customDomains: custom4gDomains
        )
    }

    func toggleProxyEngine() {
        if proxyRunning {
            splitProxy.stop()
            appendLog("INFO", "Stopped local Wi-Fi/4G split engine.")
        } else {
            syncProxyRules()
            _ = splitProxy.start()
            appendLog("ACTION", "Started \(routingMode.title) on 127.0.0.1:8888.")
        }
    }

    func setRoutingMode(_ mode: IosRoutingMode) {
        routingMode = mode
        UserDefaults.standard.set(mode.rawValue, forKey: "nfm_ios_mode")
        syncProxyRules()
        appendLog("ACTION", "Switched mode -> \(mode.title).")
    }

    func setAutoFailover(_ enabled: Bool) {
        autoFailover = enabled
        UserDefaults.standard.set(enabled, forKey: "nfm_ios_failover")
        syncProxyRules()
    }

    func togglePermittedPreset(_ id: String) {
        if permittedPresetIds.contains(id) {
            permittedPresetIds.remove(id)
        } else {
            permittedPresetIds.insert(id)
            blockedPresetIds.remove(id)
        }
        saveRoutingRules()
        syncProxyRules()
    }

    func toggleBlockedPreset(_ id: String) {
        if blockedPresetIds.contains(id) {
            blockedPresetIds.remove(id)
        } else {
            blockedPresetIds.insert(id)
            permittedPresetIds.remove(id)
        }
        saveRoutingRules()
        syncProxyRules()
    }

    func addCustomDomain(_ raw: String) {
        let cleaned = raw
            .lowercased()
            .replacingOccurrences(of: "https://", with: "")
            .replacingOccurrences(of: "http://", with: "")
            .split(separator: "/").first
            .map(String.init)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !cleaned.isEmpty, cleaned.contains(".") else { return }
        custom4gDomains.insert(cleaned)
        saveRoutingRules()
        syncProxyRules()
        appendLog("ACTION", "Added \(cleaned) -> Permitted 4G route.")
    }

    func removeCustomDomain(_ domain: String) {
        custom4gDomains.remove(domain)
        saveRoutingRules()
        syncProxyRules()
    }

    private func saveRoutingRules() {
        let d = UserDefaults.standard
        d.set(Array(permittedPresetIds), forKey: "nfm_ios_4g_presets")
        d.set(Array(blockedPresetIds), forKey: "nfm_ios_blocked_presets")
        d.set(Array(custom4gDomains), forKey: "nfm_ios_custom_domains")
    }

    func loadQuotas() {
        let d = UserDefaults.standard
        if d.double(forKey: "nfm_wifi_fup") > 0 { wifiFupWarningGb = d.double(forKey: "nfm_wifi_fup") }
        if d.double(forKey: "nfm_wifi_cap") > 0 { wifiDailyCapGb = d.double(forKey: "nfm_wifi_cap") }
        if d.double(forKey: "nfm_cell_cap") > 0 { cellDailyCapGb = d.double(forKey: "nfm_cell_cap") }
        if let mStr = d.string(forKey: "nfm_ios_mode"), let m = IosRoutingMode(rawValue: mStr) {
            routingMode = m
        }
        if d.object(forKey: "nfm_ios_failover") != nil {
            autoFailover = d.bool(forKey: "nfm_ios_failover")
        }
        if let p = d.stringArray(forKey: "nfm_ios_4g_presets") { permittedPresetIds = Set(p) }
        if let b = d.stringArray(forKey: "nfm_ios_blocked_presets") { blockedPresetIds = Set(b) }
        if let c = d.stringArray(forKey: "nfm_ios_custom_domains") { custom4gDomains = Set(c) }
    }

    func saveQuotas() {
        let d = UserDefaults.standard
        d.set(wifiFupWarningGb, forKey: "nfm_wifi_fup")
        d.set(wifiDailyCapGb, forKey: "nfm_wifi_cap")
        d.set(cellDailyCapGb, forKey: "nfm_cell_cap")
        appendLog("ACTION", "Updated FUP quotas (Wi-Fi \(Int(wifiFupWarningGb))/\(Int(wifiDailyCapGb)) GB, 4G \(String(format: "%.1f", cellDailyCapGb)) GB).")
    }

    func resetSessionCounters() {
        baseCounters = Self.readKernelInterfaceBytes()
        wifiSessionBytes = 0
        cellSessionBytes = 0
        appendLog("INFO", "Session Wi-Fi & 4G data counters reset.")
    }

    func factoryReset() {
        splitProxy.stop()
        routingMode = .divided4gSplit
        autoFailover = true
        permittedPresetIds = []
        blockedPresetIds = []
        custom4gDomains = []
        saveRoutingRules()
        syncProxyRules()
        wifiFupWarningGb = 20.0
        wifiDailyCapGb = 28.0
        cellDailyCapGb = 2.0
        saveQuotas()
        resetSessionCounters()
        appendLog("ACTION", "Restored default NetFusion Max settings.")
    }

    private func startMonitoring() {
        monitor.pathUpdateHandler = { [weak self] path in
            DispatchQueue.main.async {
                guard let self = self else { return }
                self.isConnected = (path.status == .satisfied)
                self.isExpensive = path.isExpensive
                self.isConstrained = path.isConstrained
                if path.usesInterfaceType(.wifi) {
                    self.activeInterface = "Wi-Fi"
                } else if path.usesInterfaceType(.cellular) {
                    self.activeInterface = "4G / 5G Cellular"
                } else if path.usesInterfaceType(.wiredEthernet) {
                    self.activeInterface = "Ethernet"
                } else {
                    self.activeInterface = self.isConnected ? "Connected" : "Offline"
                }
            }
        }
        monitor.start(queue: monitorQueue)

        baseCounters = Self.readKernelInterfaceBytes()
        lastCounters = baseCounters

        timer = Timer.scheduledTimer(withTimeInterval: 1.5, repeats: true) { [weak self] _ in
            self?.onTick()
        }
    }

    private func onTick() {
        tickCount += 1
        let nowC = Self.readKernelInterfaceBytes()
        if let base = baseCounters {
            wifiSessionBytes = nowC.wifiTotal >= base.wifiTotal ? (nowC.wifiTotal - base.wifiTotal) : 0
            cellSessionBytes = nowC.cellTotal >= base.cellTotal ? (nowC.cellTotal - base.cellTotal) : 0
        }
        if let prev = lastCounters {
            let dRx = (nowC.wifiRx >= prev.wifiRx ? nowC.wifiRx - prev.wifiRx : 0) &+
                      (nowC.cellRx >= prev.cellRx ? nowC.cellRx - prev.cellRx : 0)
            let dTx = (nowC.wifiTx >= prev.wifiTx ? nowC.wifiTx - prev.wifiTx : 0) &+
                      (nowC.cellTx >= prev.cellTx ? nowC.cellTx - prev.cellTx : 0)
            liveRxKbps = (Double(dRx) * 8.0) / (1.5 * 1000.0)
            liveTxKbps = (Double(dTx) * 8.0) / (1.5 * 1000.0)
            speedHistory = Array(speedHistory.dropFirst()) + [liveRxKbps]
        }
        lastCounters = nowC

        // Measure real TCP latency every ~4.5s
        if tickCount == 1 || tickCount % 3 == 0 {
            Task {
                await sampleLiveLatency()
            }
        }
    }

    @MainActor
    func sampleLiveLatency() async {
        let p1 = await Self.probeTcpMs(host: "1.1.1.1", port: 443)
        let p2 = await Self.probeTcpMs(host: "1.1.1.1", port: 443)
        let samples = [p1, p2].compactMap { $0 }
        guard !samples.isEmpty else {
            currentPingMs = 999
            pingTrend = "Offline"
            spikeDetected = true
            healthScore = 15
            diagnosis = "Unable to reach 1.1.1.1:443"
            return
        }
        let avg = samples.reduce(0, +) / Double(samples.count)
        let jit = samples.count > 1 ? abs(samples[1] - samples[0]) : 0.0
        currentPingMs = avg
        currentJitterMs = jit
        latencyHistory = Array(latencyHistory.dropFirst()) + [avg]

        updateEwmaAndHealth(avgPing: avg, jitter: jit)
    }

    func updateEwmaAndHealth(avgPing: Double, jitter: Double) {
        let eval = Self.evaluateEwma(
            avgPing: avgPing,
            jitter: jitter,
            hasBaseline: hasEwma,
            prevEwma: ewmaPingMs,
            prevVar: ewmaVar
        )
        hasEwma = true
        ewmaPingMs = eval.nextEwma
        ewmaVar = eval.nextVar
        pingTrend = eval.trend
        spikeDetected = eval.isSpike

        let score = Self.computeHealthScore(pingMs: avgPing, jitterMs: jitter, isSpike: eval.isSpike)
        healthScore = score

        if eval.isSpike {
            diagnosis = String(format: "Latency spike: %.0fms (+%.0fms above %.0fms baseline)", avgPing, avgPing - ewmaPingMs, ewmaPingMs)
            recommendation = "Switch to 5 GHz Wi-Fi or install Encrypted DoH DNS profile."
            appendLog("WARN", diagnosis)
        } else if avgPing > 90 {
            diagnosis = String(format: "Elevated latency (%.0fms, jitter %.1fms)", avgPing, jitter)
            recommendation = "Check Speed & Ping Lab to test Wi-Fi vs. 4G/5G."
        } else {
            diagnosis = String(format: "Optimal — %.1fms ping, %.1fms jitter (Base %.1fms)", avgPing, jitter, ewmaPingMs)
            recommendation = "Connection is stable. Encrypted DoH DNS keeps game CDNs unblocked."
        }
    }

    @MainActor
    func runPingMatrix() async {
        guard !pingBusy else { return }
        pingBusy = true
        defer { pingBusy = false }

        let results = await withTaskGroup(of: PingServerResult.self) { group in
            for (name, host, port) in Self.gameEndpoints {
                group.addTask {
                    let a = await Self.probeTcpMs(host: host, port: port)
                    let b = await Self.probeTcpMs(host: host, port: port)
                    let vals = [a, b].compactMap { $0 }
                    let avg = vals.isEmpty ? nil : vals.reduce(0, +) / Double(vals.count)
                    let jit = vals.count > 1 ? abs(vals[1] - vals[0]) : 0.0
                    return PingServerResult(name: name, host: host, latencyMs: avg, jitterMs: jit)
                }
            }
            var out: [PingServerResult] = []
            for await item in group { out.append(item) }
            return out.sorted { ($0.latencyMs ?? 9999) < ($1.latencyMs ?? 9999) }
        }
        pingMatrix = results
        appendLog("INFO", "Probed \(results.count) game & cloud servers.")
    }

    @MainActor
    func runSpeedAndBufferbloatTest() async {
        guard !bloatBusy else { return }
        bloatBusy = true
        defer { bloatBusy = false }

        var idleSamples: [Double] = []
        for _ in 0..<3 {
            if let ms = await Self.probeTcpMs(host: "1.1.1.1", port: 443) { idleSamples.append(ms) }
        }
        let idle = idleSamples.isEmpty ? 25.0 : idleSamples.reduce(0, +) / Double(idleSamples.count)

        var loadedSamples: [Double] = []
        var mbps = 0.0
        let url = URL(string: "https://speed.cloudflare.com/__down?bytes=6000000")!
        var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalAndRemoteCacheData, timeoutInterval: 10)
        req.setValue("NetFusionMax-iOS/2.5", forHTTPHeaderField: "User-Agent")

        let pingTask = Task { () -> [Double] in
            var arr: [Double] = []
            while !Task.isCancelled {
                if let ms = await Self.probeTcpMs(host: "1.1.1.1", port: 443) { arr.append(ms) }
                try? await Task.sleep(nanoseconds: 250_000_000)
            }
            return arr
        }

        let t0 = CFAbsoluteTimeGetCurrent()
        if let (data, _) = try? await URLSession.shared.data(for: req) {
            let sec = max(0.1, CFAbsoluteTimeGetCurrent() - t0)
            mbps = (Double(data.count) * 8.0) / (sec * 1_000_000.0)
        }
        pingTask.cancel()
        loadedSamples = await pingTask.value

        let loaded = loadedSamples.isEmpty ? idle : loadedSamples.reduce(0, +) / Double(loadedSamples.count)
        let delta = max(0.0, loaded - idle)
        let grade = Self.gradeBufferbloat(deltaMs: delta)

        bloatResult = BufferbloatSummary(
            downloadMbps: mbps,
            idlePingMs: idle,
            loadedPingMs: loaded,
            bloatDeltaMs: delta,
            grade: grade
        )
        appendLog("INFO", String(format: "Speed test: %.1f Mbps • Bufferbloat Grade %@ (+%.0fms)", mbps, grade, delta))
    }

    func buildDiagnosticJson() -> String {
        let obj: [String: Any] = [
            "app": "NetFusion Max iOS v2.5.0",
            "activeInterface": activeInterface,
            "pingMs": round(currentPingMs * 10) / 10,
            "jitterMs": round(currentJitterMs * 10) / 10,
            "ewmaBaselineMs": round(ewmaPingMs * 10) / 10,
            "pingTrend": pingTrend,
            "healthScore": healthScore,
            "wifiSessionBytes": wifiSessionBytes,
            "cellSessionBytes": cellSessionBytes
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: obj, options: [.prettyPrinted]),
              let str = String(data: data, encoding: .utf8) else {
            return "{}"
        }
        return str
    }

    private func appendLog(_ level: String, _ message: String) {
        let df = DateFormatter()
        df.dateFormat = "HH:mm:ss"
        let ts = df.string(from: Date())
        DispatchQueue.main.async {
            if self.aiLog.last?.message == message { return }
            self.aiLog.append(AiEventItem(time: ts, level: level, message: message))
            if self.aiLog.count > 30 { self.aiLog.removeFirst() }
        }
    }

    // MARK: - Pure Testable Helpers

    static func gradeBufferbloat(deltaMs: Double) -> String {
        if deltaMs <= 5 { return "A+" }
        if deltaMs <= 15 { return "A" }
        if deltaMs <= 35 { return "B" }
        if deltaMs <= 65 { return "C" }
        if deltaMs <= 120 { return "D" }
        return "F"
    }

    static func evaluateEwma(
        avgPing: Double,
        jitter: Double,
        hasBaseline: Bool,
        prevEwma: Double,
        prevVar: Double
    ) -> (nextEwma: Double, nextVar: Double, trend: String, isSpike: Bool) {
        if !hasBaseline {
            return (avgPing, max(4.0, (jitter * 1.5) * (jitter * 1.5)), "Stable", false)
        }
        let diff = avgPing - prevEwma
        let std = max(3.0, sqrt(max(1.0, prevVar)))
        let z = diff / std
        let isSpike = (z >= 2.2 && diff >= 15.0) || (jitter >= 35.0)
        let trend: String
        if isSpike {
            trend = "Spike"
        } else if diff <= -6.0 && avgPing < prevEwma * 0.88 {
            trend = "Improving"
        } else if diff >= 8.0 && avgPing > prevEwma * 1.15 {
            trend = "Degrading"
        } else {
            trend = "Stable"
        }
        let alpha = isSpike ? 0.08 : 0.22
        let nextEwma = (1.0 - alpha) * prevEwma + alpha * avgPing
        let nextVar = (1.0 - alpha) * prevVar + alpha * min(diff * diff, 2500.0)
        return (nextEwma, nextVar, trend, isSpike)
    }

    static func computeHealthScore(pingMs: Double, jitterMs: Double, isSpike: Bool) -> Int {
        var lat = 100.0
        if pingMs >= 999 { lat = 10 }
        else if pingMs > 120 { lat = 45 }
        else if pingMs > 75 { lat = 75 }

        var jit = 100.0
        if jitterMs > 40 { jit = 35 }
        else if jitterMs > 20 { jit = 70 }
        else if jitterMs > 10 { jit = 88 }

        var score = Int(round(lat * 0.55 + jit * 0.45))
        if isSpike { score = min(score, 76) }
        return max(5, min(100, score))
    }

    static func formatBytes(_ bytes: UInt64) -> String {
        if bytes < 1024 { return "\(bytes) B" }
        let kb = Double(bytes) / 1024.0
        if kb < 1024.0 { return String(format: "%.1f KB", kb) }
        let mb = kb / 1024.0
        if mb < 1024.0 { return String(format: "%.1f MB", mb) }
        return String(format: "%.2f GB", mb / 1024.0)
    }

    static func readKernelInterfaceBytes() -> InterfaceByteSnapshot {
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let first = ifaddr else {
            return InterfaceByteSnapshot(wifiRx: 0, wifiTx: 0, cellRx: 0, cellTx: 0)
        }
        defer { freeifaddrs(ifaddr) }

        var wRx: UInt64 = 0, wTx: UInt64 = 0, cRx: UInt64 = 0, cTx: UInt64 = 0
        var ptr: UnsafeMutablePointer<ifaddrs>? = first
        while let cur = ptr {
            if let addr = cur.pointee.ifa_addr, addr.pointee.sa_family == UInt8(AF_LINK),
               let data = cur.pointee.ifa_data?.assumingMemoryBound(to: if_data.self) {
                let name = String(cString: cur.pointee.ifa_name)
                if name.hasPrefix("en") {
                    wRx &+= UInt64(data.pointee.ifi_ibytes)
                    wTx &+= UInt64(data.pointee.ifi_obytes)
                } else if name.hasPrefix("pdp_ip") {
                    cRx &+= UInt64(data.pointee.ifi_ibytes)
                    cTx &+= UInt64(data.pointee.ifi_obytes)
                }
            }
            ptr = cur.pointee.ifa_next
        }
        return InterfaceByteSnapshot(wifiRx: wRx, wifiTx: wTx, cellRx: cRx, cellTx: cTx)
    }

    static func probeTcpMs(host: String, port: UInt16) async -> Double? {
        await withCheckedContinuation { cont in
            let endpointHost = NWEndpoint.Host(host)
            guard let endpointPort = NWEndpoint.Port(rawValue: port) else {
                cont.resume(returning: nil)
                return
            }
            let conn = NWConnection(host: endpointHost, port: endpointPort, using: .tcp)
            let queue = DispatchQueue(label: "com.netfusionmax.ios.probe.\(UUID().uuidString)")
            let start = CFAbsoluteTimeGetCurrent()
            let lock = NSLock()
            var finished = false

            func finish(_ val: Double?) {
                lock.lock()
                defer { lock.unlock() }
                guard !finished else { return }
                finished = true
                conn.cancel()
                cont.resume(returning: val)
            }

            conn.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    let ms = max(1.0, (CFAbsoluteTimeGetCurrent() - start) * 1000.0)
                    finish(ms)
                case .failed, .cancelled:
                    finish(nil)
                default:
                    break
                }
            }
            conn.start(queue: queue)
            queue.asyncAfter(deadline: .now() + 2.0) { finish(nil) }
        }
    }
}
