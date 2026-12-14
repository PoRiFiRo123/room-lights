import CryptoKit
import Foundation
import Network

// Direct control of WiZ bulbs over the home Wi-Fi (UDP 38899), so the app works at home even when Frame is
// down, with less lag. The app still uses Frame for everything else (status, groups, scenes, music, schedules,
// away, and remote access). For a control command on a single WiZ bulb it tries this path first and falls back
// to Frame when the bulb can't be reached directly. The signing must match roomlights/wiz.py exactly — the
// shared vector in test_wiz.py / WizLocalTests keeps them in step.

private struct WizLocalInfo: Decodable { var key: String?; var bulbs: [WizBulbInfo] }
private struct WizBulbInfo: Decodable { var id: String; var mac: String; var ip: String; var port: Int }

actor WizLocal {
    static let shared = WizLocal()

    private var keyHex: String?
    private var hosts: [String: (ip: String, port: Int)] = [:]   // bulb id -> address
    private var cooldownUntil: [String: Date] = [:]              // bulb id -> don't try direct until
    private var lastFetch = Date.distantPast

    /// Pull the key + bulb addresses from Frame, at most once a minute. No-op on an older Pi.
    func maybeRefresh(server: Int?) async {
        guard (server ?? 0) >= 5, Date().timeIntervalSince(lastFetch) > 60 else { return }
        lastFetch = Date()
        guard let data = try? await API.shared.data("GET", "/api/wiz-local"),
              let info = try? JSONDecoder().decode(WizLocalInfo.self, from: data) else { return }
        keyHex = info.key
        hosts = Dictionary(uniqueKeysWithValues: info.bulbs.map { ($0.id, ($0.ip, $0.port)) })
    }

    /// The key + address for a bulb we can drive directly, if we have them (used by music sync).
    func directInfo(bulbId: String) -> (ip: String, port: Int, key: String)? {
        guard let keyHex, let addr = hosts[bulbId] else { return nil }
        return (addr.ip, addr.port, keyHex)
    }

    /// Try to apply `cmd` to one WiZ bulb directly. Returns true if it was handled on the LAN (skip Frame).
    func handle(bulbId: String, curBrightness: Int, cmd: [String: Any]) async -> Bool {
        guard cmd["effect"] == nil,                       // scenes and music go through Frame
              let keyHex, let addr = hosts[bulbId] else { return false }
        if let until = cooldownUntil[bulbId], until > Date() { return false }  // recently unreachable
        guard let pairs = Self.params(cmd, curBrightness: curBrightness),
              let msg = Self.signSetPilot(pairs: pairs, keyHex: keyHex, ts: Int(Date().timeIntervalSince1970)) else { return false }
        if await Self.sendUDP(msg, ip: addr.ip, port: addr.port) {
            cooldownUntil[bulbId] = nil
            return true
        }
        cooldownUntil[bulbId] = Date().addingTimeInterval(30)   // don't hammer a bulb we can't reach
        return false
    }

    // MARK: command -> WiZ setPilot params (ordered). Mirrors WizDriver in wiz.py.

    static func params(_ cmd: [String: Any], curBrightness: Int) -> [(String, String)]? {
        if (cmd["state"] as? String) == "OFF" { return [("state", "false")] }
        let bri = (cmd["brightness"] as? Int) ?? curBrightness
        let dim = max(10, min(100, Int((Double(bri) / 2.55).rounded())))
        if let c = cmd["color"] as? [String: Int] {
            return [("state", "true"), ("r", "\(c["r"] ?? 0)"), ("g", "\(c["g"] ?? 0)"), ("b", "\(c["b"] ?? 0)"), ("dimming", "\(dim)")]
        }
        if let k = cmd["color_temp"] as? Int {
            return [("state", "true"), ("temp", "\(max(2200, min(6500, k)))"), ("dimming", "\(dim)")]
        }
        if cmd["brightness"] != nil { return [("dimming", "\(dim)")] }
        if (cmd["state"] as? String) == "ON" { return [("state", "true")] }
        return nil
    }

    // MARK: signing (must match wiz.py `encode`)

    static func signSetPilot(pairs: [(String, String)], keyHex: String, ts: Int) -> Data? {
        guard let key = dataFromHex(keyHex) else { return nil }
        var full = pairs
        full.append(("sigTs", "\(ts)"))
        let params = "{" + full.map { "\"\($0.0)\":\($0.1)" }.joined(separator: ",") + "}"
        let mac = HMAC<SHA256>.authenticationCode(for: Data(params.utf8), using: SymmetricKey(data: key))
        let hmac = Data(mac).base64EncodedString()
        return Data("{\"method\":\"setPilot\",\"env\":\"pro\",\"params\":\(params),\"hmac\":\"\(hmac)\"}".utf8)
    }

    static func dataFromHex(_ s: String) -> Data? {
        let s = s.trimmingCharacters(in: .whitespaces)
        guard s.count % 2 == 0 else { return nil }
        var out = Data(capacity: s.count / 2)
        var i = s.startIndex
        while i < s.endIndex {
            let j = s.index(i, offsetBy: 2)
            guard let b = UInt8(s[i..<j], radix: 16) else { return nil }
            out.append(b); i = j
        }
        return out
    }

    // MARK: UDP

    private static let queue = DispatchQueue(label: "tech.nishitrk.lights.wiz")

    static func sendUDP(_ data: Data, ip: String, port: Int, timeout: TimeInterval = 0.4) async -> Bool {
        guard let p = NWEndpoint.Port(rawValue: UInt16(port)) else { return false }
        let conn = NWConnection(host: NWEndpoint.Host(ip), port: p, using: .udp)
        return await withCheckedContinuation { (cont: CheckedContinuation<Bool, Never>) in
            let resumed = NSLock(); var done = false
            func finish(_ ok: Bool) {
                resumed.lock(); defer { resumed.unlock() }
                if done { return }
                done = true; conn.cancel(); cont.resume(returning: ok)
            }
            conn.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    conn.send(content: data, completion: .contentProcessed { err in
                        if err != nil { finish(false); return }
                        conn.receiveMessage { payload, _, _, _ in
                            // any reply that isn't a JSON error means the bulb accepted it
                            if let d = payload, let obj = try? JSONSerialization.jsonObject(with: d) as? [String: Any] {
                                finish(obj["error"] == nil)
                            } else { finish(false) }
                        }
                    })
                case .failed, .cancelled:
                    finish(false)
                default: break
                }
            }
            conn.start(queue: queue)
            queue.asyncAfter(deadline: .now() + timeout) { finish(false) }
        }
    }
}
