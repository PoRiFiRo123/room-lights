import SwiftUI

/// Build's top-down plan (web: js/plan.js). Drag a room (it snaps to its neighbours), drag the white handles to resize,
/// tap a yellow + on a wall to attach a room there, pinch to zoom, drag empty space to pan.
struct PlanView: View {
    @Environment(Store.self) private var store
    let floorId: String
    @Binding var selected: String?
    var fitToken: Int
    var onAttach: (String, String) -> Void

    @State private var scale: CGFloat = 46
    @State private var tx: CGFloat = 0
    @State private var ty: CGFloat = 0
    @State private var size: CGSize = .zero
    @State private var drag: DragKind?
    @State private var pinchBase: (s: CGFloat, tx: CGFloat, ty: CGFloat)?
    @State private var fittedFor: Int = -1
    @Environment(\.colorScheme) private var scheme

    /// Plan colours for light and dark (web: --plan-* and --k-* in app.css).
    private struct Palette {
        var bg, grid, grid2, wall, rail, text, dim, arc: Color
        var fills: [String: Color]
    }
    private var pal: Palette {
        func h(_ x: String) -> Color { Color(hex: x) }
        return scheme == .dark
            ? Palette(bg: h("#0A0B0E"), grid: .white.opacity(0.035), grid2: .white.opacity(0.08), wall: h("#ECE8DF"), rail: h("#9AA3AD"),
                      text: .white, dim: .white.opacity(0.55), arc: .white.opacity(0.4),
                      fills: ["room": h("#3A2F26"), "hall": h("#2F2C29"), "kitchen": h("#263236"), "bath": h("#223443"), "stairs": h("#33291F"), "balcony": h("#2A2E33")])
            : Palette(bg: h("#FBFBFD"), grid: .black.opacity(0.04), grid2: .black.opacity(0.09), wall: h("#3A3A3C"), rail: h("#8E8E93"),
                      text: h("#1C1C1E"), dim: Color(red: 60 / 255, green: 60 / 255, blue: 67 / 255).opacity(0.6), arc: .black.opacity(0.3),
                      fills: ["room": h("#F1E7DB"), "hall": h("#ECEBE8"), "kitchen": h("#E1EDF0"), "bath": h("#DDE9F5"), "stairs": h("#EEE2D3"), "balcony": h("#E6E9ED")])
    }

    enum DragKind {
        case pan(tx0: CGFloat, ty0: CGFloat, moved: Bool)
        case move(id: String, x0: Double, y0: Double, moved: Bool)
        case resize(id: String, handle: String, w0: Double, d0: Double)
        case add(wall: String)
    }

    private var floor: Floor? { store.house.floors.first { $0.id == floorId } }
    private func X(_ x: Double) -> CGFloat { CGFloat(x) * scale + tx }
    private func Y(_ y: Double) -> CGFloat { CGFloat(y) * scale + ty }

