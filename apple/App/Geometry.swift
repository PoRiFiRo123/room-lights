import Foundation

/// House geometry: the same algorithm as web/js/geometry.js and the Android app's Geometry.kt.
/// shared/fixtures/expected.json keeps them in step (LightsTests checks it). World: x east, y up, z south (= plan y).
enum Geometry {
    static let T = 0.12, SLAB = 0.1, RAIL_H = 1.0, BULB_OFF = 0.1, EPS = 0.05

    struct Box: Equatable { var k: String; var f: String; var s: String; var c: [Double]; var z: [Double] }
    struct Label { var text: String; var f: String; var s: String; var p: [Double] }
    struct BulbSpot { var fixture: String; var bulb: String?; var f: String; var s: String; var wall: String; var p: [Double] }
    struct Model { var boxes: [Box]; var labels: [Label]; var bulbs: [BulbSpot]; var min: [Double]; var max: [Double] }
    struct Line { var axisX: Bool; var edge: Double; var from: Double; var to: Double; var inward: Double }
    struct Cut { var a: Double; var b: Double; var kind: String; var height: Double; var sill: Double }

    /// JavaScript's Math.round (halves go up, also for negatives), so all three platforms agree to the millimetre.
    static func jsRound(_ v: Double) -> Double { (v + 0.5).rounded(.down) }
    static func r3(_ v: Double) -> Double { jsRound(v * 1000) / 1000 }

    static func elevations(_ house: House) -> [String: Double] {
        var out: [String: Double] = [:]; var e = 0.0
        for f in house.floors.sorted(by: { $0.level < $1.level }) { out[f.id] = e; e += f.height + SLAB }
        return out
    }

    static func wallLine(_ s: Space, _ wall: String) -> Line {
        switch wall {
        case "n": return Line(axisX: true, edge: s.y, from: s.x, to: s.x + s.w, inward: 1)
        case "s": return Line(axisX: true, edge: s.y + s.d, from: s.x, to: s.x + s.w, inward: -1)
        case "w": return Line(axisX: false, edge: s.x, from: s.y, to: s.y + s.d, inward: 1)
        default: return Line(axisX: false, edge: s.x + s.w, from: s.y, to: s.y + s.d, inward: -1)
        }
    }

    static func cuts(_ floor: Floor, _ s: Space, _ wall: String) -> [Cut] {
        let me = wallLine(s, wall)
        var out: [Cut] = []
        for o in floor.spaces {
            for op in o.openings {
                let l = wallLine(o, op.wall)
                if l.axisX != me.axisX || abs(l.edge - me.edge) > EPS { continue }
                let a = Swift.max(l.from + op.at, me.from), b = Swift.min(l.from + op.at + op.width, me.to)
                if b - a > 0.01 { out.append(Cut(a: a, b: b, kind: op.kind, height: op.height, sill: op.sill ?? 0)) }
            }
        }
        return out.sorted { $0.a != $1.a ? $0.a < $1.a : $0.b < $1.b }
    }

    private static func box(_ out: inout [Box], _ k: String, _ f: String, _ s: String,
                            _ x0: Double, _ x1: Double, _ y0: Double, _ y1: Double, _ z0: Double, _ z1: Double) {
        if x1 - x0 < 0.001 || y1 - y0 < 0.001 || z1 - z0 < 0.001 { return }
        out.append(Box(k: k, f: f, s: s, c: [r3((x0 + x1) / 2), r3((y0 + y1) / 2), r3((z0 + z1) / 2)], z: [r3(x1 - x0), r3(y1 - y0), r3(z1 - z0)]))
    }

    private static func wallBox(_ out: inout [Box], _ k: String, _ f: String, _ s: Space, _ line: Line,
                                _ a: Double, _ b: Double, _ y0: Double, _ y1: Double, _ thick: Double) {
        let c = line.edge + line.inward * thick / 2
        if line.axisX { box(&out, k, f, s.id, a, b, y0, y1, c - thick / 2, c + thick / 2) }
        else { box(&out, k, f, s.id, c - thick / 2, c + thick / 2, y0, y1, a, b) }
    }

