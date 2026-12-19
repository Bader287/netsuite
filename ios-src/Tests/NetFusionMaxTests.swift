import XCTest
@testable import NetFusionMax

final class NetFusionMaxTests: XCTestCase {

    func testBufferbloatGrading() {
        XCTAssertEqual(NetworkEngine.gradeBufferbloat(deltaMs: 3), "A+")
        XCTAssertEqual(NetworkEngine.gradeBufferbloat(deltaMs: 12), "A")
        XCTAssertEqual(NetworkEngine.gradeBufferbloat(deltaMs: 30), "B")
        XCTAssertEqual(NetworkEngine.gradeBufferbloat(deltaMs: 55), "C")
        XCTAssertEqual(NetworkEngine.gradeBufferbloat(deltaMs: 95), "D")
        XCTAssertEqual(NetworkEngine.gradeBufferbloat(deltaMs: 180), "F")
    }

    func testEwmaBaselineAndSpikeDetection() {
        var ewma = 0.0
        var variance = 4.0
        var hasBase = false
        for p in [20.0, 21.0, 19.5, 20.5, 20.0] {
            let res = NetworkEngine.evaluateEwma(avgPing: p, jitter: 1.0, hasBaseline: hasBase, prevEwma: ewma, prevVar: variance)
            hasBase = true
            ewma = res.nextEwma
            variance = res.nextVar
            XCTAssertFalse(res.isSpike)
        }
        let spike = NetworkEngine.evaluateEwma(avgPing: 80.0, jitter: 22.0, hasBaseline: true, prevEwma: ewma, prevVar: variance)
        XCTAssertTrue(spike.isSpike)
        XCTAssertEqual(spike.trend, "Spike")
    }

    func testByteFormattingAndHealthScore() {
        XCTAssertEqual(NetworkEngine.formatBytes(512), "512 B")
        XCTAssertEqual(NetworkEngine.formatBytes(1024), "1.0 KB")
        XCTAssertEqual(NetworkEngine.formatBytes(1024 * 1024), "1.0 MB")
        XCTAssertEqual(NetworkEngine.computeHealthScore(pingMs: 20, jitterMs: 2, isSpike: false), 100)
        XCTAssertLessThanOrEqual(NetworkEngine.computeHealthScore(pingMs: 85, jitterMs: 25, isSpike: true), 76)
    }

    func testIosDividedModeAndBoostModeRoutingDecisions() {
        let proxy = LocalSplitProxy(port: 18888)
        // Divided Mode: only permitted presets (riot) go to 4G; tiktok blocked; everything else stays on Wi-Fi
        proxy.updateRules(
            mode: .divided4gSplit,
            autoFailover: true,
            permittedPresetIds: ["riot"],
            blockedPresetIds: ["tiktok"],
            customDomains: ["openai.com"]
        )
        XCTAssertEqual(proxy.decideRoute(host: "api.riotgames.com"), .cellular)
        XCTAssertEqual(proxy.decideRoute(host: "chat.openai.com"), .cellular)
        XCTAssertEqual(proxy.decideRoute(host: "v16.tiktokv.com"), .block)
        XCTAssertEqual(proxy.decideRoute(host: "apple.com"), .wifi)

        // Boost Mode: alternates Wi-Fi and 4G sockets while still enforcing FUP blocks
        proxy.updateRules(
            mode: .boostBonding,
            autoFailover: true,
            permittedPresetIds: [],
            blockedPresetIds: ["tiktok"],
            customDomains: []
        )
        let r1 = proxy.decideRoute(host: "cloudflare.com")
        let r2 = proxy.decideRoute(host: "cloudflare.com")
        XCTAssertNotEqual(r1, r2)
        XCTAssertEqual(proxy.decideRoute(host: "tiktok.com"), .block)
    }

    func testProxyConnectAndHttpParser() {
        let connectReq = "CONNECT api.riotgames.com:443 HTTP/1.1\r\nHost: api.riotgames.com:443\r\n\r\n"
        let p1 = LocalSplitProxy.parseProxyRequest(connectReq)
        XCTAssertNotNil(p1)
        XCTAssertTrue(p1!.isConnect)
        XCTAssertEqual(p1!.host, "api.riotgames.com")
        XCTAssertEqual(p1!.port, 443)

        let httpReq = "GET http://example.com:8080/test HTTP/1.1\r\nHost: example.com:8080\r\n\r\n"
        let p2 = LocalSplitProxy.parseProxyRequest(httpReq)
        XCTAssertNotNil(p2)
        XCTAssertFalse(p2!.isConnect)
        XCTAssertEqual(p2!.host, "example.com")
        XCTAssertEqual(p2!.port, 8080)
    }
}
