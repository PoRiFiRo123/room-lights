import SwiftUI

/// The light controls for one bulb, a group, a room, a floor or the whole house (web: js/controls.js).
struct ControlSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let target: Target
    @State private var mode: String?
    @State private var liveBri: Double?
    @State private var liveHue: (h: Double, s: Double)?
    @State private var liveK: Double?
    @State private var lastSend = Date.distantPast
    @State private var editingBulb: Bulb?
    @State private var editingGroup: LightGroup?
    @State private var blinkNote: String?
    @State private var scenePulse = false

    private let swatches: [RGB] = [RGB(r: 255, g: 69, b: 58), RGB(r: 255, g: 159, b: 10), RGB(r: 255, g: 214, b: 10), RGB(r: 48, g: 209, b: 88),
                                   RGB(r: 100, g: 210, b: 255), RGB(r: 10, g: 132, b: 255), RGB(r: 191, g: 90, b: 242), RGB(r: 255, g: 55, b: 95)]

    var body: some View {
        let bulbs = store.bulbs(for: target)
        let s = Summary(bulbs)
        let fx = bulbs.contains { $0.canEffects }   // Google bulbs: no scenes or music
        let tab0 = mode ?? s.mode
        let tab = fx || tab0 == "colour" || tab0 == "white" ? tab0 : "colour"
        let glow = Color(rgb: liveHue.map { LightColor.hsv($0.h, $0.s) } ?? LightColor.of(s.lead))
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                HStack(spacing: 12) {
                    GlowIcon(symbol: target.icon, on: s.on, color: glow, size: 44)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(target.title).font(.title2.bold()).lineLimit(1)
                        Text(meta(bulbs, s)).font(.subheadline).foregroundStyle(Theme.text2)
                    }
                    Spacer()
                    Toggle("Power", isOn: Binding(get: { s.on }, set: { store.send(target, ["state": $0 ? "ON" : "OFF"]) }))
                        .labelsHidden().tint(.green)
                }
                HStack(alignment: .top, spacing: 18) {
                    brightness(s, glow: glow)
                    VStack(spacing: 14) {
                        if !fx {
                            Text("Through Google Home: colours snap to the nearest named colour, and each change takes a second or two.")
                                .font(.footnote).foregroundStyle(Theme.text2)
                        }
                        Picker("Mode", selection: Binding(get: { tab }, set: { mode = $0 })) {
                            Text("Colour").tag("colour"); Text("White").tag("white")
                            if fx { Text("Scenes").tag("scenes"); Text("Music").tag("music") }
                        }.pickerStyle(.segmented)
                        switch tab {
                        case "colour": colourPane(s)
                        case "white": whitePane(s)
                        case "scenes": scenesPane(s)
                        default: musicPane(s)
                        }
                    }
                }
                if target.kind != .bulb && bulbs.count > 1 { members(bulbs) }
                actions(bulbs)
                if let blinkNote { Text(blinkNote).font(.footnote).foregroundStyle(Theme.text2) }
            }
            .padding(.horizontal, 20).padding(.top, 24).padding(.bottom, 20)
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationCornerRadius(38)
        .sheet(item: $editingBulb) { BulbEditor(bulb: $0, onRemoved: { dismiss() }) }
        .sheet(item: $editingGroup) { GroupEditor(group: $0) }
        .onChange(of: bulbs.isEmpty) { _, empty in if empty && target.kind == .bulb { dismiss() } }
    }

    private func meta(_ bulbs: [Bulb], _ s: Summary) -> String {
        if target.kind == .bulb, let b = bulbs.first { return b.room + (b.connected ? "" : " · not reachable") }
        return "\(s.onCount) of \(s.count) on" + (target.meta.map { " · \($0)" } ?? "")
    }

    /// Sends at most every 110 ms while a finger moves; the last value always goes.
    private func throttled(_ cmd: [String: Any], final: Bool = false) {
        store.hold()
        if final || Date().timeIntervalSince(lastSend) > 0.11 { lastSend = Date(); store.send(target, cmd) }
    }

    // MARK: brightness pill

    private func brightness(_ s: Summary, glow: Color) -> some View {
        let pct = liveBri ?? (s.on ? Double(s.percent) : 0)
        return GeometryReader { geo in
            ZStack(alignment: .bottom) {
                RoundedRectangle(cornerRadius: 32, style: .continuous).fill(Theme.fill)
                Rectangle().fill(glow).frame(height: geo.size.height * pct / 100).shadow(color: glow.opacity(0.6), radius: 20)
                VStack {
                    Text(s.on || liveBri != nil ? "\(Int(pct))%" : "Off").font(.headline).blendMode(.difference).foregroundStyle(.white)
                    Spacer()
                    Image(systemName: "lightbulb.fill").foregroundStyle(.black.opacity(0.55)).padding(.bottom, 14)
                }.padding(.top, 14)
            }
            .clipShape(RoundedRectangle(cornerRadius: 30, style: .continuous))
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0).onChanged { v in
                let p = max(1, min(100, (1 - v.location.y / geo.size.height) * 100)).rounded()
                liveBri = p
                throttled(["state": "ON", "brightness": Int((p * 2.55).rounded())])
            }.onEnded { v in
                let p = max(1, min(100, (1 - v.location.y / geo.size.height) * 100)).rounded()
                throttled(["state": "ON", "brightness": Int((p * 2.55).rounded())], final: true)
                DispatchQueue.main.asyncAfter(deadline: .now() + 1) { liveBri = nil }
            })
            .accessibilityElement()
            .accessibilityLabel("Brightness")
            .accessibilityValue("\(Int(pct)) percent")
            .accessibilityAdjustableAction { dir in
                let p = max(1, min(100, Double(s.percent) + (dir == .increment ? 10 : -10)))
                store.send(target, ["state": "ON", "brightness": Int((p * 2.55).rounded())])
            }
        }
        .frame(width: 104, height: 300)
    }

    // MARK: colour

    private func colourPane(_ s: Summary) -> some View {
        var hs: (h: Double, s: Double) = (h: 30, s: 0.7)
        if let l = liveHue { hs = l } else if s.lead.colorMode == "rgb", let c = s.lead.color { hs = LightColor.toHS(c) }
        return VStack(spacing: 14) {
            GeometryReader { geo in
                let r = min(geo.size.width, geo.size.height) / 2
                let a = -hs.h * .pi / 180
                ZStack {
                    Circle().fill(AngularGradient(colors: [.red, Color(red: 1, green: 0, blue: 1), .blue, .cyan, .green, .yellow, .red], center: .center))
                    Circle().fill(RadialGradient(colors: [.white, .white.opacity(0)], center: .center, startRadius: 0, endRadius: r * 0.95))
                    Circle().fill(Color(rgb: LightColor.hsv(hs.h, hs.s))).frame(width: 30, height: 30)
                        .overlay(Circle().strokeBorder(.white, lineWidth: 3)).shadow(radius: 4)
                        .position(x: r + cos(a) * hs.s * r, y: r + sin(a) * hs.s * r)
                }
                .frame(width: r * 2, height: r * 2)
                .contentShape(Circle())
                .gesture(DragGesture(minimumDistance: 0).onChanged { v in
                    let dx = v.location.x - r, dy = v.location.y - r
                    let sat = Double(min(1, hypot(dx, dy) / r))
                    let h = (-Double(atan2(dy, dx)) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360)
                    liveHue = (h: h, s: sat)
                    throttled(["state": "ON", "color": LightColor.hsv(h, sat).dict])
                }.onEnded { _ in
                    if let l = liveHue { throttled(["state": "ON", "color": LightColor.hsv(l.h, l.s).dict], final: true) }
                    DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { liveHue = nil }
                })
            }
            .aspectRatio(1, contentMode: .fit)
            .frame(maxWidth: 230)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 4), spacing: 10) {
                ForEach(swatches, id: \.self) { c in
                    Button { store.send(target, ["state": "ON", "color": c.dict]) } label: {
                        Circle().fill(Color(rgb: c)).frame(width: 34, height: 34).overlay(Circle().strokeBorder(.black.opacity(0.08)))
                    }.buttonStyle(.plain).accessibilityLabel("Colour")
                }
            }
        }
    }

    // MARK: white

    private func whitePane(_ s: Summary) -> some View {
        let k = liveK ?? Double(s.lead.colorMode == "color_temp" ? (s.lead.colorTemp ?? 4000) : 4000)
        return VStack(spacing: 14) {
            GeometryReader { geo in
                let f = (k - 2700) / 3800
                ZStack(alignment: .leading) {
                    Capsule().fill(LinearGradient(colors: [Color(red: 1, green: 0.62, blue: 0.29), Color(red: 1, green: 0.85, blue: 0.66),
                                                           Color(red: 1, green: 0.96, blue: 0.92), Color(red: 0.87, green: 0.91, blue: 1)],
                                                  startPoint: .leading, endPoint: .trailing))
                    Circle().fill(Color(rgb: LightColor.kelvin(Int(k)))).frame(width: 30, height: 30)
                        .overlay(Circle().strokeBorder(.white, lineWidth: 3)).shadow(radius: 4)
                        .offset(x: max(0, min(geo.size.width - 30, f * geo.size.width - 15)))
                }
                .contentShape(Capsule())
                .gesture(DragGesture(minimumDistance: 0).onChanged { v in
                    let f = max(0, min(1, v.location.x / geo.size.width))
                    let kk = ((2700 + f * 3800) / 50).rounded() * 50
                    liveK = kk
                    throttled(["state": "ON", "color_temp": Int(kk)])
                }.onEnded { _ in
                    if let kk = liveK { throttled(["state": "ON", "color_temp": Int(kk)], final: true) }
                    DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { liveK = nil }
                })
            }
            .frame(height: 54)
            Text("\(Int(k))K").font(.footnote.monospacedDigit()).foregroundStyle(Theme.text2)
            HStack(spacing: 8) {
                ForEach([("Warm", 2700), ("Neutral", 4000), ("Daylight", 6000)], id: \.1) { name, kk in
                    Button { store.send(target, ["state": "ON", "color_temp": kk]) } label: {
                        VStack(spacing: 2) { Text(name).font(.footnote.bold()); Text("\(kk)K").font(.caption2).foregroundStyle(Theme.text2) }
                            .frame(maxWidth: .infinity).padding(.vertical, 10)
                            .background(Theme.fill, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    }.buttonStyle(.plain)
                }
            }
        }
    }

    // MARK: scenes

    private func scenesPane(_ s: Summary) -> some View {
        let active = s.on ? s.lead.effect : ""
        return VStack(spacing: 12) {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 2), spacing: 8) {
                ForEach(store.scenes) { sc in
                    let on = active == sc.name
                    Button { store.send(target, ["state": "ON", "effect": sc.name]) } label: {
                        HStack(spacing: 9) {
                            Circle().fill(Color(rgb: sc.color)).frame(width: 16, height: 16)
                                .shadow(color: Color(rgb: sc.color).opacity(on ? 0.95 : 0.6), radius: on && scenePulse ? 12 : 5)
                                .animation(on ? .easeInOut(duration: 1.1).repeatForever(autoreverses: true) : .default, value: scenePulse)
                            Text(sc.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, 12).frame(height: 46)
                        .foregroundStyle(on ? Color.black : Color.primary)
                        .background(on ? Theme.tileOn : Theme.fill, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .shadow(color: .black.opacity(on ? 0.08 : 0), radius: 6, y: 2)
                    }.buttonStyle(.plain)
                }
            }
            Text("Dynamic scenes run on the bulb. Brightness still works.")
                .font(.footnote).foregroundStyle(Theme.text2).multilineTextAlignment(.center)
        }
        .onAppear { scenePulse = true }
    }

    // MARK: music

    private func musicPane(_ s: Summary) -> some View {
        let live = s.on && s.lead.effect == "music"
        return VStack(spacing: 18) {
            TimelineView(.animation(paused: !live)) { tl in
                let t = tl.date.timeIntervalSinceReferenceDate
                HStack(alignment: .bottom, spacing: 6) {
                    ForEach(0..<6, id: \.self) { i in
                        Capsule().fill(LinearGradient(colors: [.pink, .orange, .yellow], startPoint: .top, endPoint: .bottom))
                            .frame(width: 10, height: live ? 14 + 56 * abs(sin(t * 3.4 + Double(i) * 0.9)) : 12)
                    }
                }.frame(height: 70, alignment: .bottom)
            }
            Button {
                store.send(target, live ? ["effect": "none"] : ["state": "ON", "effect": "music"])
            } label: {
                Label(live ? "Stop music sync" : "Sync to music", systemImage: live ? "xmark" : "music.note").frame(maxWidth: .infinity)
            }
            .glassButton(prominent: !live).controlSize(.large)
            Text("Colours follow the beat — your phone's mic when the bulb's on your Wi-Fi, Frame's mic otherwise.")
                .font(.footnote).foregroundStyle(Theme.text2).multilineTextAlignment(.center)
        }.padding(.top, 12)
    }

    // MARK: members and actions

    private func members(_ bulbs: [Bulb]) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(bulbs) { b in
                    Button { store.toggle(Target(kind: .bulb, id: b.id, title: b.name)) } label: {
                        HStack(spacing: 6) {
                            Circle().fill(b.state.isOn ? Color(rgb: LightColor.of(b.state)) : Theme.text3).frame(width: 9, height: 9)
                            Text(b.name).font(.subheadline.weight(.medium))
                        }
                        .padding(.horizontal, 12).frame(height: 32)
                        .foregroundStyle(b.state.isOn ? Color.black : Color.primary)
                        .background(b.state.isOn ? Theme.tileOn : Theme.fill, in: Capsule())
                        .shadow(color: .black.opacity(b.state.isOn ? 0.08 : 0), radius: 6, y: 2)
                    }.buttonStyle(.plain)
                }
            }
        }
    }

    @ViewBuilder
    private func actions(_ bulbs: [Bulb]) -> some View {
        if target.kind == .bulb, let b = bulbs.first {
            HStack(spacing: 10) {
                Button {
                    Task {
                        do { try await API.shared.fire("POST", "/api/bulbs/\(b.id)/identify"); blinkNote = "Blinking" }
                        catch { blinkNote = error.localizedDescription }
                    }
                } label: { Label("Blink", systemImage: "light.max").frame(maxWidth: .infinity) }
                Button { editingBulb = b } label: { Label("Edit", systemImage: "pencil").frame(maxWidth: .infinity) }
            }.glassButton().controlSize(.large)
        } else if target.kind == .group, let g = store.groups.first(where: { $0.id == target.id }) {
            Button { editingGroup = g } label: { Label("Edit group", systemImage: "pencil").frame(maxWidth: .infinity) }
                .glassButton().controlSize(.large)
        }
    }
}

extension RGB { var dict: [String: Int] { ["r": r, "g": g, "b": b] } }
