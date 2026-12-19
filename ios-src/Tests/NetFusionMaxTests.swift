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
}
