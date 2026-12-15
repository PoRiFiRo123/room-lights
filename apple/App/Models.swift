import Foundation

// The Pi's JSON (roomlights/web.py and roomlights/house.py). Snake-case keys are mapped by hand.

struct RGB: Codable, Equatable, Hashable { var r: Int; var g: Int; var b: Int }

struct LightState: Codable, Equatable {
    var state: String
    var brightness: Int
    var colorMode: String
    var effect: String
    var color: RGB?
    var colorTemp: Int?
    enum CodingKeys: String, CodingKey { case state, brightness, effect, color; case colorMode = "color_mode"; case colorTemp = "color_temp" }
    var isOn: Bool { state == "ON" }
}

struct Bulb: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var room: String
    var address: String?
    var driver: String?
    var connected: Bool
    var state: LightState
    var effects: Bool?      // false: a Google bulb, no scenes or music
    var canEffects: Bool { effects != false }
}

/// Settings › Google Home: Frame's link to Home Assistant, for bulbs only Google can reach.
struct GoogleLink: Codable, Equatable {
    var linked: Bool
    var url: String?
    var ok: Bool?
    var error: String?
    var demo: Bool?
}

struct LightGroup: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var icon: String?
    var bulbs: [String]
}

/// A WiZ dynamic scene the bulb can run: name + a representative colour for the button.
struct SceneInfo: Codable, Identifiable, Equatable, Hashable {
    var name: String
    var color: RGB
    var accent: RGB?       // second colour for the Scenes tab art
    var anim: String?      // art style: waves, flame, disco, sunset, float, breathe, twinkle (roomlights/scenes.py ANIMS)
    var id: String { name }
}

/// What a schedule or away mode controls (same shape as a control Target, as JSON).
struct SchedTarget: Codable, Equatable, Hashable { var kind: String; var id: String? }

/// A schedule's action: a control command. Only the keys we set are sent; the Pi clamps and checks them.
struct SchedAction: Codable, Equatable {
    var state: String?
    var brightness: Int?
    var effect: String?
    var colorTemp: Int?
    var color: RGB?
    enum CodingKeys: String, CodingKey { case state, brightness, effect, color; case colorTemp = "color_temp" }
}

struct Schedule: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var enabled: Bool
    var target: SchedTarget
    var time: String        // "HH:MM"
    var days: [Int]         // 0=Mon .. 6=Sun; [] = every day
    var action: SchedAction
}

struct Away: Codable, Equatable {
    var enabled: Bool
    var start: String
    var end: String
    var target: SchedTarget
    static let off = Away(enabled: false, start: "18:30", end: "23:00", target: SchedTarget(kind: "all", id: nil))
}

struct Status: Codable {
    var server: Int?
    var bulbs: [Bulb]
    var groups: [LightGroup]
    var scenes: [SceneInfo]?
    var schedules: [Schedule]?
    var away: Away?
    var houseRev: Int
    var defaultDriver: String?
    var profileReady: Bool?
    var demoScan: Bool?
    var demo: Bool?
    var who: String?
    var google: GoogleLink?
    enum CodingKeys: String, CodingKey {
        case server, bulbs, groups, scenes, schedules, away, demo, who, google
        case houseRev = "house_rev", defaultDriver = "default_driver", profileReady = "profile_ready", demoScan = "demo_scan"
    }
}

struct ControlResult: Codable { var updated: [String]; var bulbs: [Bulb] }

struct House: Codable, Equatable {
    var rev: Int
    var floors: [Floor]
    var fixtures: [Fixture]
    static let empty = House(rev: 0, floors: [Floor(id: "f1", name: "Ground floor", level: 0, height: 3, spaces: [])], fixtures: [])
}

struct Floor: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var level: Int
    var height: Double
    var spaces: [Space]
}

struct Space: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var kind: String
    var x: Double
    var y: Double
    var w: Double
    var d: Double
    var dir: String?
    var openings: [Opening]
}

struct Opening: Codable, Identifiable, Equatable {
    var id: String
    var wall: String
    var kind: String
    var at: Double
    var width: Double
    var height: Double
    var sill: Double?
}

struct Fixture: Codable, Identifiable, Equatable {
    var id: String
    var bulb: String?
    var floor: String
    var space: String
    var wall: String
    var at: Double
    var at2: Double?
    var h: Double
}

struct ScanDevice: Codable, Identifiable, Hashable {
    var address: String
    var name: String
    var rssi: Int?
    var likely: Bool
    var demo: Bool?
    var id: String { address }
}
struct ScanResult: Codable { var devices: [ScanDevice]; var error: String?; var matching: Bool? }
struct IdentifyResult: Codable { var ok: Bool?; var mock: Bool? }

/// What a control acts on: one bulb, a group, a room on the plan, a floor, or everything.
struct Target: Hashable, Identifiable {
    enum Kind: String { case bulb, group, space, floor, all }
    var kind: Kind
    var id: String?
    var title: String
    var icon: String = "lightbulb"
    var meta: String? = nil
    var key: String { "\(kind.rawValue):\(id ?? "")" }
}

enum Kinds {
    static let all: [(String, String)] = [("room", "Room"), ("hall", "Hall"), ("kitchen", "Kitchen"), ("bath", "Bath"), ("stairs", "Stairs"), ("balcony", "Balcony")]
    static func name(_ k: String) -> String { all.first { $0.0 == k }?.1 ?? "Room" }
    static func niceName(_ k: String) -> String { k == "bath" ? "Bathroom" : name(k) }
    static func symbol(_ k: String) -> String {
        ["room": "sofa", "hall": "door.left.hand.open", "kitchen": "refrigerator", "bath": "shower", "stairs": "stairs", "balcony": "sun.max"][k] ?? "sofa"
    }
    static func defaultSize(_ k: String) -> (Double, Double) {
        ["room": (3.5, 3.2), "hall": (1.4, 3.0), "kitchen": (3.0, 3.0), "bath": (2.2, 2.0), "stairs": (1.2, 3.0), "balcony": (3.0, 1.4)][k] ?? (3.5, 3.2)
    }
    static let wallNames = ["n": "North", "e": "East", "s": "South", "w": "West", "c": "Ceiling"]
}

/// Group icons: the web app's names mapped to SF Symbols.
enum GroupIcons {
    static let all = ["bulb", "sofa", "bed", "tv", "moon", "sun", "book", "sparkle", "music"]
    static func symbol(_ name: String?) -> String {
        ["bulb": "lightbulb.fill", "sofa": "sofa.fill", "bed": "bed.double.fill", "tv": "tv.fill", "moon": "moon.fill",
         "sun": "sun.max.fill", "book": "book.fill", "sparkle": "sparkles", "music": "music.note"][name ?? "bulb"] ?? "lightbulb.fill"
    }
}

func newID(_ prefix: String) -> String {
    prefix + String(Int(Date().timeIntervalSince1970 * 1000) % 100_000_000, radix: 36) + String(Int.random(in: 0..<46656), radix: 36)
}
