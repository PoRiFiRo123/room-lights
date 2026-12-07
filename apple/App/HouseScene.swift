import SwiftUI
import SceneKit

/// The 3D house in SceneKit (web: js/scene.js). Bulbs that are on glow and light the rooms around them.
/// The topmost visible floor's walls are cut to 55% height (a dollhouse view) so you can see in.
struct HouseSceneView: UIViewRepresentable {
    var house: House
    var bulbs: [Bulb]
    var floorFilter: String?
    var selected: String?
    var showLabels: Bool = true
    var fitToken: Int = 0
    var onPick: (Pick) -> Void

    enum Pick { case bulb(String, space: String), space(String), none }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> SCNView {
        let v = SCNView()
        v.backgroundColor = .clear
        v.antialiasingMode = .multisampling4X
        v.allowsCameraControl = true
        v.defaultCameraController.interactionMode = .orbitTurntable
        v.defaultCameraController.inertiaEnabled = true
        v.defaultCameraController.maximumVerticalAngle = 85
        v.defaultCameraController.minimumVerticalAngle = 5
        v.autoenablesDefaultLighting = false
        v.rendersContinuously = true
        v.scene = context.coordinator.scene
        v.pointOfView = context.coordinator.cameraNode
        v.addGestureRecognizer(UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.tap(_:))))
        context.coordinator.view = v
        return v
    }

    func updateUIView(_ v: SCNView, context: Context) {
        let c = context.coordinator
        c.onPick = onPick
        c.setTheme(dark: context.environment.colorScheme == .dark)
        let key = HouseKey(house: house, floor: floorFilter, selected: selected, labels: showLabels)
        if key != c.lastKey { c.rebuild(house, floor: floorFilter, selected: selected, labels: showLabels); c.lastKey = key }
        c.updateBulbs(bulbs)
        // fit when asked, and whenever the view gets its real size (it is zero on the first pass)
        if fitToken != c.fitToken || !c.fitted || (v.bounds.width > 0 && v.bounds.size != c.lastSize) {
            if v.bounds.width > 0 { c.lastSize = v.bounds.size }
            c.fit(); c.fitToken = fitToken; c.fitted = true
        }
    }

    struct HouseKey: Equatable { var house: House; var floor: String?; var selected: String?; var labels: Bool }

    final class Coordinator: NSObject {
        let scene = SCNScene()
        let root = SCNNode()
        let cameraNode = SCNNode()
        weak var view: SCNView?
        var onPick: (Pick) -> Void = { _ in }
        var lastKey: HouseKey?
        var model: Geometry.Model?
        var bulbNodes: [(node: SCNNode, bulb: String?, space: String)] = []
        var fitted = false
        var fitToken = 0
        let amb = SCNNode(), sun = SCNNode(), ground = SCNNode()
        var dark: Bool?
        var labelColor = UIColor.white

        /// Light: a pale studio floor and brighter daylight. Dark: night, so the bulbs carry the room.
        func setTheme(dark: Bool) {
            guard dark != self.dark else { return }
            self.dark = dark
            amb.light?.intensity = dark ? 260 : 650
            sun.light?.intensity = dark ? 520 : 950
            ground.geometry?.firstMaterial?.diffuse.contents = dark ? UIColor(red: 0.043, green: 0.05, blue: 0.063, alpha: 1) : UIColor(red: 0.91, green: 0.92, blue: 0.94, alpha: 1)
            scene.fogColor = dark ? UIColor.black : UIColor(red: 0.95, green: 0.95, blue: 0.97, alpha: 1)
            (cameraNode.camera)?.exposureOffset = dark ? -0.4 : -0.1
            labelColor = dark ? .white : UIColor(white: 0.12, alpha: 1)
            lastKey = nil   // rebuild labels in the new colour
        }
        var lastSize: CGSize = .zero

        override init() {
            super.init()
            let cam = SCNCamera(); cam.fieldOfView = 42; cam.zNear = 0.1; cam.zFar = 200
            cam.wantsHDR = true; cam.wantsExposureAdaptation = false; cam.exposureOffset = -0.4
            cam.bloomIntensity = 0.35; cam.bloomThreshold = 0.9; cam.bloomBlurRadius = 8
            cameraNode.camera = cam
            scene.rootNode.addChildNode(cameraNode)
            scene.rootNode.addChildNode(root)
            scene.fogStartDistance = 30; scene.fogEndDistance = 70; scene.fogColor = UIColor(red: 0.02, green: 0.024, blue: 0.031, alpha: 1)
            amb.light = SCNLight(); amb.light!.type = .ambient; amb.light!.intensity = 260
            amb.light!.color = UIColor(red: 0.78, green: 0.84, blue: 1, alpha: 1); scene.rootNode.addChildNode(amb)
            sun.light = SCNLight(); sun.light!.type = .directional; sun.light!.intensity = 520
            sun.light!.color = UIColor(red: 1, green: 0.94, blue: 0.86, alpha: 1)
            sun.eulerAngles = SCNVector3(-Float.pi / 3, -Float.pi / 5, 0); scene.rootNode.addChildNode(sun)
            ground.geometry = SCNCylinder(radius: 60, height: 0.02)
            ground.geometry!.firstMaterial = Self.mat(UIColor(red: 0.043, green: 0.05, blue: 0.063, alpha: 1))
            ground.position = SCNVector3(0, -0.13, 0); scene.rootNode.addChildNode(ground)
        }

        static func mat(_ c: UIColor, emission: UIColor? = nil, transparency: CGFloat = 1) -> SCNMaterial {
            let m = SCNMaterial()
            m.lightingModel = .physicallyBased
            m.diffuse.contents = c
            m.roughness.contents = 0.85
            if let emission { m.emission.contents = emission }
            m.transparency = transparency
            if transparency < 1 { m.blendMode = .alpha; m.writesToDepthBuffer = false }
            return m
        }
        static let floorColors: [String: UIColor] = [
            "room": UIColor(red: 0.42, green: 0.35, blue: 0.29, alpha: 1), "hall": UIColor(red: 0.35, green: 0.33, blue: 0.31, alpha: 1),
            "kitchen": UIColor(red: 0.31, green: 0.35, blue: 0.37, alpha: 1), "bath": UIColor(red: 0.3, green: 0.38, blue: 0.44, alpha: 1),
            "stairs": UIColor(red: 0.36, green: 0.32, blue: 0.28, alpha: 1), "balcony": UIColor(red: 0.33, green: 0.35, blue: 0.36, alpha: 1)]
        lazy var wall = Self.mat(UIColor(red: 0.95, green: 0.93, blue: 0.89, alpha: 1))
        lazy var rail = Self.mat(UIColor(red: 0.66, green: 0.69, blue: 0.72, alpha: 1))
        lazy var glassM = Self.mat(UIColor(red: 0.62, green: 0.82, blue: 1, alpha: 1), transparency: 0.35)
        lazy var step = Self.mat(UIColor(red: 0.81, green: 0.78, blue: 0.72, alpha: 1))
        lazy var sel = Self.mat(UIColor(red: 1, green: 0.84, blue: 0.04, alpha: 1), emission: UIColor(red: 0.4, green: 0.33, blue: 0, alpha: 1))

        func rebuild(_ house: House, floor: String?, selected: String?, labels: Bool) {
            root.childNodes.forEach { $0.removeFromParentNode() }
            bulbNodes = []
            let m = Geometry.build(house); model = m
            let floors = house.floors.sorted { $0.level < $1.level }
            var visible = Set(floors.map(\.id))
            if let floor, let i = floors.firstIndex(where: { $0.id == floor }) { visible = Set(floors[...i].map(\.id)) }
            let top = floor ?? floors.last?.id
            var kinds: [String: String] = [:]; var heights: [String: Double] = [:]
            for f in house.floors { heights[f.id] = f.height; for s in f.spaces { kinds[s.id] = s.kind } }
            let elev = Geometry.elevations(house)
            for b in m.boxes where visible.contains(b.f) {
                var cy = b.c[1], sy = b.z[1]
                if (b.k == "wall" || b.k == "glass"), b.f == top {
                    let cut = (elev[b.f] ?? 0) + (heights[b.f] ?? 3) * 0.55
                    let y0 = b.c[1] - b.z[1] / 2, y1 = min(b.c[1] + b.z[1] / 2, cut)
                    if y1 - y0 < 0.02 { continue }
                    cy = (y0 + y1) / 2; sy = y1 - y0
                }
                let box = SCNBox(width: b.z[0], height: sy, length: b.z[2], chamferRadius: 0)
                switch b.k {
                case "slab": box.firstMaterial = b.s == selected ? Self.mat((Self.floorColors[kinds[b.s] ?? "room"] ?? .brown), emission: UIColor(red: 0.23, green: 0.18, blue: 0, alpha: 1)) : Self.mat(Self.floorColors[kinds[b.s] ?? "room"] ?? .brown)
                case "wall": box.firstMaterial = b.s == selected ? sel : wall
                case "rail": box.firstMaterial = rail
                case "glass": box.firstMaterial = glassM
                default: box.firstMaterial = step
                }
                let n = SCNNode(geometry: box)
                n.position = SCNVector3(b.c[0], cy, b.c[2])
                n.name = "space:" + b.s
                root.addChildNode(n)
            }
            for spot in m.bulbs where visible.contains(spot.f) {
                let n = SCNNode(geometry: SCNSphere(radius: 0.11))
                n.geometry!.firstMaterial = Self.mat(.darkGray)
                n.position = SCNVector3(spot.p[0], spot.p[1], spot.p[2])
                n.name = "bulb:" + (spot.bulb ?? "") + "|" + spot.s
                let light = SCNLight(); light.type = .omni; light.attenuationStartDistance = 0.2; light.attenuationEndDistance = 7.5
                light.attenuationFalloffExponent = 1.6; light.intensity = 0
                n.light = light
                root.addChildNode(n)
                bulbNodes.append((n, spot.bulb, spot.s))
            }
            if labels {
                for l in m.labels where visible.contains(l.f) {
                    let t = SCNText(string: l.text, extrusionDepth: 0); t.font = .systemFont(ofSize: 1, weight: .semibold); t.flatness = 0.05
                    t.firstMaterial = Self.mat(labelColor, emission: labelColor.withAlphaComponent(0.45))
                    let n = SCNNode(geometry: t)
                    let (mn, mx) = t.boundingBox
                    n.pivot = SCNMatrix4MakeTranslation((mx.x - mn.x) / 2 + mn.x, 0, 0)
                    n.scale = SCNVector3(0.32, 0.32, 0.32)
                    n.position = SCNVector3(l.p[0], l.p[1] + 0.25, l.p[2])
                    n.constraints = [SCNBillboardConstraint()]
                    root.addChildNode(n)
                }
            }
        }

        func updateBulbs(_ bulbs: [Bulb]) {
            let byId = Dictionary(uniqueKeysWithValues: bulbs.map { ($0.id, $0) })
            var lit = 0
            for (node, bulbId, _) in bulbNodes {
                let b = bulbId.flatMap { byId[$0] }
                let on = b?.state.isOn ?? false
                let m = node.geometry!.firstMaterial!
                if on, let b {
                    let c = LightColor.of(b.state)
                    let col = UIColor(red: CGFloat(c.r) / 255, green: CGFloat(c.g) / 255, blue: CGFloat(c.b) / 255, alpha: 1)
                    m.diffuse.contents = col; m.emission.contents = col; m.emission.intensity = 1.2
                    node.light!.color = col
                    node.light!.intensity = lit < 10 ? 60 + 340 * CGFloat(b.state.brightness) / 255 : 0
                    lit += 1
                } else {
                    m.diffuse.contents = UIColor(white: 0.28, alpha: 1); m.emission.contents = UIColor.black
                    node.light!.intensity = 0
                }
            }
        }

        func fit() {
            guard let m = model else { return }
            let cx = (m.min[0] + m.max[0]) / 2, cz = (m.min[2] + m.max[2]) / 2, cy = (m.min[1] + m.max[1]) / 3
            let r = max(hypot(m.max[0] - m.min[0], m.max[2] - m.min[2]) / 2, 3)
            let b = view?.bounds.size ?? .zero
            let aspect = b.width > 0 && b.height > 0 ? Double(b.width / b.height) : 390.0 / 844.0
            let vfov = 42.0 * .pi / 180, hfov = 2 * atan(tan(vfov / 2) * aspect)
            let dist = r / sin(min(vfov, hfov) / 2) * 0.92
            let dir = SIMD3<Double>(-0.55, 0.78, 0.9)
            let n = dir / (dir * dir).sum().squareRoot()
            let target = SCNVector3(cx, cy, cz + r * 0.12)
            cameraNode.position = SCNVector3(cx + n.x * dist, cy + n.y * dist, cz + n.z * dist)
            cameraNode.look(at: target)
            view?.defaultCameraController.target = target
            view?.pointOfView = cameraNode
        }

        @objc func tap(_ g: UITapGestureRecognizer) {
            guard let v = view else { return }
            let p = g.location(in: v)
            let hits = v.hitTest(p, options: [.searchMode: SCNHitTestSearchMode.all.rawValue, .ignoreHiddenNodes: true])
            // bulbs first, with a generous radius around each
            var best: (Float, String, String)?
            for (node, bulb, space) in bulbNodes {
                guard let bulb else { continue }
                let sp = v.projectPoint(node.worldPosition)
                let d = hypot(Float(p.x) - sp.x, Float(p.y) - sp.y)
                if sp.z < 1, d < 28, d < (best?.0 ?? .infinity) { best = (d, bulb, space) }
            }
            if let best { onPick(.bulb(best.1, space: best.2)); return }
            if let name = hits.compactMap({ $0.node.name }).first(where: { $0.hasPrefix("space:") }) { onPick(.space(String(name.dropFirst(6)))); return }
            onPick(.none)
        }
    }
}
