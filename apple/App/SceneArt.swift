import SwiftUI

/// Animated art for the Scenes tab: one small looping picture per scene, in the scene's own colours.
/// Same seven styles as web/js/sceneart.js (and roomlights/scenes.py ANIMS):
///   waves · flame · disco · sunset · float · breathe · twinkle
enum SceneArt {
    struct C { var r, g, b: Double }
    static let white = C(r: 255, g: 255, b: 255)

    static func c(_ x: RGB) -> C { C(r: Double(x.r), g: Double(x.g), b: Double(x.b)) }
    static func mix(_ a: C, _ b: C, _ f: Double) -> C { C(r: a.r + (b.r - a.r) * f, g: a.g + (b.g - a.g) * f, b: a.b + (b.b - a.b) * f) }
    static func col(_ x: C, _ a: Double = 1, _ k: Double = 1) -> Color {
        Color(.sRGB, red: min(1, x.r * k / 255), green: min(1, x.g * k / 255), blue: min(1, x.b * k / 255), opacity: a)
    }
    static func rnd(_ i: Int) -> Double { let x = sin(Double(i) * 12.9898) * 43758.5453; return x - floor(x) }

    static func vgrad(_ ctx: GraphicsContext, _ rect: CGRect, _ top: Color, _ bottom: Color) {
        ctx.fill(Path(rect), with: .linearGradient(Gradient(colors: [top, bottom]),
                                                   startPoint: CGPoint(x: rect.minX, y: rect.minY), endPoint: CGPoint(x: rect.minX, y: rect.maxY)))
    }
    static func glow(_ ctx: GraphicsContext, _ x: Double, _ y: Double, _ r: Double, _ c: C, _ a: Double) {
        guard r > 0 else { return }
        ctx.fill(Path(ellipseIn: CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2)),
                 with: .radialGradient(Gradient(colors: [col(c, a), col(c, 0)]), center: CGPoint(x: x, y: y), startRadius: 0, endRadius: r))
    }

    static func draw(_ ctx: GraphicsContext, _ size: CGSize, _ t: Double, _ style: String?, _ c1r: RGB, _ c2r: RGB?) {
        let w = Double(size.width), h = Double(size.height), c1 = c(c1r)
        let c2 = c2r.map(c) ?? mix(c1, white, 0.4)
        switch style {
        case "waves": waves(ctx, w, h, t, c1, c2)
        case "flame": flame(ctx, w, h, t, c1, c2)
        case "disco": disco(ctx, w, h, t, c1, c2)
        case "sunset": sunset(ctx, w, h, t, c1, c2)
        case "float": float(ctx, w, h, t, c1, c2)
        case "twinkle": twinkle(ctx, w, h, t, c1, c2)
        default: breathe(ctx, w, h, t, c1, c2)
        }
    }

    static func waves(_ ctx: GraphicsContext, _ w: Double, _ h: Double, _ t: Double, _ c1: C, _ c2: C) {
        vgrad(ctx, CGRect(x: 0, y: 0, width: w, height: h), col(c2, 1, 0.45), col(c1, 1, 0.22))
        for i in 0..<3 {
            let di = Double(i)
            let y0 = h * (0.42 + di * 0.17), A = h * (0.07 - di * 0.012), k = Double.pi * 2 / (w * (0.95 - di * 0.18))
            let ph = t * (0.9 + di * 0.45) * (i % 2 == 1 ? -1 : 1)
            var crest = Path()
            var x = 0.0
            crest.move(to: CGPoint(x: 0, y: y0 + A * sin(ph)))
            while x < w { x = min(w, x + 4); crest.addLine(to: CGPoint(x: x, y: y0 + A * sin(k * x + ph))) }
            var body = crest
            body.addLine(to: CGPoint(x: w, y: h)); body.addLine(to: CGPoint(x: 0, y: h)); body.closeSubpath()
            ctx.fill(body, with: .color(col(mix(c1, c2, 0.5 - di * 0.2), 0.45 + di * 0.2)))
            if i == 0 { ctx.stroke(crest, with: .color(col(mix(c2, white, 0.5), 0.55)), lineWidth: 1.5) }   // foam
        }
    }

    static func flame(_ ctx: GraphicsContext, _ w: Double, _ h: Double, _ t: Double, _ c1: C, _ c2: C) {
        vgrad(ctx, CGRect(x: 0, y: 0, width: w, height: h), Color(red: 14 / 255, green: 8 / 255, blue: 6 / 255), col(c1, 1, 0.28))
        for i in 0..<5 {
            let di = Double(i)
            let x = w * (0.18 + 0.16 * di) + sin(t * 1.7 + di * 2) * w * 0.02
            let hh = h * (0.42 + 0.14 * sin(t * 3.1 + di * 1.7) + 0.07 * sin(t * 7.3 + di))
            let cy = h - hh * 0.35, rx = w * 0.12, ry = hh * 0.85
            ctx.fill(Path(ellipseIn: CGRect(x: x - rx, y: cy - ry, width: rx * 2, height: ry * 2)),
                     with: .radialGradient(Gradient(stops: [.init(color: col(mix(c2, white, 0.35), 0.95), location: 0),
                                                            .init(color: col(c1, 0.7), location: 0.45),
                                                            .init(color: col(c1, 0), location: 1)]),
                                           center: CGPoint(x: x, y: h - hh * 0.25), startRadius: 0, endRadius: ry))
        }
        for i in 0..<7 {   // embers drifting up
            let p = (t * (0.22 + rnd(i) * 0.15) + rnd(i + 9)).truncatingRemainder(dividingBy: 1)
            let x = w * (0.12 + 0.76 * rnd(i + 3)) + sin(t * 2 + Double(i)) * 6, y = h - p * h
            ctx.fill(Path(ellipseIn: CGRect(x: x - 1.6, y: y - 1.6, width: 3.2, height: 3.2)), with: .color(col(c2, 0.9 * (1 - p))))
        }
    }

    static func disco(_ ctx0: GraphicsContext, _ w: Double, _ h: Double, _ t: Double, _ c1: C, _ c2: C) {
        ctx0.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .color(Color(red: 10 / 255, green: 8 / 255, blue: 16 / 255)))
        var ctx = ctx0; ctx.blendMode = .plusLighter
        let cols = [c1, c2, mix(c1, c2, 0.5)]
        for i in 0..<5 {   // sweeping beams from the top
            let di = Double(i)
            let a = Double.pi / 2 + sin(t * 0.9 + di * 1.3) * 0.75, len = h * 1.6, spread = 0.11
            let o = CGPoint(x: w * (0.2 + 0.15 * di), y: -h * 0.08)
            var p = Path(); p.move(to: o)
            p.addLine(to: CGPoint(x: o.x + cos(a - spread) * len, y: o.y + sin(a - spread) * len))
            p.addLine(to: CGPoint(x: o.x + cos(a + spread) * len, y: o.y + sin(a + spread) * len)); p.closeSubpath()
            ctx.fill(p, with: .linearGradient(Gradient(colors: [col(cols[i % 3], 0.6), col(cols[i % 3], 0)]),
                                              startPoint: o, endPoint: CGPoint(x: o.x + cos(a) * len, y: o.y + sin(a) * len)))
        }
        for i in 0..<16 {  // sparkles
            let a = max(0, sin(t * 4 + Double(i) * 2.3))
            glow(ctx, rnd(i) * w, rnd(i + 40) * h, 5 + a * 4, cols[i % 3], a * 0.9)
        }
    }

    static func sunset(_ ctx: GraphicsContext, _ w: Double, _ h: Double, _ t: Double, _ c1: C, _ c2: C) {
        let hz = h * 0.66
        vgrad(ctx, CGRect(x: 0, y: 0, width: w, height: hz), col(c2, 1, 0.55), col(mix(c1, white, 0.15)))
        let sy = hz + sin(t * 0.35) * h * 0.16 - h * 0.04
        glow(ctx, w * 0.5, sy, h * 0.55, mix(c1, white, 0.3), 0.55)
        let r = h * 0.17
        ctx.fill(Path(ellipseIn: CGRect(x: w * 0.5 - r, y: sy - r, width: r * 2, height: r * 2)), with: .color(col(mix(c1, white, 0.45))))
        vgrad(ctx, CGRect(x: 0, y: hz, width: w, height: h - hz), col(c1, 1, 0.35), col(c2, 1, 0.2))
        for i in 0..<6 {   // shimmer on the water
            let di = Double(i)
            let y = hz + 5 + di * (h - hz) / 6, half = w * (0.06 + 0.1 * (1 - di / 6)) * (0.6 + 0.4 * sin(t * 2 + di * 1.4))
            ctx.fill(Path(CGRect(x: w * 0.5 - half, y: y, width: half * 2, height: 2)), with: .color(col(mix(c1, white, 0.4), 0.55 - di * 0.07)))
        }
    }

    static func float(_ ctx: GraphicsContext, _ w: Double, _ h: Double, _ t: Double, _ c1: C, _ c2: C) {
        vgrad(ctx, CGRect(x: 0, y: 0, width: w, height: h), col(c1, 1, 0.32), col(c2, 1, 0.2))
        for i in 0..<14 {  // soft shapes drifting up and swaying
            let di = Double(i)
            let sp = 0.07 + rnd(i + 5) * 0.09, p = (t * sp + rnd(i)).truncatingRemainder(dividingBy: 1)
            let x = rnd(i + 20) * w + sin(t * 1.3 + di) * w * 0.05, y = h * 1.1 - p * h * 1.25
            let r = (4 + rnd(i + 30) * 8) * (w / 170)
            var c = ctx
            c.translateBy(x: x, y: y); c.rotate(by: .radians(sin(t + di) * 0.8))
            c.fill(Path(ellipseIn: CGRect(x: -r, y: -r * 0.55, width: r * 2, height: r * 1.1)),
                   with: .color(col(i % 2 == 1 ? c1 : mix(c2, white, 0.2), 0.8)))
        }
    }

    static func breathe(_ ctx: GraphicsContext, _ w: Double, _ h: Double, _ t: Double, _ c1: C, _ c2: C) {
        ctx.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .color(col(c1, 1, 0.2)))
        glow(ctx, w * (0.35 + 0.15 * sin(t * 0.5)), h * (0.45 + 0.15 * cos(t * 0.4)), w * (0.6 + 0.08 * sin(t * 0.8)), c1, 0.9)
        glow(ctx, w * (0.68 + 0.14 * cos(t * 0.45)), h * (0.6 + 0.12 * sin(t * 0.6)), w * 0.52, c2, 0.8)
    }

    static func twinkle(_ ctx: GraphicsContext, _ w: Double, _ h: Double, _ t: Double, _ c1: C, _ c2: C) {
        vgrad(ctx, CGRect(x: 0, y: 0, width: w, height: h), Color(red: 6 / 255, green: 6 / 255, blue: 14 / 255), col(c1, 1, 0.22))
        let cols = [c1, c2, mix(white, c2, 0.2)]
        for i in 0..<22 {
            let a = 0.2 + 0.8 * max(0, sin(t * (1.5 + rnd(i + 3) * 2) + Double(i) * 1.9))
            let x = rnd(i) * w, y = rnd(i + 50) * h * 0.92, c = cols[i % 3], s = 1.2 + rnd(i + 70) * 2.2
            glow(ctx, x, y, s * 4, c, a * 0.6)
            ctx.fill(Path(ellipseIn: CGRect(x: x - s, y: y - s, width: s * 2, height: s * 2)), with: .color(col(c, a)))
        }
    }
}

