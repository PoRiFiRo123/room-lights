import XCTest
@testable import Lights

/// The WiZ direct-control signer must match roomlights/wiz.py exactly. This vector is the same one asserted by
/// test_wiz.py (test_signing_vector) and the Android WizLocalTest — keep all three in step.
final class WizLocalTests: XCTestCase {
    func testSigningVector() {
        let msg = WizLocal.signSetPilot(
            pairs: [("state", "true"), ("r", "255"), ("g", "40"), ("b", "10"), ("dimming", "80")],
            keyHex: "00112233445566778899aabbccddeeff", ts: 1700000000)
        let expected = "{\"method\":\"setPilot\",\"env\":\"pro\",\"params\":" +
            "{\"state\":true,\"r\":255,\"g\":40,\"b\":10,\"dimming\":80,\"sigTs\":1700000000}," +
            "\"hmac\":\"k5iLPyUweQsXtP2Qf228SSMtlVb5ROdJGBdZIl5I+nE=\"}"
        XCTAssertEqual(msg.flatMap { String(data: $0, encoding: .utf8) }, expected)
    }

    func testParamsTranslation() {
        XCTAssertEqual(WizLocal.params(["state": "OFF"], curBrightness: 200)?.map { $0.0 }, ["state"])
        let color = WizLocal.params(["color": ["r": 10, "g": 20, "b": 30]], curBrightness: 255)
        XCTAssertEqual(color?.map { $0.0 }, ["state", "r", "g", "b", "dimming"])
        // scenes/music are not translated here — they go through Frame
        XCTAssertNil(WizLocal.params(["effect": "Ocean"], curBrightness: 255))
    }
}
