import SwiftUI

/// The look shared with the web app (web/css/app.css) and Android (ui/Theme.kt), after Paisa Pulse's rules:
/// light and dark follow the system (Settings can force one), content on solid surfaces, Liquid Glass only for
/// floating controls, and one accent colour (Settings › Accent).
enum Theme {
    static var bg: Color { Color(.systemGroupedBackground) }
    static var surface: Color { Color(.secondarySystemGroupedBackground) }
    static var on: Color { Accent.color }
    static var text2: Color { Color(.secondaryLabel) }
    static var text3: Color { Color(.tertiaryLabel) }
    /// Fills for chips, pills and sliders (grey on light, lighter grey on dark), like iOS system fills.
    static var fill: Color { Color(.tertiarySystemFill) }
    /// Apple Home tiles: off is a soft grey (light) or a dark card (dark); on is near-white with dark text.
    static let tileOff = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.11, green: 0.11, blue: 0.118, alpha: 1) : UIColor(red: 120 / 255, green: 120 / 255, blue: 128 / 255, alpha: 0.12) })
    static let tileOn = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(red: 0.96, green: 0.96, blue: 0.97, alpha: 1) : .white })
}

/// Accent colour presets (same as web/js/theme.js), plus a custom one from the colour picker.
enum Accent {
    static let presets: [(key: String, name: String, hex: String)] = [
        ("yellow", "Yellow", "#FFD60A"), ("orange", "Orange", "#FF9F0A"), ("pink", "Pink", "#FF375F"), ("purple", "Purple", "#BF5AF2"),
        ("indigo", "Indigo", "#7D7AFF"), ("blue", "Blue", "#0A84FF"), ("teal", "Teal", "#40C8E0"), ("green", "Green", "#30D158"),
    ]
    static var key: String { UserDefaults.standard.string(forKey: "lights.accent") ?? "yellow" }
    static var customHex: String { UserDefaults.standard.string(forKey: "lights.accentCustom") ?? "#FF9F0A" }
    static var hex: String { key == "custom" ? customHex : (presets.first { $0.key == key } ?? presets[0]).hex }
    static var color: Color { Color(hex: hex) }
    static var name: String { key == "custom" ? "Custom" : (presets.first { $0.key == key } ?? presets[0]).name }
    /// Dark text on bright accents (yellow), white on deep ones.
    static var onAccent: Color { luminance(hex) > 0.4 ? Color(red: 0.07, green: 0.07, blue: 0.07) : .white }
    static func luminance(_ hex: String) -> Double {
        let c = rgb(hex)
        func f(_ v: Double) -> Double { v <= 0.03928 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
        return 0.2126 * f(c.0) + 0.7152 * f(c.1) + 0.0722 * f(c.2)
    }
    static func rgb(_ hex: String) -> (Double, Double, Double) {
        var v: UInt64 = 0
        Scanner(string: hex.replacingOccurrences(of: "#", with: "")).scanHexInt64(&v)
        return (Double((v >> 16) & 0xFF) / 255, Double((v >> 8) & 0xFF) / 255, Double(v & 0xFF) / 255)
    }
    static func hexString(_ c: Color) -> String {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(c).getRed(&r, green: &g, blue: &b, alpha: &a)
        return String(format: "#%02X%02X%02X", Int(max(0, min(1, r)) * 255), Int(max(0, min(1, g)) * 255), Int(max(0, min(1, b)) * 255))
    }
}

extension Color {
    init(rgb: RGB) { self.init(red: Double(rgb.r) / 255, green: Double(rgb.g) / 255, blue: Double(rgb.b) / 255) }
    init(hex: String) { let c = Accent.rgb(hex); self.init(red: c.0, green: c.1, blue: c.2) }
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
            if prominent { self.buttonStyle(.glassProminent).foregroundStyle(Accent.onAccent) } else { self.buttonStyle(.glass) }
        } else {
            if prominent { self.buttonStyle(.borderedProminent).foregroundStyle(Accent.onAccent) } else { self.buttonStyle(.bordered) }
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
            .foregroundStyle(on ? Color.black.opacity(0.78) : Theme.text2)
            .frame(width: size, height: size)
            .background(Circle().fill(on ? color : Theme.fill))
            .shadow(color: on ? color.opacity(0.8) : .clear, radius: 10)
    }
}

/// An Apple Home style tile: tap to switch on/off, press and hold to open the colour/brightness/scenes controls.
struct LightTile: View {
    var title: String
    var symbol: String
    var bulbs: [Bulb]
    var status: String? = nil
    /// Over the 3D house the tiles float, so they get glass; everywhere else they're solid.
    var floating = false
    var onToggle: () -> Void
    var onOpen: () -> Void
    var body: some View {
        let s = Summary(bulbs)
        let c = Color(rgb: LightColor.of(s.lead))
        HStack(spacing: 12) {
            GlowIcon(symbol: symbol, on: s.on, color: c)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                Text(status ?? s.status).font(.system(size: 13)).foregroundStyle(s.on ? Color.black.opacity(0.55) : Theme.text2)
            }
            Spacer(minLength: 0)
            if bulbs.contains(where: { !$0.connected }) { Circle().fill(.red).frame(width: 7, height: 7) }
        }
        .foregroundStyle(s.on ? Color.black : Color.primary)
        .padding(14)
        .frame(minHeight: 74)
        .modifier(TileSurface(on: s.on, floating: floating))
        .contentShape(RoundedRectangle(cornerRadius: 22))
        .onTapGesture(perform: onToggle)
        .onLongPressGesture(minimumDuration: 0.4, perform: onOpen)
        .accessibilityLabel(s.on ? "Turn \(title) off" : "Turn \(title) on")
        .accessibilityHint("Press and hold to open controls")
        .sensoryFeedback(.selection, trigger: s.on)
    }
}

struct TileSurface: ViewModifier {
    var on: Bool
    var floating: Bool
    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: 22, style: .continuous)
        if on {
            content.background(Theme.tileOn, in: shape).shadow(color: .black.opacity(0.12), radius: 14, y: 6)
        } else if floating {
            content.glass(22)
        } else {
            content.background(Theme.tileOff, in: shape)
        }
    }
}

/// Lights that are on tint the background, softly (the web app's .ambient).
struct AmbientBackground: View {
    var colors: [Color]
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        ZStack {
            Theme.bg
            let spots: [UnitPoint] = [.init(x: 0.2, y: 0.1), .init(x: 0.85, y: 0.25), .init(x: 0.3, y: 0.85), .init(x: 0.8, y: 0.8)]
            ForEach(Array(colors.prefix(4).enumerated()), id: \.offset) { i, c in
                RadialGradient(colors: [c.opacity(scheme == .dark ? 0.35 : 0.16), .clear], center: spots[i], startRadius: 0, endRadius: 320)
            }
            if colors.isEmpty {
                RadialGradient(colors: [Theme.on.opacity(0.1), .clear], center: .top, startRadius: 0, endRadius: 400)
            }
        }
        .ignoresSafeArea()
        .animation(.easeInOut(duration: 1.2), value: colors)
    }
}