    var body: some View {
        GeometryReader { geo in
            Canvas { ctx, sz in draw(&ctx, sz) }
                .background(pal.bg)
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance: 0).onChanged(dragChanged).onEnded(dragEnded))
                .simultaneousGesture(MagnifyGesture().onChanged { v in
                    let base = pinchBase ?? (s: scale, tx: tx, ty: ty)
                    if pinchBase == nil { pinchBase = base; drag = nil }
                    let ns = max(12, min(180, base.s * v.magnification))
                    let a = v.startLocation
                    tx = a.x - (a.x - base.tx) * ns / base.s
                    ty = a.y - (a.y - base.ty) * ns / base.s
                    scale = ns
                }.onEnded { _ in pinchBase = nil })
                .onAppear { size = geo.size; fit() }
                .onChange(of: geo.size) { _, s in size = s }
                .onChange(of: fitToken) { _, _ in fit() }
                .onChange(of: floorId) { _, _ in fit() }
                .onChange(of: store.houseLoaded) { _, _ in fit() }
                .onChange(of: selected) { _, id in if let id { withAnimation(.snappy) { focus(id) } } }
        }
        .accessibilityLabel("Floor plan")
    }

    // MARK: view

    func fit() {
        let w = size.width > 0 ? size.width : 390, h = size.height > 0 ? size.height : 700
        guard let f = floor, !f.spaces.isEmpty else { scale = 46; tx = w / 2; ty = h * 0.42; return }
        let x0 = f.spaces.map(\.x).min()!, y0 = f.spaces.map(\.y).min()!
        let x1 = f.spaces.map { $0.x + $0.w }.max()!, y1 = f.spaces.map { $0.y + $0.d }.max()!
        let top: CGFloat = 80, bottom: CGFloat = 170
        let s = max(14, min(140, min((w - 60) / CGFloat(x1 - x0 + 1.4), (h - top - bottom) / CGFloat(y1 - y0 + 1.4))))
        scale = s
        tx = w / 2 - CGFloat(x0 + x1) / 2 * s
        ty = top + (h - top - bottom) / 2 - CGFloat(y0 + y1) / 2 * s
    }

    /// Keep a selected room and its + buttons above the inspector sheet (the lower half).
    func focus(_ id: String) {
        guard let sp = floor?.spaces.first(where: { $0.id == id }) else { return }
        let w = size.width, h = size.height, top: CGFloat = 76, bottom = h * 0.5
        let fitS = min((w - 100) / CGFloat(sp.w), (bottom - top - 80) / CGFloat(sp.d))
        if scale > fitS { scale = max(12, fitS) }
        let x0 = X(sp.x) - 40, x1 = X(sp.x + sp.w) + 40, y0 = Y(sp.y) - 40, y1 = Y(sp.y + sp.d) + 40
        if x0 < 10 || x1 > w - 10 { tx += w / 2 - (x0 + x1) / 2 }
        if y0 < top || y1 > bottom { ty += (top + bottom) / 2 - (y0 + y1) / 2 }
    }

    // MARK: drawing

    private static let fills: [String: Color] = [
        "room": Color(red: 0.23, green: 0.18, blue: 0.15), "hall": Color(red: 0.18, green: 0.17, blue: 0.16),
        "kitchen": Color(red: 0.15, green: 0.2, blue: 0.21), "bath": Color(red: 0.13, green: 0.2, blue: 0.26),
        "stairs": Color(red: 0.2, green: 0.16, blue: 0.12), "balcony": Color(red: 0.16, green: 0.18, blue: 0.2)]

    private func draw(_ ctx: inout GraphicsContext, _ sz: CGSize) {
        guard let f = floor else { return }
        // grid
        let step: Double = scale < 22 ? 2 : scale < 40 ? 1 : 0.5
        let gx0 = Double(-tx / scale), gx1 = Double((sz.width - tx) / scale), gy0 = Double(-ty / scale), gy1 = Double((sz.height - ty) / scale)
        var x = (gx0 / step).rounded(.down) * step
        while x <= gx1 {
            let major = abs(x.truncatingRemainder(dividingBy: 1)) < 1e-6
            ctx.stroke(Path { $0.move(to: CGPoint(x: X(x), y: 0)); $0.addLine(to: CGPoint(x: X(x), y: sz.height)) }, with: .color(major ? pal.grid2 : pal.grid))
            x += step
        }
        var y = (gy0 / step).rounded(.down) * step
        while y <= gy1 {
            let major = abs(y.truncatingRemainder(dividingBy: 1)) < 1e-6
            ctx.stroke(Path { $0.move(to: CGPoint(x: 0, y: Y(y))); $0.addLine(to: CGPoint(x: sz.width, y: Y(y))) }, with: .color(major ? pal.grid2 : pal.grid))
            y += step
        }
        // the floor below, faintly
        let floors = store.sortedFloors
        if let i = floors.firstIndex(where: { $0.id == f.id }), i > 0 {
            for sp in floors[i - 1].spaces {
                ctx.stroke(Path(rect(sp)), with: .color(pal.dim.opacity(0.4)), style: StrokeStyle(lineWidth: 1, dash: [4, 4]))
            }
        }
        for sp in f.spaces { drawSpace(&ctx, f, sp) }
        // bulbs
        let elev = Geometry.elevations(store.house)
        let byId = Dictionary(uniqueKeysWithValues: store.bulbs.map { ($0.id, $0) })
        for fx in store.house.fixtures where fx.floor == f.id {
            guard let sp = f.spaces.first(where: { $0.id == fx.space }) else { continue }
            let p = Geometry.fixturePoint(sp, fx, elev[f.id] ?? 0, f.height)
            let b = fx.bulb.flatMap { byId[$0] }
            let on = b?.state.isOn ?? false
            let c = on ? Color(rgb: LightColor.of(b!.state)) : Color(white: 0.39)
            let r = max(5, min(10, scale * 0.14))
            let pt = CGPoint(x: X(p[0]), y: Y(p[2]))
            if on { ctx.fill(Path(ellipseIn: CGRect(x: pt.x - r * 2.6, y: pt.y - r * 2.6, width: r * 5.2, height: r * 5.2)), with: .color(c.opacity(0.22))) }
            ctx.fill(Path(ellipseIn: CGRect(x: pt.x - r, y: pt.y - r, width: r * 2, height: r * 2)), with: .color(c))
            ctx.stroke(Path(ellipseIn: CGRect(x: pt.x - r, y: pt.y - r, width: r * 2, height: r * 2)), with: .color(.black.opacity(0.6)), lineWidth: 1.5)
        }
        if let sel = f.spaces.first(where: { $0.id == selected }) { drawTools(&ctx, sel) }
    }

    private func rect(_ sp: Space) -> CGRect { CGRect(x: X(sp.x), y: Y(sp.y), width: CGFloat(sp.w) * scale, height: CGFloat(sp.d) * scale) }

    private func drawSpace(_ ctx: inout GraphicsContext, _ f: Floor, _ sp: Space) {
        let r = rect(sp)
        ctx.fill(Path(roundedRect: r, cornerRadius: 3), with: .color(pal.fills[sp.kind] ?? pal.fills["room"]!))
        if sp.kind == "stairs" {
            let n = 10, horiz = sp.dir == "e" || sp.dir == "w"
            for i in 1..<n {
                let t = CGFloat(i) / CGFloat(n)
                ctx.stroke(Path { p in
                    if horiz { p.move(to: CGPoint(x: r.minX + r.width * t, y: r.minY)); p.addLine(to: CGPoint(x: r.minX + r.width * t, y: r.maxY)) }
                    else { p.move(to: CGPoint(x: r.minX, y: r.minY + r.height * t)); p.addLine(to: CGPoint(x: r.maxX, y: r.minY + r.height * t)) }
                }, with: .color(pal.dim.opacity(0.45)))
            }
            let v: (CGFloat, CGFloat) = ["n": (0, -1), "s": (0, 1), "e": (1, 0), "w": (-1, 0)][sp.dir ?? "n"] ?? (0, -1)
            let L = min(r.width, r.height) * 0.32 + (horiz ? r.width : r.height) * 0.18
            let c = CGPoint(x: r.midX, y: r.midY)
            ctx.stroke(Path { $0.move(to: CGPoint(x: c.x - v.0 * L, y: c.y - v.1 * L)); $0.addLine(to: CGPoint(x: c.x + v.0 * L, y: c.y + v.1 * L)) }, with: .color(Theme.on), lineWidth: 2.5)
            ctx.fill(Path(ellipseIn: CGRect(x: c.x + v.0 * L - 4, y: c.y + v.1 * L - 4, width: 8, height: 8)), with: .color(Theme.on))
            ctx.stroke(Path(r), with: .color(pal.dim))
        } else {
            let rail = sp.kind == "balcony"
            let thick = max(2.5, CGFloat(Geometry.T) * scale)
            for wall in ["n", "e", "s", "w"] {
                let line = Geometry.wallLine(sp, wall), c = line.edge + line.inward * Geometry.T / 2
                var pos = line.from
                func seg(_ a: Double, _ b: Double, _ color: Color, _ w: CGFloat, dash: [CGFloat] = []) {
                    guard b - a > 0.005 else { return }
                    let path = Path { p in
                        if line.axisX { p.move(to: CGPoint(x: X(a), y: Y(c))); p.addLine(to: CGPoint(x: X(b), y: Y(c))) }
                        else { p.move(to: CGPoint(x: X(c), y: Y(a))); p.addLine(to: CGPoint(x: X(c), y: Y(b))) }
                    }
                    ctx.stroke(path, with: .color(color), style: StrokeStyle(lineWidth: w, lineCap: .square, dash: dash))
                }
                let wallColor = rail ? pal.rail : pal.wall
                for cut in Geometry.cuts(f, sp, wall) {
                    seg(pos, cut.a, wallColor, rail ? 2 : thick, dash: rail ? [3, 3] : [])
                    if cut.kind == "window" { seg(cut.a, cut.b, Color(red: 0.49, green: 0.77, blue: 1), max(2, thick * 0.45)) }
                    else if cut.kind == "door" && !rail {
                        // door swing: a quarter circle into the room, hinged at the cut's start
                        let rr = CGFloat(cut.b - cut.a) * scale
                        let hinge = line.axisX ? CGPoint(x: X(cut.a), y: Y(c)) : CGPoint(x: X(c), y: Y(cut.a))
                        let dir = CGFloat(line.inward)
                        let start: Angle = line.axisX ? .degrees(0) : .degrees(90)
                        let end: Angle = line.axisX ? .degrees(dir > 0 ? 90 : -90) : .degrees(dir > 0 ? 0 : 180)
                        ctx.stroke(Path { p in p.move(to: hinge); p.addArc(center: hinge, radius: rr, startAngle: start, endAngle: end, clockwise: !(line.axisX == (dir > 0))) ; p.closeSubpath() },
                                   with: .color(pal.arc), style: StrokeStyle(lineWidth: 1, dash: [2, 3]))
                    }
                    pos = max(pos, cut.b)
                }
                seg(pos, line.to, wallColor, rail ? 2 : thick, dash: rail ? [3, 3] : [])
            }
        }
        if sp.id == selected { ctx.stroke(Path(roundedRect: r, cornerRadius: 2), with: .color(Theme.on), lineWidth: 2.5) }
        let fs = max(10, min(16, scale * 0.28)), pad = max(CGFloat(Geometry.T) * scale, 3) + 6
        if r.width > 50 && r.height > 28 {
            ctx.draw(Text(sp.name).font(.system(size: fs, weight: .bold)).foregroundColor(pal.text), at: CGPoint(x: r.minX + pad, y: r.minY + pad), anchor: .topLeading)
            if r.height > 48 {
                ctx.draw(Text(String(format: "%.1f × %.1f m", sp.w, sp.d)).font(.system(size: fs * 0.78)).foregroundColor(pal.dim),
                         at: CGPoint(x: r.minX + pad, y: r.minY + pad + fs * 1.25), anchor: .topLeading)
            }
        }
    }

    private func toolPoints(_ sp: Space) -> (plus: [(String, CGPoint)], handles: [(String, CGPoint)]) {
        let r = rect(sp), off: CGFloat = 26
        return ([("n", CGPoint(x: r.midX, y: r.minY - off)), ("e", CGPoint(x: r.maxX + off, y: r.midY)),
                 ("s", CGPoint(x: r.midX, y: r.maxY + off)), ("w", CGPoint(x: r.minX - off, y: r.midY))],
                [("e", CGPoint(x: r.maxX, y: r.minY + r.height * 0.25)), ("s", CGPoint(x: r.minX + r.width * 0.25, y: r.maxY)), ("se", CGPoint(x: r.maxX, y: r.maxY))])
    }

    private func drawTools(_ ctx: inout GraphicsContext, _ sp: Space) {
        let t = toolPoints(sp)
        for (_, p) in t.plus {
            ctx.fill(Path(ellipseIn: CGRect(x: p.x - 15, y: p.y - 15, width: 30, height: 30)), with: .color(Theme.on.opacity(0.95)))
            ctx.stroke(Path { $0.move(to: CGPoint(x: p.x - 6, y: p.y)); $0.addLine(to: CGPoint(x: p.x + 6, y: p.y)); $0.move(to: CGPoint(x: p.x, y: p.y - 6)); $0.addLine(to: CGPoint(x: p.x, y: p.y + 6)) },
                       with: .color(Accent.onAccent), lineWidth: 2.4)
        }
        for (_, p) in t.handles {
            let r = CGRect(x: p.x - 8, y: p.y - 8, width: 16, height: 16)
            ctx.fill(Path(roundedRect: r, cornerRadius: 5), with: .color(.white))
            ctx.stroke(Path(roundedRect: r, cornerRadius: 5), with: .color(.black.opacity(0.4)))
        }
    }

    // MARK: gestures

    private func hit(_ p: CGPoint) -> DragKind {
        guard let f = floor else { return .pan(tx0: tx, ty0: ty, moved: false) }
        if let sel = f.spaces.first(where: { $0.id == selected }) {
            let t = toolPoints(sel)
            if let w = t.plus.first(where: { hypot($0.1.x - p.x, $0.1.y - p.y) < 22 }) { return .add(wall: w.0) }
            if let h = t.handles.first(where: { hypot($0.1.x - p.x, $0.1.y - p.y) < 18 }) { return .resize(id: sel.id, handle: h.0, w0: sel.w, d0: sel.d) }
        }
        // topmost room under the finger (later rooms draw on top)
        if let sp = f.spaces.last(where: { rect($0).insetBy(dx: -4, dy: -4).contains(p) }) { return .move(id: sp.id, x0: sp.x, y0: sp.y, moved: false) }
        return .pan(tx0: tx, ty0: ty, moved: false)
    }

    private func dragChanged(_ v: DragGesture.Value) {
        if pinchBase != nil { return }
        if drag == nil {
            drag = hit(v.startLocation)
            if case .move = drag { store.snapshot() }
            if case .resize = drag { store.snapshot() }
        }
        let dx = v.translation.width, dy = v.translation.height
        switch drag {
        case .pan(let tx0, let ty0, _):
            tx = tx0 + dx; ty = ty0 + dy
            drag = .pan(tx0: tx0, ty0: ty0, moved: hypot(dx, dy) > 4)
        case .move(let id, let x0, let y0, let moved):
            guard moved || hypot(dx, dy) > 6 else { return }
            if !moved { selected = id }
            drag = .move(id: id, x0: x0, y0: y0, moved: true)
            guard let idx = store.spaceIndex(id) else { return }
            let (fi, si) = idx
            store.editLive { h in
                h.floors[fi].spaces[si].x = x0 + Double(dx / scale)
                h.floors[fi].spaces[si].y = y0 + Double(dy / scale)
                let m = Geometry.magnet(h.floors[fi], h.floors[fi].spaces[si])
                h.floors[fi].spaces[si].x = m.0; h.floors[fi].spaces[si].y = m.1
            }
        case .resize(let id, let handle, let w0, let d0):
            guard let idx = store.spaceIndex(id) else { return }
            let (fi, si) = idx
            store.editLive { h in
                if handle != "s" { h.floors[fi].spaces[si].w = max(0.6, min(40, (Geometry.snap(w0 + Double(dx / scale)) * 100).rounded() / 100)) }
                if handle != "e" { h.floors[fi].spaces[si].d = max(0.6, min(40, (Geometry.snap(d0 + Double(dy / scale)) * 100).rounded() / 100)) }
            }
        default: break
        }
    }

    private func dragEnded(_ v: DragGesture.Value) {
        defer { drag = nil }
        switch drag {
        case .add(let wall): if let s = selected { onAttach(s, wall) }
        case .move(let id, _, _, let moved):
            if moved { store.changed() } else { selected = id }
        case .resize: store.changed()
        case .pan(_, _, let moved): if !moved { selected = nil }
        case nil: break
        }
    }
}
