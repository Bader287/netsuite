import Foundation
import Network

enum IosRoutingMode: String, CaseIterable, Identifiable {
    case divided4gSplit = "DIVIDED_4G_SPLIT"
    case boostBonding = "BOOST_BONDING"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .divided4gSplit: return "Divided Mode (Wi-Fi + 4G Split)"
        case .boostBonding: return "Boost Mode (Wi-Fi + 4G Bond)"
        }
    }

    var subtitle: String {
        switch self {
        case .divided4gSplit:
            return "Whole iPhone stays on Wi-Fi. Only your permitted apps/services route over 4G/5G."
        case .boostBonding:
            return "Alternates HTTP/HTTPS sockets across Wi-Fi & 4G/5G with automatic failover."
        }
    }
}

struct IosAppRulePreset: Identifiable, Hashable {
    let id: String
    let name: String
    let icon: String
    let category: String
    let domains: [String]
}

/// Real local HTTP/HTTPS CONNECT proxy (127.0.0.1:8888) using Apple's Network.framework.
/// Requires ZERO paid VPN entitlements: binds sockets directly to `.cellular` (4G/5G)
/// or `.wifi` using `NWParameters.requiredInterfaceType`.
final class LocalSplitProxy {

    static let appPresets: [IosAppRulePreset] = [
        IosAppRulePreset(id: "riot", name: "Riot Games / Wild Rift", icon: "🎮", category: "Gaming",
                         domains: ["riotgames.com", "riotcdn.net", "leagueoflegends.com", "pvp.net"]),
        IosAppRulePreset(id: "supercell", name: "Supercell (Brawl / Clash)", icon: "🎮", category: "Gaming",
                         domains: ["supercell.com", "supercell.net", "brawlstars.com", "clashroyale.com"]),
        IosAppRulePreset(id: "roblox", name: "Roblox", icon: "🎮", category: "Gaming",
                         domains: ["roblox.com", "rbxcdn.com"]),
        IosAppRulePreset(id: "steam", name: "Steam Mobile", icon: "🎮", category: "Gaming",
                         domains: ["steampowered.com", "steamcommunity.com", "steamstatic.com"]),
        IosAppRulePreset(id: "epic", name: "Epic Games / Fortnite", icon: "⚡", category: "Gaming",
                         domains: ["epicgames.com", "unrealengine.com", "ol.epicgames.com"]),
        IosAppRulePreset(id: "discord", name: "Discord", icon: "🎧", category: "Voice & Chat",
                         domains: ["discord.com", "discord.gg", "discordapp.com", "discord.media"]),
        IosAppRulePreset(id: "whatsapp", name: "WhatsApp", icon: "💬", category: "Voice & Chat",
                         domains: ["whatsapp.com", "whatsapp.net"]),
        IosAppRulePreset(id: "telegram", name: "Telegram", icon: "💬", category: "Voice & Chat",
                         domains: ["telegram.org", "t.me"]),
        IosAppRulePreset(id: "youtube", name: "YouTube", icon: "🎬", category: "Streaming",
                         domains: ["youtube.com", "googlevideo.com", "ytimg.com"]),
        IosAppRulePreset(id: "tiktok", name: "TikTok", icon: "🎵", category: "Social",
                         domains: ["tiktok.com", "tiktokv.com", "tiktokcdn.com"]),
        IosAppRulePreset(id: "instagram", name: "Instagram", icon: "📸", category: "Social",
                         domains: ["instagram.com", "cdninstagram.com"]),
        IosAppRulePreset(id: "twitch", name: "Twitch", icon: "📡", category: "Streaming",
                         domains: ["twitch.tv", "ttvnw.net", "jtvnw.net"])
    ]

    let port: UInt16
    private var listener: NWListener?
    private let queue = DispatchQueue(label: "com.netfusionmax.ios.proxy", attributes: .concurrent)
    private let stateLock = NSLock()

    private var mode: IosRoutingMode = .divided4gSplit
    private var autoFailover: Bool = true
    private var permittedDomains: Set<String> = []
    private var blockedDomains: Set<String> = []
    private var rrCounter: Int = 0

    private(set) var isRunning: Bool = false
    private(set) var activeTunnels: Int = 0
    private(set) var routed4gBytes: UInt64 = 0
    private(set) var routedWifiBytes: UInt64 = 0
    private(set) var blockedRequests: UInt64 = 0

    var onStatsChange: ((_ running: Bool, _ tunnels: Int, _ cellB: UInt64, _ wifiB: UInt64, _ blocked: UInt64) -> Void)?

    init(port: UInt16 = 8888) {
        self.port = port
    }

