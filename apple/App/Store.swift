import SwiftUI
import Observation

/// Everything the screens show: the Pi's status (bulbs, groups) and the house. Polls every 2.5 s while open.
@MainActor @Observable
final class Store {
    var status: Status?
    var house: House = .empty
    var houseLoaded = false
    var error: String?
    var signedOut = false
    var needsSetup = false
    /// Build: unsaved edits, undo history, save state.
    var dirty = false
    var saving = false
    var saveText = ""
    private var undoStack: [House] = []
    var canUndo: Bool { !undoStack.isEmpty }
    /// Finger on a slider: don't let a refresh jump the controls.
    var holdUntil = Date.distantPast
    private var timer: Task<Void, Never>?
    private var saveTask: Task<Void, Never>?
    private let music = MusicSync()   // phone-mic music when a bulb is reachable directly on the Wi-Fi

    var bulbs: [Bulb] { status?.bulbs ?? [] }
    var groups: [LightGroup] { status?.groups ?? [] }
    var scenes: [SceneInfo] { status?.scenes ?? [] }
    var schedules: [Schedule] { status?.schedules ?? [] }
    var away: Away { status?.away ?? .off }
    var sortedFloors: [Floor] { house.floors.sorted { $0.level < $1.level } }

    func start() {
        if ProcessInfo.processInfo.arguments.contains("-LightsDemo") { API.shared.host = API.demoHost }
        needsSetup = API.shared.host.isEmpty
        timer?.cancel()
        timer = Task { [weak self] in
            while !Task.isCancelled {
                await self?.refresh()
                try? await Task.sleep(nanoseconds: 2_500_000_000)
            }
        }
    }

    func refresh() async {
        guard !API.shared.host.isEmpty else { needsSetup = true; return }
        do {
            var st = try await API.shared.status()
            error = nil; signedOut = false
            await WizLocal.shared.maybeRefresh(server: st.server)
            // Phone-mic music runs without Frame knowing; keep showing it as playing.
            if let mid = music.bulbId, let i = st.bulbs.firstIndex(where: { $0.id == mid }) {
                st.bulbs[i].state.state = "ON"; st.bulbs[i].state.effect = "music"
            }
            if Date() >= holdUntil { status = st }
            if (st.houseRev != house.rev || !houseLoaded) && !dirty && !saving {
                house = try await API.shared.house()
                houseLoaded = true
            }
        } catch LightsError.signedOut {
            signedOut = true
        } catch {
            self.error = error.localizedDescription
        }
    }

    // MARK: lights

    func bulbs(for t: Target) -> [Bulb] {
        switch t.kind {
        case .bulb: return bulbs.filter { $0.id == t.id }
        case .all: return bulbs
        case .group:
            guard let g = groups.first(where: { $0.id == t.id }) else { return [] }
            return bulbs.filter { g.bulbs.contains($0.id) }
        case .space, .floor:
            let ids = Set(house.fixtures.filter { (t.kind == .space ? $0.space : $0.floor) == t.id }.compactMap { $0.bulb })
            return bulbs.filter { ids.contains($0.id) }
        }
    }

    /// Optimistic: change the local copy first, the Pi catches up.
    func send(_ t: Target, _ cmd: [String: Any]) {
        let targetBulbs = bulbs(for: t)
        let ids = Set(targetBulbs.map(\.id))
        // One WiZ bulb → try straight over the Wi-Fi first (works even if Frame is down), else Frame.
        let direct: (id: String, bri: Int)? = targetBulbs.count == 1 ? (targetBulbs[0].id, targetBulbs[0].state.brightness) : nil
        if var st = status {
            for i in st.bulbs.indices where ids.contains(st.bulbs[i].id) {
                var s = st.bulbs[i].state
                if let v = cmd["state"] as? String { s.state = v }
                if let v = cmd["brightness"] as? Int { s.brightness = v }
                if let c = cmd["color"] as? [String: Int] { s.color = RGB(r: c["r"] ?? 0, g: c["g"] ?? 0, b: c["b"] ?? 0); s.colorMode = "rgb"; if cmd["effect"] == nil { s.effect = "none" } }
                if let k = cmd["color_temp"] as? Int { s.colorTemp = k; s.colorMode = "color_temp"; if cmd["effect"] == nil { s.effect = "none" } }
                if let e = cmd["effect"] as? String { s.effect = e }
                st.bulbs[i].state = s
            }
            status = st
        }
        Task {
            var didDirect = false
            if let d = direct {
                let eff = cmd["effect"] as? String
                let briOnly = cmd["brightness"] != nil && cmd["color"] == nil && cmd["color_temp"] == nil && eff == nil && cmd["state"] == nil
                if eff == "music", let info = await WizLocal.shared.directInfo(bulbId: d.id),
                   await music.start(bulbId: d.id, ip: info.ip, port: info.port, keyHex: info.key,
                                     pct: max(1, Int((Double(d.bri) / 2.55).rounded()))) {
                    return                                   // phone mic now drives this bulb
                }
                if music.bulbId == d.id {
                    if briOnly { music.setBrightness(max(1, Int((Double((cmd["brightness"] as? Int) ?? d.bri) / 2.55).rounded()))); return }
                    if eff != "music" { music.stop() }       // a colour/white/off/scene change ends mic music
                }
                didDirect = await WizLocal.shared.handle(bulbId: d.id, curBrightness: d.bri, cmd: cmd)
            }
            // Always tell Frame too, even after a direct send, so its idea of the bulb matches. Otherwise the
            // next refresh flips the button back, and Frame re-applies its old state after a reconnect.
            do {
                let r = try await API.shared.control(t, cmd)
                if Date() >= holdUntil, var st = status { st.bulbs = r.bulbs; status = st }
            } catch { if !didDirect { self.error = error.localizedDescription } }   // direct worked: Frame being away is fine
        }
    }

