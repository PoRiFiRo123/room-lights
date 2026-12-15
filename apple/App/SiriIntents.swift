import AppIntents

// Siri + Shortcuts: "Hey Siri, Ocean in Lights", "Hey Siri, run Fireplace in Lights".
// App Intents live in the app itself (no extension, so no extra app slot). They talk to Frame through API.shared,
// so they work wherever the app works (home Wi-Fi, or away through the Cloudflare tunnel once signed in).

/// The scenes the bridge offers (roomlights/scenes.py). An enum so Siri can match the name inside a phrase.
enum SceneName: String, AppEnum {
    case ocean = "Ocean", sunset = "Sunset", party = "Party", forest = "Forest", cozy = "Cozy", romance = "Romance"
    case fireplace = "Fireplace", relax = "Relax", pastel = "Pastel", candlelight = "Candlelight", tvTime = "TV time"
    case wakeUp = "Wake up", trueColors = "True colors", spring = "Spring", summer = "Summer", fall = "Fall"
    case jungle = "Jungle", mojito = "Mojito", club = "Club", deepDive = "Deep dive", plantGrowth = "Plant growth"
    case halloween = "Halloween", christmas = "Christmas", steampunk = "Steampunk"

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Scene"
    static let caseDisplayRepresentations: [SceneName: DisplayRepresentation] = [
        .ocean: "Ocean", .sunset: "Sunset", .party: "Party", .forest: "Forest", .cozy: "Cozy", .romance: "Romance",
        .fireplace: "Fireplace", .relax: "Relax", .pastel: "Pastel", .candlelight: "Candlelight", .tvTime: "TV time",
        .wakeUp: "Wake up", .trueColors: "True colors", .spring: "Spring", .summer: "Summer", .fall: "Fall",
        .jungle: "Jungle", .mojito: "Mojito", .club: "Club", .deepDive: "Deep dive", .plantGrowth: "Plant growth",
        .halloween: "Halloween", .christmas: "Christmas", .steampunk: "Steampunk",
    ]
}

/// What to light: all lights, a group, a room or one bulb (same choices as the Scenes tab).
struct LightsEntity: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Lights"
    static let defaultQuery = LightsQuery()
    var id: String          // "kind:id", like Target.key
    var title: String
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(title)") }

    var target: Target {
        let parts = id.split(separator: ":", maxSplits: 1).map(String.init)
        let kind = Target.Kind(rawValue: parts.first ?? "all") ?? .all
        let tid = parts.count > 1 && !parts[1].isEmpty ? parts[1] : nil
        return Target(kind: kind, id: tid, title: title)
    }
}

struct LightsQuery: EntityStringQuery {
    func entities(for identifiers: [String]) async throws -> [LightsEntity] {
        try await all().filter { identifiers.contains($0.id) }
    }
    func suggestedEntities() async throws -> [LightsEntity] { try await all() }
    func entities(matching string: String) async throws -> [LightsEntity] {
        try await all().filter { $0.title.localizedCaseInsensitiveContains(string) }
    }

    private func all() async throws -> [LightsEntity] {
        try LightsIntentError.checkConnected()
        let st = try await API.shared.status()
        let house = try? await API.shared.house()
        var out = [LightsEntity(id: "all:", title: "All lights")]
        out += st.groups.map { LightsEntity(id: "group:\($0.id)", title: $0.name) }
        for f in (house?.floors ?? []).sorted(by: { $0.level < $1.level }) {
            for s in f.spaces where house?.fixtures.contains(where: { $0.space == s.id && $0.bulb != nil }) == true {
                out.append(LightsEntity(id: "space:\(s.id)", title: s.name))
            }
        }
        out += st.bulbs.map { LightsEntity(id: "bulb:\($0.id)", title: $0.name) }
        return out
    }
}

enum LightsIntentError: Error, CustomLocalizedStringResourceConvertible {
    case notConnected
    var localizedStringResource: LocalizedStringResource { "Open Lights and connect it to Frame first." }
    static func checkConnected() throws { if API.shared.host.isEmpty { throw LightsIntentError.notConnected } }
}

struct RunSceneIntent: AppIntent {
    static let title: LocalizedStringResource = "Run a scene"
    static let description = IntentDescription("Runs one of the bulb's scenes (Ocean, Fireplace, Party…) through Frame.")

    @Parameter(title: "Scene") var scene: SceneName
    @Parameter(title: "Lights", description: "Leave empty for all lights.") var lights: LightsEntity?

    static var parameterSummary: some ParameterSummary { Summary("Run \(\.$scene) on \(\.$lights)") }

    func perform() async throws -> some IntentResult & ProvidesDialog {
        try LightsIntentError.checkConnected()
        let t = lights?.target ?? Target(kind: .all, id: nil, title: "All lights")
        _ = try await API.shared.control(t, ["state": "ON", "effect": scene.rawValue])
        return .result(dialog: "\(scene.rawValue) is on.")
    }
}

struct StopSceneIntent: AppIntent {
    static let title: LocalizedStringResource = "Stop the scene"
    static let description = IntentDescription("Stops the running scene and goes back to a plain light.")

    @Parameter(title: "Lights", description: "Leave empty for all lights.") var lights: LightsEntity?

    static var parameterSummary: some ParameterSummary { Summary("Stop the scene on \(\.$lights)") }

    func perform() async throws -> some IntentResult & ProvidesDialog {
        try LightsIntentError.checkConnected()
        let t = lights?.target ?? Target(kind: .all, id: nil, title: "All lights")
        _ = try await API.shared.control(t, ["effect": "none"])
        return .result(dialog: "Scene stopped.")
    }
}

/// Phrases Siri knows with no setup. Every phrase must name the app ("Lights").
struct LightsShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: RunSceneIntent(), phrases: [
            "\(\.$scene) in \(.applicationName)",
            "Run \(\.$scene) in \(.applicationName)",
            "Start \(\.$scene) in \(.applicationName)",
            "Set \(.applicationName) to \(\.$scene)",
            "\(.applicationName) \(\.$scene)",
        ], shortTitle: "Run a scene", systemImageName: "sparkles")
        AppShortcut(intent: StopSceneIntent(), phrases: [
            "Stop the scene in \(.applicationName)",
            "Stop \(.applicationName) scene",
        ], shortTitle: "Stop scene", systemImageName: "stop.circle")
    }
}