    static func build(_ house: House) -> Model {
        let elev = elevations(house)
        var boxes: [Box] = [], labels: [Label] = [], bulbs: [BulbSpot] = []
        for floor in house.floors {
            let e = elev[floor.id] ?? 0, H = floor.height
            for s in floor.spaces {
                box(&boxes, "slab", floor.id, s.id, s.x, s.x + s.w, e - SLAB, e, s.y, s.y + s.d)
                labels.append(Label(text: s.name, f: floor.id, s: s.id, p: [r3(s.x + s.w / 2), r3(e + 0.05), r3(s.y + s.d / 2)]))
                if s.kind == "stairs" { stairs(&boxes, floor, s, e, H); continue }
                let rail = s.kind == "balcony"
                let wallH = rail ? RAIL_H : H, thick = rail ? 0.06 : T, kind = rail ? "rail" : "wall"
                for wall in ["n", "e", "s", "w"] {
                    let line = wallLine(s, wall)
                    var pos = line.from
                    for cut in cuts(floor, s, wall) {
                        if cut.a > pos { wallBox(&boxes, kind, floor.id, s, line, pos, cut.a, e, e + wallH, thick) }
                        let a = Swift.max(cut.a, pos), b = cut.b
                        if b > a {
                            if cut.kind == "window" {
                                let top = Swift.min(wallH, cut.sill + cut.height)
                                wallBox(&boxes, kind, floor.id, s, line, a, b, e, e + Swift.min(cut.sill, wallH), thick)
                                wallBox(&boxes, "glass", floor.id, s, line, a, b, e + cut.sill, e + top, 0.03)
                                wallBox(&boxes, kind, floor.id, s, line, a, b, e + top, e + wallH, thick)
                            } else if !rail {
                                wallBox(&boxes, kind, floor.id, s, line, a, b, e + Swift.min(cut.height, wallH), e + wallH, thick)
                            }
                        }
                        pos = Swift.max(pos, cut.b)
                    }
                    if line.to > pos { wallBox(&boxes, kind, floor.id, s, line, pos, line.to, e, e + wallH, thick) }
                }
            }
        }
        var spaces: [String: (Floor, Space)] = [:]
        for f in house.floors { for s in f.spaces { spaces[s.id] = (f, s) } }
        for x in house.fixtures {
            guard let hit = spaces[x.space] else { continue }
            let (f, s) = hit
            bulbs.append(BulbSpot(fixture: x.id, bulb: x.bulb, f: f.id, s: x.space, wall: x.wall,
                                  p: fixturePoint(s, x, elev[f.id] ?? 0, f.height)))
        }
        let (mn, mx) = bounds(boxes)
        return Model(boxes: boxes, labels: labels, bulbs: bulbs, min: mn, max: mx)
    }

    static func fixturePoint(_ s: Space, _ x: Fixture, _ e: Double, _ H: Double) -> [Double] {
        if x.wall == "c" { return [r3(s.x + x.at), r3(e + H - 0.18), r3(s.y + (x.at2 ?? s.d / 2))] }
        let line = wallLine(s, x.wall), y = r3(e + x.h)
        let c = r3(line.edge + line.inward * (T + BULB_OFF)), along = r3(line.from + x.at)
        return line.axisX ? [along, y, c] : [c, y, along]
    }

