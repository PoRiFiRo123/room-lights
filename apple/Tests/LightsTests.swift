import XCTest
@testable import Lights

/// Geometry must match web/js/geometry.js exactly: shared/fixtures/expected.json is made from the JS code.
/// The Android test (GeometryTest.kt) checks the same cases.
final class LightsTests: XCTestCase {
    private func json(_ name: String) throws -> Any {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        return try JSONSerialization.jsonObject(with: Data(contentsOf: url))
    }
    private func house() throws -> House {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "sample-house", withExtension: "json"))
        return try JSONDecoder().decode(House.self, from: Data(contentsOf: url))
    }
    private func nums(_ a: Any?) -> [Double] { (a as? [Any] ?? []).map { ($0 as? NSNumber)?.doubleValue ?? 0 } }

    func testCountsAndBounds() throws {
        let want = try XCTUnwrap(try json("expected") as? [String: Any])
        let m = Geometry.build(try house())
        XCTAssertEqual(m.boxes.count, want["total"] as? Int)
        var counts: [String: Int] = [:]
        for b in m.boxes { counts[b.k, default: 0] += 1 }
        XCTAssertEqual(counts, want["counts"] as? [String: Int])
        let bounds = try XCTUnwrap(want["bounds"] as? [String: Any])
        XCTAssertEqual(m.min, nums(bounds["min"]))
        XCTAssertEqual(m.max, nums(bounds["max"]))
        XCTAssertEqual(m.labels.count, want["labels"] as? Int)
    }

    func testFirstBoxesAndGlass() throws {
        let want = try XCTUnwrap(try json("expected") as? [String: Any])
        let m = Geometry.build(try house())
        let first = try XCTUnwrap(want["first"] as? [[String: Any]])
        for (i, w) in first.enumerated() {
            XCTAssertEqual(m.boxes[i].k, w["k"] as? String, "box \(i)")
            XCTAssertEqual(m.boxes[i].s, w["s"] as? String, "box \(i)")
            XCTAssertEqual(m.boxes[i].c, nums(w["c"]), "box \(i) centre")
            XCTAssertEqual(m.boxes[i].z, nums(w["z"]), "box \(i) size")
        }
        let glass = try XCTUnwrap(want["glass"] as? [[String: Any]])
        let mine = m.boxes.filter { $0.k == "glass" }
        XCTAssertEqual(mine.count, glass.count)
        for (a, w) in zip(mine, glass) { XCTAssertEqual(a.c, nums(w["c"])); XCTAssertEqual(a.z, nums(w["z"])) }
    }

    func testBulbPositions() throws {
        let want = try XCTUnwrap(try json("expected") as? [String: Any])
        let m = Geometry.build(try house())
        let bulbs = try XCTUnwrap(want["bulbs"] as? [[String: Any]])
        XCTAssertEqual(m.bulbs.count, bulbs.count)
        for (a, w) in zip(m.bulbs, bulbs) {
            XCTAssertEqual(a.fixture, w["fixture"] as? String)
            XCTAssertEqual(a.p, nums(w["p"]), a.fixture)
        }
    }

    func testAttachAndMagnet() throws {
        let want = try XCTUnwrap(try json("expected") as? [String: Any])
        let h = try house()
        let living = h.floors[0].spaces[0]
        let e = Geometry.attach(living, wall: "e", w: 3, d: 2.5, kind: "room", id: "new", openId: "door1")
        let we = try XCTUnwrap(want["attach_e"] as? [String: Any])
        XCTAssertEqual(e.x, (we["x"] as? NSNumber)?.doubleValue)
        XCTAssertEqual(e.y, (we["y"] as? NSNumber)?.doubleValue)
        let wo = try XCTUnwrap((we["openings"] as? [[String: Any]])?.first)
        XCTAssertEqual(e.openings.first?.wall, wo["wall"] as? String)
        XCTAssertEqual(e.openings.first?.at, (wo["at"] as? NSNumber)?.doubleValue)
        let st = Geometry.attach(living, wall: "n", w: 1.2, d: 3, kind: "stairs", id: "st", openId: "x")
        let ws = try XCTUnwrap(want["attach_n_stairs"] as? [String: Any])
        XCTAssertEqual(st.dir, ws["dir"] as? String)
        XCTAssertEqual(st.y, (ws["y"] as? NSNumber)?.doubleValue)
        XCTAssertTrue(st.openings.isEmpty)
        let m = Geometry.magnet(h.floors[0], Space(id: "drag", name: "", kind: "room", x: 8.5, y: 0.13, w: 2, d: 2, dir: nil, openings: []))
        let wm = try XCTUnwrap(want["magnet"] as? [String: Any])
        XCTAssertEqual(m.0, (wm["x"] as? NSNumber)?.doubleValue)
        XCTAssertEqual(m.1, (wm["y"] as? NSNumber)?.doubleValue)
    }

    func testColours() {
        XCTAssertEqual(LightColor.hsv(0), RGB(r: 255, g: 0, b: 0))
        XCTAssertEqual(LightColor.hsv(120), RGB(r: 0, g: 255, b: 0))
        XCTAssertEqual(LightColor.kelvin(6600).r, 255)
        let hs = LightColor.toHS(RGB(r: 0, g: 0, b: 255))
        XCTAssertEqual(hs.h, 240, accuracy: 0.01)
        XCTAssertEqual(hs.s, 1, accuracy: 0.01)
    }
}