    func updateRules(
        mode: IosRoutingMode,
        autoFailover: Bool,
        permittedPresetIds: Set<String>,
        blockedPresetIds: Set<String>,
        customDomains: Set<String>
    ) {
        let pDoms = Self.expandDomains(presetIds: permittedPresetIds).union(customDomains.map { $0.lowercased() })
        let bDoms = Self.expandDomains(presetIds: blockedPresetIds)
        stateLock.lock()
        self.mode = mode
        self.autoFailover = autoFailover
        self.permittedDomains = pDoms
        self.blockedDomains = bDoms
        stateLock.unlock()
    }

    static func expandDomains(presetIds: Set<String>) -> Set<String> {
        var out = Set<String>()
        for preset in appPresets where presetIds.contains(preset.id) {
            for d in preset.domains { out.insert(d.lowercased()) }
        }
        return out
    }

    static func matchesDomainList(host: String, domains: Set<String>) -> Bool {
        let h = host.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        for d in domains {
            if h == d || h.hasSuffix("." + d) { return true }
        }
        return false
    }

    func start() -> Bool {
        stop()
        guard let nwPort = NWEndpoint.Port(rawValue: port) else { return false }
        let params = NWParameters.tcp
        params.allowLocalEndpointReuse = true
        guard let newListener = try? NWListener(using: params, on: nwPort) else { return false }

        newListener.stateUpdateHandler = { [weak self] st in
            guard let self = self else { return }
            switch st {
            case .ready:
                self.stateLock.lock()
                self.isRunning = true
                self.stateLock.unlock()
                self.emitStats()
            case .failed, .cancelled:
                self.stateLock.lock()
                self.isRunning = false
                self.stateLock.unlock()
                self.emitStats()
            default:
                break
            }
        }

        newListener.newConnectionHandler = { [weak self] clientConn in
            self?.handleClient(clientConn)
        }

        listener = newListener
        newListener.start(queue: queue)
        return true
    }

    func stop() {
        listener?.cancel()
        listener = nil
        stateLock.lock()
        isRunning = false
        activeTunnels = 0
        stateLock.unlock()
        emitStats()
    }

    private func handleClient(_ client: NWConnection) {
        client.start(queue: queue)
        client.receive(minimumIncompleteLength: 1, maximumLength: 16384) { [weak self] data, _, _, err in
            guard let self = self, let data = data, !data.isEmpty, err == nil,
                  let headerText = String(data: data, encoding: .utf8) else {
                client.cancel()
                return
            }

            guard let parsed = Self.parseProxyRequest(headerText) else {
                client.cancel()
                return
            }

            let decision = self.decideRoute(host: parsed.host)
            if decision == .block {
                self.stateLock.lock()
                self.blockedRequests &+= 1
                self.stateLock.unlock()
                self.emitStats()
                let forbidden = "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".data(using: .utf8)!
                client.send(content: forbidden, completion: .contentProcessed { _ in client.cancel() })
                return
            }

            self.connectUpstream(
                client: client,
                host: parsed.host,
                port: parsed.port,
                isConnect: parsed.isConnect,
                initialPayload: data,
                preferCellular: (decision == .cellular),
                allowFailover: self.readAutoFailover()
            )
        }
    }

    enum RouteDecision { case wifi, cellular, block }

    func decideRoute(host: String) -> RouteDecision {
        stateLock.lock()
        let curMode = mode
        let pDoms = permittedDomains
        let bDoms = blockedDomains
        var rr = rrCounter
        if curMode == .boostBonding { rrCounter &+= 1 }
        stateLock.unlock()

        if Self.matchesDomainList(host: host, domains: bDoms) {
            return .block
        }
        switch curMode {
        case .divided4gSplit:
            return Self.matchesDomainList(host: host, domains: pDoms) ? .cellular : .wifi
        case .boostBonding:
            return (rr % 2 == 1) ? .cellular : .wifi
        }
    }

    private func readAutoFailover() -> Bool {
        stateLock.lock()
        defer { stateLock.unlock() }
        return autoFailover
    }

