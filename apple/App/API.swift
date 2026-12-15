import Foundation
import Security

enum LightsError: LocalizedError {
    case signedOut, server(String), offline, conflict(House)
    var errorDescription: String? {
        switch self {
        case .signedOut: return "Sign in again: Frame wants a token or your Cloudflare sign-in has run out."
        case .server(let m): return m
        case .offline: return "Can't reach Frame. Check your Wi-Fi or the Pi."
        case .conflict: return "The house was changed on another device."
        }
    }
}

/// A tiny Keychain wrapper (the token and the Cloudflare Access cookie).
enum Keychain {
    private static let service = "tech.nishitrk.lights"
    static func set(_ key: String, _ value: String?) {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: key]
        SecItemDelete(q as CFDictionary)
        guard let value, !value.isEmpty, let data = value.data(using: .utf8) else { return }
        var add = q
        add[kSecValueData as String] = data
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(add as CFDictionary, nil)
    }
    static func get(_ key: String) -> String? {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                kSecAttrAccount as String: key, kSecReturnData as String: true, kSecMatchLimit as String: kSecMatchLimitOne]
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }
}

/// Talks to bridge.py on Frame: http://<pi>:8090 at home, or https://lights.example through the Cloudflare tunnel.
final class API: @unchecked Sendable {
    static let shared = API()
    static let demoHost = "http://127.0.0.1:8090"

    var host: String {
        get { UserDefaults.standard.string(forKey: "lights.host") ?? "" }
        set { UserDefaults.standard.set(newValue.trimmingCharacters(in: .whitespaces).trimmingCharacters(in: CharacterSet(charactersIn: "/")), forKey: "lights.host") }
    }
    var token: String? { get { Keychain.get("token") } set { Keychain.set("token", newValue) } }
    var cfCookie: String? { get { Keychain.get("cf-auth") } set { Keychain.set("cf-auth", newValue) } }

    private let session: URLSession = {
        let c = URLSessionConfiguration.default
        c.timeoutIntervalForRequest = 15
        c.waitsForConnectivity = false
        return URLSession(configuration: c, delegate: NoRedirects(), delegateQueue: nil)
    }()

    /// A redirect means Cloudflare Access wants us to sign in again: don't follow it.
    final class NoRedirects: NSObject, URLSessionTaskDelegate {
        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                        newRequest request: URLRequest) async -> URLRequest? { nil }
    }

    func data(_ method: String, _ path: String, body: Any? = nil) async throws -> Data {
        guard let url = URL(string: host + path), !host.isEmpty else { throw LightsError.offline }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.setValue("LightsApp-iOS", forHTTPHeaderField: "X-Lights-Client")
        if let token, !token.isEmpty { req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let cfCookie { req.setValue("CF_Authorization=\(cfCookie)", forHTTPHeaderField: "Cookie") }
        if let body {
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let (data, resp): (Data, URLResponse)
        do { (data, resp) = try await session.data(for: req) } catch { throw LightsError.offline }
        guard let http = resp as? HTTPURLResponse else { throw LightsError.offline }
        let type = http.value(forHTTPHeaderField: "Content-Type") ?? ""
        if (300..<400).contains(http.statusCode) { throw LightsError.signedOut }
        if !type.contains("json") {
            if http.statusCode < 400 || http.statusCode == 401 || http.statusCode == 403 { throw LightsError.signedOut }
            throw LightsError.server(http.statusCode >= 500 && http.statusCode != 500 ? "Frame didn't answer. Is the Pi on?" : "HTTP \(http.statusCode)")
        }
        if http.statusCode == 401 { throw LightsError.signedOut }
        if http.statusCode == 409, let c = try? JSONDecoder().decode(ConflictBody.self, from: data) { throw LightsError.conflict(c.house) }
        if http.statusCode >= 400 {
            let msg = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["error"] as? String
            throw LightsError.server(msg ?? "HTTP \(http.statusCode)")
        }
        return data
    }
    private struct ConflictBody: Decodable { var house: House }

    func get<T: Decodable>(_ path: String) async throws -> T { try JSONDecoder().decode(T.self, from: try await data("GET", path)) }
    func send<T: Decodable>(_ method: String, _ path: String, _ body: Any) async throws -> T {
        try JSONDecoder().decode(T.self, from: try await data(method, path, body: body))
    }
    func fire(_ method: String, _ path: String, _ body: Any? = nil) async throws { _ = try await data(method, path, body: body ?? [String: Any]()) }

    func status() async throws -> Status { try await get("/api/status") }
    func house() async throws -> House { try await get("/api/house") }
    func saveHouse(_ house: House, baseRev: Int) async throws -> House {
        let enc = try JSONSerialization.jsonObject(with: JSONEncoder().encode(house))
        return try await send("PUT", "/api/house", ["base_rev": baseRev, "house": enc])
    }
    func google() async throws -> GoogleLink { try await get("/api/google") }
    func linkGoogle(url: String, token: String) async throws -> GoogleLink { try await send("PUT", "/api/google", ["url": url, "token": token]) }
    func unlinkGoogle() async throws -> GoogleLink { try await send("DELETE", "/api/google", [String: Any]()) }
    func addGoogleBulb(googleName: String, name: String, space: String?) async throws -> Bulb {
        var body: [String: Any] = ["google_name": googleName, "name": name]
        if let space { body["space"] = space }
        return try await send("POST", "/api/bulbs", body)
    }

    func control(_ t: Target, _ cmd: [String: Any]) async throws -> ControlResult {
        var target: [String: Any] = ["kind": t.kind.rawValue]
        if let id = t.id { target["id"] = id }
        return try await send("POST", "/api/control", ["target": target, "cmd": cmd])
    }
}

extension RGB {
    var json: [String: Any] { ["r": r, "g": g, "b": b] }
}