    private static func stairs(_ boxes: inout [Box], _ floor: Floor, _ s: Space, _ e: Double, _ H: Double) {
        let n = Swift.max(4, Int(jsRound(H / 0.18))), rise = (H + SLAB) / Double(n)
        let along = (s.dir == "n" || s.dir == "s") ? s.d : s.w
        let run = along / Double(n)
        for i in 0..<n {
            let top = e + Double(i + 1) * rise
            var x0 = s.x, x1 = s.x + s.w, z0 = s.y, z1 = s.y + s.d
            switch s.dir ?? "n" {
            case "n": z1 = s.y + s.d - Double(i) * run; z0 = z1 - run
            case "s": z0 = s.y + Double(i) * run; z1 = z0 + run
            case "w": x1 = s.x + s.w - Double(i) * run; x0 = x1 - run
            default: x0 = s.x + Double(i) * run; x1 = x0 + run
            }
            box(&boxes, "step", floor.id, s.id, x0, x1, top - Swift.min(rise * 1.6, top - e), top, z0, z1)
        }
    }

    private static func bounds(_ boxes: [Box]) -> ([Double], [Double]) {
        if boxes.isEmpty { return ([0, 0, 0], [4, 3, 4]) }
        var mn = [Double.infinity, .infinity, .infinity], mx = [-Double.infinity, -.infinity, -.infinity]
        for b in boxes { for i in 0..<3 { mn[i] = Swift.min(mn[i], b.c[i] - b.z[i] / 2); mx[i] = Swift.max(mx[i], b.c[i] + b.z[i] / 2) } }
        return (mn.map(r3), mx.map(r3))
    }

    // MARK: editing helpers (same as geometry.js)

    static func snap(_ v: Double, _ step: Double = 0.05) -> Double { jsRound(v / step) * step }

    static func attach(_ s: Space, wall: String, w: Double, d: Double, kind: String, id: String, openId: String) -> Space {
        var x: Double, y: Double
        switch wall {
        case "n": x = s.x + (s.w - w) / 2; y = s.y - d
        case "s": x = s.x + (s.w - w) / 2; y = s.y + s.d
        case "w": x = s.x - w; y = s.y + (s.d - d) / 2
        default: x = s.x + s.w; y = s.y + (s.d - d) / 2
        }
        let opposite = ["n": "s", "s": "n", "e": "w", "w": "e"][wall] ?? "s"
        let len = (opposite == "n" || opposite == "s") ? w : d
        let shared = Swift.min(len, (wall == "n" || wall == "s") ? s.w : s.d)
        let width = Swift.min(kind == "balcony" ? 1.0 : 0.9, Swift.max(0.3, shared - 0.2))
        var space = Space(id: id, name: Kinds.niceName(kind), kind: kind, x: r3(snap(x)), y: r3(snap(y)), w: w, d: d, dir: nil, openings: [])
        if kind == "stairs" { space.dir = wall }
        else {
            space.openings.append(Opening(id: openId, wall: opposite, kind: kind == "hall" ? "arch" : "door",
                                          at: r3(snap((len - width) / 2)), width: width, height: 2.1, sill: 0))
        }
        return space
    }

    static func overlaps(_ floor: Floor, _ s: Space) -> [Space] {
        floor.spaces.filter { o in
            o.id != s.id && Swift.min(o.x + o.w, s.x + s.w) - Swift.max(o.x, s.x) > 0.1 && Swift.min(o.y + o.d, s.y + s.d) - Swift.max(o.y, s.y) > 0.1
        }
    }

    static func magnet(_ floor: Floor, _ s: Space, reach: Double = 0.25) -> (Double, Double) {
        var bestX = reach, bestY = reach, dx = 0.0, dy = 0.0
        for o in floor.spaces where o.id != s.id {
            for (mine, theirs) in [(s.x, o.x), (s.x, o.x + o.w), (s.x + s.w, o.x), (s.x + s.w, o.x + o.w)] {
                let g = abs(theirs - mine); if g < bestX { bestX = g; dx = theirs - mine }
            }
            for (mine, theirs) in [(s.y, o.y), (s.y, o.y + o.d), (s.y + s.d, o.y), (s.y + s.d, o.y + o.d)] {
                let g = abs(theirs - mine); if g < bestY { bestY = g; dy = theirs - mine }
            }
        }
        return (r3(snap(s.x + dx)), r3(snap(s.y + dy)))
    }
}