    private func connectUpstream(
        client: NWConnection,
        host: String,
        port: UInt16,
        isConnect: Bool,
        initialPayload: Data,
        preferCellular: Bool,
        allowFailover: Bool
    ) {
        guard let nwPort = NWEndpoint.Port(rawValue: port) else {
            client.cancel()
            return
        }

        let params = NWParameters.tcp
        params.requiredInterfaceType = preferCellular ? .cellular : .wifi
        if let tcpOpts = params.defaultProtocolStack.transportProtocol as? NWProtocolTCP.Options {
            tcpOpts.noDelay = true
            tcpOpts.connectionTimeout = 5
        }

        let upstream = NWConnection(host: NWEndpoint.Host(host), port: nwPort, using: params)
        let connLock = NSLock()
        var handedOff = false

        upstream.stateUpdateHandler = { [weak self] state in
            guard let self = self else { return }
            switch state {
            case .ready:
                connLock.lock()
                if handedOff { connLock.unlock(); return }
                handedOff = true
                connLock.unlock()

                self.adjustTunnels(+1)
                if isConnect {
                    let ok = "HTTP/1.1 200 Connection Established\r\n\r\n".data(using: .utf8)!
                    client.send(content: ok, completion: .contentProcessed { sendErr in
                        if sendErr != nil {
                            self.teardown(client: client, upstream: upstream)
                        } else {
                            self.pipe(from: client, to: upstream, usedCellular: preferCellular)
                            self.pipe(from: upstream, to: client, usedCellular: preferCellular)
                        }
                    })
                } else {
                    self.recordBytes(usedCellular: preferCellular, count: UInt64(initialPayload.count))
                    upstream.send(content: initialPayload, completion: .contentProcessed { sendErr in
                        if sendErr != nil {
                            self.teardown(client: client, upstream: upstream)
                        } else {
                            self.pipe(from: client, to: upstream, usedCellular: preferCellular)
                            self.pipe(from: upstream, to: client, usedCellular: preferCellular)
                        }
                    })
                }

            case .failed:
                connLock.lock()
                let already = handedOff
                handedOff = true
                connLock.unlock()
                upstream.cancel()
                if !already && allowFailover {
                    self.connectUpstream(
                        client: client,
                        host: host,
                        port: port,
                        isConnect: isConnect,
                        initialPayload: initialPayload,
                        preferCellular: !preferCellular,
                        allowFailover: false
                    )
                } else {
                    client.cancel()
                }
            default:
                break
            }
        }
        upstream.start(queue: queue)
    }

    private func pipe(from src: NWConnection, to dst: NWConnection, usedCellular: Bool) {
        src.receive(minimumIncompleteLength: 1, maximumLength: 32768) { [weak self] data, _, isComplete, err in
            guard let self = self else { return }
            if let data = data, !data.isEmpty {
                self.recordBytes(usedCellular: usedCellular, count: UInt64(data.count))
                dst.send(content: data, completion: .contentProcessed { sendErr in
                    if sendErr != nil || isComplete {
                        self.teardown(client: src, upstream: dst)
                    } else {
                        self.pipe(from: src, to: dst, usedCellular: usedCellular)
                    }
                })
            } else if isComplete || err != nil {
                self.teardown(client: src, upstream: dst)
            }
        }
    }

    private func teardown(client: NWConnection, upstream: NWConnection) {
        client.cancel()
        upstream.cancel()
        adjustTunnels(-1)
    }

    private func adjustTunnels(_ delta: Int) {
        stateLock.lock()
        activeTunnels = max(0, activeTunnels + delta)
        stateLock.unlock()
        emitStats()
    }

    private func recordBytes(usedCellular: Bool, count: UInt64) {
        stateLock.lock()
        if usedCellular { routed4gBytes &+= count } else { routedWifiBytes &+= count }
        stateLock.unlock()
    }

    private func emitStats() {
        stateLock.lock()
        let r = isRunning, t = activeTunnels, c = routed4gBytes, w = routedWifiBytes, b = blockedRequests
        stateLock.unlock()
        onStatsChange?(r, t, c, w, b)
    }

    struct ParsedProxyRequest {
        let isConnect: Bool
        let host: String
        let port: UInt16
    }

    static func parseProxyRequest(_ raw: String) -> ParsedProxyRequest? {
        guard let firstLine = raw.components(separatedBy: "\r\n").first else { return nil }
        let parts = firstLine.split(separator: " ")
        guard parts.count >= 2 else { return nil }
        let method = String(parts[0]).uppercased()
        let target = String(parts[1])

        if method == "CONNECT" {
            let hp = target.split(separator: ":")
            guard let h = hp.first, !h.isEmpty else { return nil }
            let p = hp.count > 1 ? (UInt16(hp[1]) ?? 443) : 443
            return ParsedProxyRequest(isConnect: true, host: String(h), port: p)
        }

        if let url = URL(string: target), let host = url.host, !host.isEmpty {
            let p = UInt16(url.port ?? (url.scheme == "https" ? 443 : 80))
            return ParsedProxyRequest(isConnect: false, host: host, port: p)
        }

        for line in raw.components(separatedBy: "\r\n") {
            if line.lowercased().hasPrefix("host:") {
                let val = line.dropFirst(5).trimmingCharacters(in: .whitespaces)
                let hp = val.split(separator: ":")
                if let h = hp.first, !h.isEmpty {
                    let p = hp.count > 1 ? (UInt16(hp[1]) ?? 80) : 80
                    return ParsedProxyRequest(isConnect: false, host: String(h), port: p)
                }
            }
        }
        return nil
    }
}