    func toggle(_ t: Target) { send(t, ["state": Summary(bulbs(for: t)).on ? "OFF" : "ON"]) }
    func hold() { holdUntil = Date().addingTimeInterval(1.2) }

    // MARK: house editing (Build)

    func edit(_ change: (inout House) -> Void) {
        undoStack.append(house)
        if undoStack.count > 60 { undoStack.removeFirst() }
        change(&house)
        changed()
    }
    /// For live drags: change without an undo step (call `snapshot()` once before).
    func editLive(_ change: (inout House) -> Void) { change(&house) }
    func snapshot() { undoStack.append(house); if undoStack.count > 60 { undoStack.removeFirst() } }
    func undo() {
        guard let last = undoStack.popLast() else { return }
        let rev = house.rev
        house = last; house.rev = rev
        changed()
    }

    func changed() {
        dirty = true; saveText = "Saving…"
        saveTask?.cancel()
        saveTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 700_000_000)
            guard !Task.isCancelled else { return }
            await self?.save()
        }
    }

    private func save() async {
        if saving { changed(); return }
        saving = true
        defer { saving = false }
        do {
            let saved = try await API.shared.saveHouse(house, baseRev: house.rev)
            house.rev = saved.rev
            dirty = false; saveText = "Saved"
        } catch LightsError.conflict(let latest) {
            house = latest; dirty = false; saveText = ""
            error = "Changed on another device. Showing the latest."
        } catch {
            saveText = "Not saved"; self.error = error.localizedDescription
        }
    }

    func space(_ id: String?) -> (Floor, Space)? {
        guard let id else { return nil }
        for f in house.floors { if let s = f.spaces.first(where: { $0.id == id }) { return (f, s) } }
        return nil
    }
    func floorIndex(_ id: String) -> Int? { house.floors.firstIndex { $0.id == id } }
    func spaceIndex(_ id: String) -> (Int, Int)? {
        for (fi, f) in house.floors.enumerated() { if let si = f.spaces.firstIndex(where: { $0.id == id }) { return (fi, si) } }
        return nil
    }
}

/// The combined state of several bulbs: on if any is on; the first lit bulb leads.
struct Summary {
    var on: Bool; var onCount: Int; var count: Int; var lead: LightState
    init(_ bulbs: [Bulb]) {
        let lit = bulbs.filter { $0.state.isOn }
        on = !lit.isEmpty; onCount = lit.count; count = bulbs.count
        lead = (lit.first ?? bulbs.first)?.state ?? LightState(state: "OFF", brightness: 255, colorMode: "color_temp", effect: "none", color: nil, colorTemp: 4000)
    }
    var percent: Int { Int((Double(lead.brightness) / 2.55).rounded()) }
    var isScene: Bool { lead.effect != "none" && lead.effect != "music" }
    var mode: String { lead.effect == "music" ? "music" : isScene ? "scenes" : lead.colorMode == "rgb" ? "colour" : "white" }
    var status: String {
        if count == 0 { return "No lights" }
        if !on { return "Off" }
        if lead.effect == "music" { return "Music" }
        if isScene { return lead.effect }
        return (onCount == count ? "" : "\(onCount) on · ") + "\(percent)%"
    }
}