/// The Scenes tab (web: renderScenes in js/app.js): pick what to light, tap a card to run its scene.
struct ScenesView: View {
    @Environment(Store.self) private var store
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var targetKey = "all:"
    private let cols = [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)]

    private var targets: [Target] {
        var out = [Target(kind: .all, id: nil, title: "All lights")]
        out += store.groups.map { Target(kind: .group, id: $0.id, title: $0.name) }
        for f in store.sortedFloors {
            for s in f.spaces {
                let t = Target(kind: .space, id: s.id, title: s.name)
                if !store.bulbs(for: t).isEmpty { out.append(t) }
            }
        }
        if store.bulbs.count > 1 { out += store.bulbs.filter(\.canEffects).map { Target(kind: .bulb, id: $0.id, title: $0.name) } }
        return out
    }

    var body: some View {
        let ts = targets
        let target = ts.first { $0.key == targetKey } ?? ts[0]
        let s = Summary(store.bulbs(for: target))
        let playing = s.on ? s.lead.effect : nil
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    Text("Moods that run on the bulb itself").font(.subheadline).foregroundStyle(Theme.text2).padding(.horizontal, 4)
                    if ts.count > 1 {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(ts, id: \.key) { t in
                                    let on = t.key == target.key
                                    Button { targetKey = t.key } label: {
                                        Text(t.title).font(.subheadline.weight(.semibold))
                                            .padding(.horizontal, 14).padding(.vertical, 8)
                                            .foregroundStyle(on ? Color.black : Color.primary)
                                            .background(on ? Theme.tileOn : Theme.fill, in: Capsule())
                                    }.buttonStyle(.plain)
                                }
                            }.padding(.horizontal, 2)
                        }
                    }
                    if store.scenes.isEmpty {
                        ContentUnavailableView("No scenes", systemImage: "sparkles", description: Text("Scenes appear once Frame has a WiZ bulb."))
                            .padding(.top, 60)
                    }
                    LazyVGrid(columns: cols, spacing: 12) {
                        ForEach(Array(store.scenes.enumerated()), id: \.element.id) { i, sc in
                            card(sc, index: i, on: playing == sc.name) {
                                store.send(target, ["state": "ON", "effect": sc.name])
                            }
                        }
                    }
                    if !store.scenes.isEmpty {
                        Label("Say \u{201C}Hey Siri, Ocean in Lights\u{201D} to run a scene by voice.", systemImage: "mic.fill")
                            .font(.footnote).foregroundStyle(Theme.text2).padding(.top, 6).padding(.horizontal, 4)
                    }
                }
                .padding(.horizontal, 18).padding(.bottom, 30)
            }
            .navigationTitle("Scenes")
            .onAppear { if !ts.contains(where: { $0.key == targetKey }) { targetKey = "all:" } }
        }
    }

    private func card(_ sc: SceneInfo, index: Int, on: Bool, tap: @escaping () -> Void) -> some View {
        Button(action: tap) {
            TimelineView(.animation(minimumInterval: 1 / 30, paused: reduceMotion)) { tl in
                Canvas { ctx, size in
                    let t = reduceMotion ? 3 : tl.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 10_000) + Double(index) * 0.37
                    SceneArt.draw(ctx, size, t, sc.anim, sc.color, sc.accent)
                }
            }
            .overlay(LinearGradient(colors: [.clear, .black.opacity(0.55)], startPoint: UnitPoint(x: 0.5, y: 0.45), endPoint: .bottom))
            .overlay(alignment: .bottomLeading) {
                Text(sc.name).font(.headline.weight(.bold)).foregroundStyle(.white).shadow(color: .black.opacity(0.45), radius: 4)
                    .lineLimit(1).padding(.horizontal, 14).padding(.bottom, 11)
            }
            .overlay(alignment: .topTrailing) {
                if on {
                    Label("Playing", systemImage: "music.note").font(.caption2.weight(.bold)).foregroundStyle(.black)
                        .padding(.horizontal, 8).padding(.vertical, 4).background(.white.opacity(0.9), in: Capsule()).padding(10)
                }
            }
            .frame(height: 118)
            .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(.white, lineWidth: on ? 2.5 : 0))
            .shadow(color: .black.opacity(0.12), radius: 8, y: 3)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(sc.name)
        .accessibilityAddTraits(on ? .isSelected : [])
        .sensoryFeedback(.selection, trigger: on)
    }
}
