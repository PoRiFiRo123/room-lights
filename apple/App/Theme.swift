import SwiftUI

/// The look shared with the web app (web/css/app.css) and Android (ui/Theme.kt): dark, Liquid Glass, Apple Home yellow.
enum Theme {
    static let bg = Color(red: 0.02, green: 0.024, blue: 0.031)
    static let on = Color(red: 1, green: 0.84, blue: 0.04)
    static let text2 = Color(white: 0.92).opacity(0.62)
    static let text3 = Color(white: 0.92).opacity(0.32)
    static let tile = Color.white.opacity(0.075)
}

extension Color {
    init(rgb: RGB) { self.init(red: Double(rgb.r) / 255, green: Double(rgb.g) / 255, blue: Double(rgb.b) / 255) }
}

enum LightColor {
    static func hsv(_ h: Double, _ s: Double = 1, _ v: Double = 1) -> RGB {
        func f(_ n: Double) -> Int {
            let k = (n + h / 60).truncatingRemainder(dividingBy: 6)
            return Int((255 * (v - v * s * max(0, min(k, 4 - k, 1)))).rounded())
        }
        return RGB(r: f(5), g: f(3), b: f(1))
    }
    static func toHS(_ c: RGB) -> (h: Double, s: Double) {
        let r = Double(c.r) / 255, g = Double(c.g) / 255, b = Double(c.b) / 255
        let mx = max(r, g, b), mn = min(r, g, b), d = mx - mn
        var h = 0.0
        if d > 0 { h = mx == r ? ((g - b) / d).truncatingRemainder(dividingBy: 6) : mx == g ? (b - r) / d + 2 : (r - g) / d + 4 }
        return (((h * 60) + 360).truncatingRemainder(dividingBy: 360), mx > 0 ? d / mx : 0)
    }
    static func kelvin(_ k: Int) -> RGB {
        let t = Double(k) / 100
        var r: Double, g: Double, b: Double
        if t <= 66 { r = 255; g = 99.47 * log(t) - 161.12; b = t <= 19 ? 0 : 138.52 * log(t - 10) - 305.04 }
        else { r = 329.7 * pow(t - 60, -0.1332); g = 288.12 * pow(t - 60, -0.0755); b = 255 }
        func c(_ x: Double) -> Int { Int(max(0, min(255, x.rounded()))) }
        return RGB(r: c(r), g: c(g), b: c(b))
    }
    /// The colour a light shows (glows, 3D, plan).
    static func of(_ s: LightState) -> RGB {
        if s.effect == "music" { return hsv((Date().timeIntervalSince1970 * 33).truncatingRemainder(dividingBy: 360), 0.8, 1) }
        if s.colorMode == "rgb", let c = s.color { return c }
        return kelvin(s.colorTemp ?? 4000)
    }
}

// MARK: - Liquid Glass (iOS 26) with a material fallback on iOS 18

extension View {
    @ViewBuilder
    func glass(_ radius: CGFloat = 26, tint: Color? = nil, interactive: Bool = false) -> some View {
        if #available(iOS 26.0, *) {
            let g: Glass = tint.map { Glass.regular.tint($0) } ?? .regular
            self.glassEffect(interactive ? g.interactive() : g, in: .rect(cornerRadius: radius))
        } else {
            self.background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: radius, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: radius, style: .continuous).strokeBorder(.white.opacity(0.14)))
        }
    }

    @ViewBuilder
    func glassCapsule(tint: Color? = nil) -> some View {
        if #available(iOS 26.0, *) {
            let g: Glass = tint.map { Glass.regular.tint($0).interactive() } ?? Glass.regular.interactive()
            self.glassEffect(g, in: .capsule)
        } else {
            self.background(.ultraThinMaterial, in: Capsule()).overlay(Capsule().strokeBorder(.white.opacity(0.14)))
        }
    }

    @ViewBuilder
    func glassButton(prominent: Bool = false) -> some View {
        if #available(iOS 26.0, *) {
            if prominent { self.buttonStyle(.glassProminent) } else { self.buttonStyle(.glass) }
        } else {
            if prominent { self.buttonStyle(.borderedProminent) } else { self.buttonStyle(.bordered) }
        }
    }
}

/// A round icon that glows in the light's colour when it's on (Apple Home tiles).
struct GlowIcon: View {
    var symbol: String
    var on: Bool
    var color: Color
    var size: CGFloat = 38
    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: size * 0.45, weight: .semibold))
            .foregroundStyle(on ? Color.black.opacity(0.8) : Theme.text2)
            .frame(width: size, height: size)
            .background(Circle().fill(on ? color : Color.white.opacity(0.12)))
            .shadow(color: on ? color.opacity(0.8) : .clear, radius: 10)
    }
}

/// An Apple Home style tile: tap the icon to switch, tap the rest to open the controls.
struct LightTile: View {
    var title: String
    var symbol: String
    var bulbs: [Bulb]
    var status: String? = nil
    var onToggle: () -> Void
    var onOpen: () -> Void
    var body: some View {
        let s = Summary(bulbs)
        let c = Color(rgb: LightColor.of(s.lead))
        HStack(spacing: 12) {
            Button(action: onToggle) { GlowIcon(symbol: symbol, on: s.on, color: c) }.buttonStyle(.plain)
                .accessibilityLabel(s.on ? "Turn \(title) off" : "Turn \(title) on")
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                Text(status ?? s.status).font(.system(size: 13)).foregroundStyle(s.on ? Color.black.opacity(0.55) : Theme.text2)
            }
            Spacer(minLength: 0)
            if bulbs.contains(where: { !$0.connected }) { Circle().fill(.red).frame(width: 7, height: 7) }
        }
        .foregroundStyle(s.on ? Color.black : Color.white)
        .padding(14)
        .frame(minHeight: 70)
        .background {
            if s.on { RoundedRectangle(cornerRadius: 20, style: .continuous).fill(.white.opacity(0.9)) }
        }
        .glass(20)
        .contentShape(RoundedRectangle(cornerRadius: 20))
        .onTapGesture(perform: onOpen)
        .sensoryFeedback(.selection, trigger: s.on)
    }
}

/// Lights that are on tint the background, softly (the web app's .ambient).
struct AmbientBackground: View {
    var colors: [Color]
    var body: some View {
        ZStack {
            Theme.bg
            let spots: [UnitPoint] = [.init(x: 0.2, y: 0.1), .init(x: 0.85, y: 0.25), .init(x: 0.3, y: 0.85), .init(x: 0.8, y: 0.8)]
            ForEach(Array(colors.prefix(4).enumerated()), id: \.offset) { i, c in
                RadialGradient(colors: [c.opacity(0.35), .clear], center: spots[i], startRadius: 0, endRadius: 320)
            }
            if colors.isEmpty {
                RadialGradient(colors: [Color(red: 0.24, green: 0.31, blue: 0.47).opacity(0.25), .clear], center: .top, startRadius: 0, endRadius: 400)
            }
        }
        .ignoresSafeArea()
        .animation(.easeInOut(duration: 1.2), value: colors)
    }
}
