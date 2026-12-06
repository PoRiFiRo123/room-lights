import SwiftUI

/// Build: draw the house on a plan (or look at it in 3D), floor by floor (web: renderBuild in js/app.js).
struct BuildView: View {
    @Environment(Store.self) private var store
    @Binding var control: Target?
    @State private var floorId = ""
    @State private var threeD = false
    @State private var selected: String?
    @State private var attach: WallRef?
    @State private var floorsOpen = false
    @State private var fitToken = 0

    var body: some View {
        let floors = store.sortedFloors
        let floor = floors.first { $0.id == floorId } ?? floors.first
        ZStack {
            if let floor {
                if threeD {
                    HouseSceneView(house: store.house, bulbs: store.bulbs, floorFilter: floor.id, selected: selected, fitToken: fitToken) { pick in
                        switch pick {
                        case .space(let id), .bulb(_, let id): selected = id
                        case .none: selected = nil
                        }
                    }.ignoresSafeArea()
                } else {
                    PlanView(floorId: floor.id, selected: $selected, fitToken: fitToken) { sid, wall in attach = WallRef(space: sid, wall: wall) }
                        .ignoresSafeArea()
                }
                if floor.spaces.isEmpty { emptyState }
            }
            VStack {
                HStack(spacing: 8) {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 2) {
                            ForEach(floors) { f in
                                Button(f.name) { floorId = f.id; selected = nil }
                                    .font(.subheadline.weight(.semibold)).lineLimit(1)
                                    .padding(.horizontal, 12).frame(height: 36)
                                    .foregroundStyle(f.id == floor?.id ? .white : Theme.text2)
                                    .background(f.id == floor?.id ? Color.white.opacity(0.18) : .clear, in: Capsule())
                                    .buttonStyle(.plain)
                            }
                            Button { floorsOpen = true } label: { Image(systemName: "square.3.layers.3d").frame(width: 36, height: 36) }
                                .buttonStyle(.plain).accessibilityLabel("Floors")
                        }.padding(4)
                    }
                    .glassCapsule()
                    Button { store.undo() } label: { Image(systemName: "arrow.uturn.backward").frame(width: 28, height: 28) }
                        .glassButton().buttonBorderShape(.circle).disabled(!store.canUndo).accessibilityLabel("Undo")
                    Button { threeD.toggle(); fitToken += 1 } label: { Image(systemName: threeD ? "square.grid.3x3" : "cube").frame(width: 28, height: 28) }
                        .glassButton().buttonBorderShape(.circle).accessibilityLabel(threeD ? "Plan" : "3D")
                }
                .padding(.horizontal, 10).padding(.top, 6)
                HStack {
                    Spacer()
                    if !store.saveText.isEmpty {
                        Text(store.saveText).font(.caption).foregroundStyle(Theme.text2).padding(.horizontal, 10).padding(.vertical, 5).glassCapsule()
                    }
                }.padding(.horizontal, 14)
                Spacer()
                HStack(spacing: 4) {
                    Button { addFree("room") } label: { Label("Room", systemImage: "plus") }
                    Button { addFree("stairs") } label: { Label("Stairs", systemImage: "stairs") }
                    Button { fitToken += 1 } label: { Image(systemName: "scope") }.accessibilityLabel("Fit")
                }
                .buttonStyle(.plain).font(.body.weight(.semibold))
                .padding(.horizontal, 18).frame(height: 50)
                .labelStyle(.titleAndIcon)
                .glassCapsule()
                .padding(.bottom, 10)
            }
        }
        .onAppear { if floorId.isEmpty || store.floorIndex(floorId) == nil { floorId = floors.first?.id ?? "" } }
        .onChange(of: store.house.floors.map(\.id)) { _, ids in if !ids.contains(floorId) { floorId = floors.first?.id ?? ""; selected = nil } }
        .sheet(isPresented: Binding(get: { selected != nil && attach == nil }, set: { if !$0 { selected = nil } })) {
            if let sid = selected {
                InspectorSheet(spaceId: sid, selected: $selected, attach: $attach, control: $control)
                    .presentationDetents([.fraction(0.44), .large])
                    .presentationBackgroundInteraction(.enabled(upThrough: .fraction(0.44)))
                    .presentationBackground(.ultraThinMaterial)
                    .presentationCornerRadius(38)
            }
        }
        .sheet(item: $attach) { ref in
            AttachSheet(ref: ref) { newId in attach = nil; selected = newId }
                .presentationDetents([.fraction(0.5)])
                .presentationBackground(.ultraThinMaterial)
        }
        .sheet(isPresented: $floorsOpen) { FloorsSheet(floorId: $floorId) }
    }

    private var emptyState: some View {
        VStack(spacing: 12) {
            Image(systemName: "square.split.bottomrightquarter").font(.system(size: 38)).foregroundStyle(Theme.on)
                .frame(width: 72, height: 72).background(Theme.on.opacity(0.14), in: RoundedRectangle(cornerRadius: 22))
            Text(store.house.floors.count > 1 ? "An empty floor" : "Start with one room").font(.title2.bold())
            Text("Then tap the yellow + on any wall to add the next room, stairs or a balcony there.")
                .multilineTextAlignment(.center).foregroundStyle(Theme.text2).padding(.horizontal, 40)
            if !store.house.floors.contains(where: { !$0.spaces.isEmpty }) {
                Button("Use an example house") { Task { await loadExample() } }.glassButton()
            }
        }
    }

    private func addFree(_ kind: String) {
        guard let fi = store.floorIndex(floorId) ?? store.house.floors.indices.first else { return }
        let f = store.house.floors[fi]
        let (w, d) = Kinds.defaultSize(kind)
        let right = f.spaces.isEmpty ? 0 : (f.spaces.map { $0.x + $0.w }.max()! + 0.6)
        let top = f.spaces.isEmpty ? 0 : f.spaces.map(\.y).min()!
        let s = Space(id: newID("s"), name: Kinds.niceName(kind), kind: kind, x: Geometry.snap(right), y: Geometry.snap(top), w: w, d: d,
                      dir: kind == "stairs" ? "n" : nil, openings: [])
        store.edit { $0.floors[fi].spaces.append(s) }
        if f.spaces.isEmpty { fitToken += 1 }
        selected = s.id
    }

    private func loadExample() async {
        do {
            let ex: House = try await API.shared.get("/static/example-house.json")
            store.edit { h in h.floors = ex.floors; h.fixtures = [] }
            floorId = ex.floors.first?.id ?? floorId
            fitToken += 1
        } catch { store.error = error.localizedDescription }
    }
}

struct WallRef: Identifiable, Hashable { var space: String; var wall: String; var id: String { space + wall } }

/// Number with − and + (hold to repeat is the system Stepper's own behaviour).
struct MetreStepper: View {
    var title: String
    var value: Double
    var range: ClosedRange<Double> = 0.6...40
    var step: Double = 0.1
    var unit = "m"
    var onChange: (Double) -> Void
    var body: some View {
        Stepper(value: Binding(get: { value }, set: { onChange(($0 * 100).rounded() / 100) }), in: range, step: step) {
            HStack { Text(title); Spacer(); Text(String(format: "%.2f %@", value, unit)).monospacedDigit().foregroundStyle(Theme.text2) }
        }
    }
}

// MARK: - Inspector

struct InspectorSheet: View {
    @Environment(Store.self) private var store
    let spaceId: String
    @Binding var selected: String?
    @Binding var attach: WallRef?
    @Binding var control: Target?
    @State private var wall = "n"
    @State private var name = ""
    @State private var placing: WallRef?
    @State private var confirmDelete = false

    var body: some View {
        if let hit = store.space(spaceId), let idx = store.spaceIndex(spaceId) {
            let floor = hit.0, s = hit.1
            let fi = idx.0, si = idx.1
            let fixtures = store.house.fixtures.filter { $0.space == s.id }
            let clash = Geometry.overlaps(floor, s)
            NavigationStack {
                Form {
                    Section {
                        TextField("Name", text: $name).font(.title3.bold())
                            .onSubmit { store.edit { $0.floors[fi].spaces[si].name = name.isEmpty ? Kinds.niceName(s.kind) : name } }
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 6) {
                                ForEach(Kinds.all, id: \.0) { k, n in
                                    Button(n) {
                                        store.edit { h in
                                            var sp = h.floors[fi].spaces[si]
                                            if sp.name == Kinds.niceName(sp.kind) { sp.name = Kinds.niceName(k) }
                                            sp.kind = k
                                            if k == "stairs" { sp.dir = sp.dir ?? "n"; sp.openings = [] } else { sp.dir = nil }
                                            h.floors[fi].spaces[si] = sp
                                        }
                                        name = store.house.floors[fi].spaces[si].name
                                    }
                                    .font(.subheadline.weight(.semibold)).padding(.horizontal, 12).frame(height: 32)
                                    .foregroundStyle(s.kind == k ? .black : .white)
                                    .background(s.kind == k ? Color.white.opacity(0.9) : Color.white.opacity(0.08), in: Capsule())
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        if !clash.isEmpty { Text("Overlaps \(clash.map(\.name).joined(separator: ", "))").font(.footnote).foregroundStyle(.orange) }
                    } header: { Text("\(floor.name) · \(String(format: "%.2f × %.2f m", s.w, s.d))") }

                    Section("Size") {
                        MetreStepper(title: "Width", value: s.w) { v in store.edit { $0.floors[fi].spaces[si].w = v; Self.clampOps(&$0, s.id) } }
                        MetreStepper(title: "Depth", value: s.d) { v in store.edit { $0.floors[fi].spaces[si].d = v; Self.clampOps(&$0, s.id) } }
                        if s.kind == "stairs" {
                            Picker("Goes up to the", selection: Binding(get: { s.dir ?? "n" }, set: { d in store.edit { $0.floors[fi].spaces[si].dir = d } })) {
                                ForEach(["n", "e", "s", "w"], id: \.self) { Text(Kinds.wallNames[$0]!).tag($0) }
                            }
                        }
                    }

                    if s.kind != "stairs" {
                        Section {
                            Picker("Wall", selection: $wall) { ForEach(["n", "e", "s", "w"], id: \.self) { Text(Kinds.wallNames[$0]!).tag($0) } }
                                .pickerStyle(.segmented)
                            let len = (wall == "n" || wall == "s") ? s.w : s.d
                            ForEach(s.openings.filter { $0.wall == wall }) { o in
                                VStack(alignment: .leading) {
                                    HStack {
                                        Label(o.kind == "window" ? "Window" : o.kind == "arch" ? "Opening" : "Door",
                                              systemImage: o.kind == "window" ? "window.vertical.open" : "door.left.hand.closed")
                                        Text(String(format: "%.1f m", o.width)).foregroundStyle(Theme.text2)
                                        Spacer()
                                        Button(role: .destructive) { store.edit { $0.floors[fi].spaces[si].openings.removeAll { $0.id == o.id } } } label: { Image(systemName: "trash") }
                                            .buttonStyle(.borderless)
                                    }
                                    liveSlider(value: o.at, range: 0...max(0.01, len - o.width)) { v in
                                        if let oi = store.house.floors[fi].spaces[si].openings.firstIndex(where: { $0.id == o.id }) { store.house.floors[fi].spaces[si].openings[oi].at = v }
                                    }
                                }
                            }
                            ForEach(fixtures.filter { $0.wall == wall }) { x in fixtureRow(x, len: len, floor: floor) }
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    Button { addOpening("door", s, fi, si) } label: { Label("Door", systemImage: "door.left.hand.closed") }
                                    Button { addOpening("window", s, fi, si) } label: { Label("Window", systemImage: "window.vertical.closed") }
                                    Button { addOpening("arch", s, fi, si) } label: { Label("Opening", systemImage: "rectangle.portrait") }
                                    Button { placing = WallRef(space: s.id, wall: wall) } label: { Label("Bulb", systemImage: "lightbulb") }
                                    Button { attach = WallRef(space: s.id, wall: wall) } label: { Label("Room here", systemImage: "plus") }
                                }.glassButton().controlSize(.small)
                            }
                        } header: { Text("Walls") }

                        Section("Ceiling") {
                            ForEach(fixtures.filter { $0.wall == "c" }) { x in fixtureRow(x, len: s.w, floor: floor) }
                            Button { placing = WallRef(space: s.id, wall: "c") } label: { Label("Hang a bulb from the ceiling", systemImage: "lightbulb") }
                        }
                    }

                    Section {
                        if !fixtures.isEmpty {
                            Button { control = Target(kind: .space, id: s.id, title: s.name, icon: Kinds.symbol(s.kind), meta: floor.name) } label: {
                                Label("Control lights", systemImage: "slider.horizontal.3")
                            }
                        }
                        Button("Delete \(s.name)", role: .destructive) { confirmDelete = true }
                    }
                }
                .scrollContentBackground(.hidden)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { selected = nil } } }
                .confirmationDialog("Delete \(s.name)? Its bulbs go back to Not placed.", isPresented: $confirmDelete, titleVisibility: .visible) {
                    Button("Delete", role: .destructive) {
                        selected = nil
                        store.edit { h in h.floors[fi].spaces.remove(at: si); h.fixtures.removeAll { $0.space == s.id } }
                    }
                }
                .sheet(item: $placing) { ref in PlaceBulbSheet(ref: ref) { if ref.wall != "c" { wall = ref.wall } } }
            }
            .onAppear { name = s.name }
            .onChange(of: spaceId) { _, _ in name = store.space(spaceId)?.1.name ?? "" }
        }
    }

    /// A slider that edits the house live and saves (with one undo step) when the finger lifts.
    private func liveSlider(value: Double, range: ClosedRange<Double>, set: @escaping (Double) -> Void) -> some View {
        Slider(value: Binding(get: { value }, set: { set(Geometry.snap($0)) }), in: range, onEditingChanged: { editing in
            if editing { store.snapshot() } else { store.changed() }
        })
    }

    @ViewBuilder
    private func fixtureRow(_ x: Fixture, len: Double, floor: Floor) -> some View {
        let b = store.bulbs.first { $0.id == x.bulb }
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Circle().fill(b?.state.isOn == true ? Color(rgb: LightColor.of(b!.state)) : Color.gray).frame(width: 14, height: 14)
                Text(b?.name ?? "Empty socket")
                Spacer()
                Button(role: .destructive) { store.edit { $0.fixtures.removeAll { $0.id == x.id } } } label: { Image(systemName: "trash") }.buttonStyle(.borderless)
            }
            HStack { Text("Along").font(.caption).foregroundStyle(Theme.text2).frame(width: 52, alignment: .leading)
                liveSlider(value: x.at, range: 0...max(0.01, len)) { v in if let i = store.house.fixtures.firstIndex(where: { $0.id == x.id }) { store.house.fixtures[i].at = v } } }
            if x.wall != "c" {
                HStack { Text("Height").font(.caption).foregroundStyle(Theme.text2).frame(width: 52, alignment: .leading)
                    liveSlider(value: x.h, range: 0.3...max(0.4, floor.height - 0.2)) { v in if let i = store.house.fixtures.firstIndex(where: { $0.id == x.id }) { store.house.fixtures[i].h = v } } }
            }
        }
    }

    private func addOpening(_ kind: String, _ s: Space, _ fi: Int, _ si: Int) {
        let len = (wall == "n" || wall == "s") ? s.w : s.d
        let width = min(kind == "door" ? 0.9 : 1.2, len - 0.2)
        let o = Opening(id: newID("o"), wall: wall, kind: kind, at: Geometry.snap((len - width) / 2), width: width,
                        height: kind == "window" ? 1.2 : 2.1, sill: kind == "window" ? 0.9 : 0)
        store.edit { $0.floors[fi].spaces[si].openings.append(o) }
    }

    static func clampOps(_ h: inout House, _ sid: String) {
        for fi in h.floors.indices {
            guard let si = h.floors[fi].spaces.firstIndex(where: { $0.id == sid }) else { continue }
            let s = h.floors[fi].spaces[si]
            for oi in h.floors[fi].spaces[si].openings.indices {
                var o = h.floors[fi].spaces[si].openings[oi]
                let len = (o.wall == "n" || o.wall == "s") ? s.w : s.d
                o.width = min(o.width, len - 0.1); o.at = max(0, min(o.at, max(0, len - o.width)))
                h.floors[fi].spaces[si].openings[oi] = o
            }
            for xi in h.fixtures.indices where h.fixtures[xi].space == sid {
                let w = h.fixtures[xi].wall
                let len = (w == "n" || w == "s" || w == "c") ? s.w : s.d
                h.fixtures[xi].at = max(0, min(h.fixtures[xi].at, len))
                if w == "c", let a2 = h.fixtures[xi].at2 { h.fixtures[xi].at2 = max(0, min(a2, s.d)) }
            }
        }
    }
}

// MARK: - Attach a room to a wall

struct AttachSheet: View {
    @Environment(Store.self) private var store
    let ref: WallRef
    var onAdded: (String) -> Void
    @State private var kind = "room"
    @State private var along = 3.5
    @State private var deep = 3.2

    var body: some View {
        if let hit = store.space(ref.space) {
            let s = hit.1
            let horizontal = ref.wall == "n" || ref.wall == "s"
            NavigationStack {
                Form {
                    Section {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 6) {
                                ForEach(Kinds.all, id: \.0) { k, n in
                                    Button(n) { pick(k, s, horizontal) }
                                        .font(.subheadline.weight(.semibold)).padding(.horizontal, 12).frame(height: 32)
                                        .foregroundStyle(kind == k ? .black : .white)
                                        .background(kind == k ? Color.white.opacity(0.9) : Color.white.opacity(0.08), in: Capsule())
                                        .buttonStyle(.plain)
                                }
                            }
                        }
                        MetreStepper(title: horizontal ? "Width (along the wall)" : "Depth (along the wall)", value: along) { along = $0 }
                        MetreStepper(title: horizontal ? "Depth" : "Width", value: deep) { deep = $0 }
                    } footer: { Text("Added to the \(Kinds.wallNames[ref.wall]!.lowercased()) wall of \(s.name), with a doorway through.") }
                    Section {
                        Button { add(s, horizontal) } label: { Label("Add \(Kinds.name(kind).lowercased())", systemImage: "plus").frame(maxWidth: .infinity) }
                            .glassButton(prominent: true).controlSize(.large)
                            .listRowBackground(Color.clear)
                    }
                }
                .navigationTitle("Add to the \(Kinds.wallNames[ref.wall]!.lowercased()) wall").navigationBarTitleDisplayMode(.inline)
            }
        }
    }

    private func pick(_ k: String, _ s: Space, _ horizontal: Bool) {
        kind = k
        let (w, d) = Kinds.defaultSize(k)
        along = horizontal ? w : d; deep = horizontal ? d : w
        if k == "balcony" || k == "hall" { along = horizontal ? s.w : s.d }
    }

    private func add(_ s: Space, _ horizontal: Bool) {
        guard let idx = store.spaceIndex(s.id) else { return }
        let w = horizontal ? along : deep, d = horizontal ? deep : along
        let ns = Geometry.attach(s, wall: ref.wall, w: w, d: d, kind: kind, id: newID("s"), openId: newID("o"))
        store.edit { $0.floors[idx.0].spaces.append(ns) }
        let clash = Geometry.overlaps(store.house.floors[idx.0], ns)
        if !clash.isEmpty { store.error = "Overlaps \(clash.map(\.name).joined(separator: ", ")): drag it into place" }
        onAdded(ns.id)
    }
}

// MARK: - Put a bulb on a wall

struct PlaceBulbSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let ref: WallRef
    var onPlaced: () -> Void
    @State private var adding = false

    var body: some View {
        let placed = Set(store.house.fixtures.compactMap(\.bulb))
        let bulbs = store.bulbs.sorted { (placed.contains($0.id) ? 1 : 0) < (placed.contains($1.id) ? 1 : 0) }
        NavigationStack {
            List {
                Section {
                    ForEach(bulbs) { b in
                        Button { place(b.id) } label: {
                            VStack(alignment: .leading) {
                                Text(b.name).foregroundStyle(.white)
                                Text(placed.contains(b.id) ? "Now in \(b.room) · moves here" : "Not placed").font(.footnote).foregroundStyle(Theme.text2)
                            }
                        }
                    }
                    Button { adding = true } label: { Label("Add a new bulb", systemImage: "plus") }
                }
            }
            .navigationTitle("Which bulb?").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .sheet(isPresented: $adding) { AddBulbFlow(preselectSpace: ref.space) }
        }
        .presentationDetents([.medium, .large])
    }

    private func place(_ bulb: String) {
        guard let hit = store.space(ref.space) else { return }
        let f = hit.0, s = hit.1
        let len = (ref.wall == "n" || ref.wall == "s" || ref.wall == "c") ? s.w : s.d
        let x = Fixture(id: newID("x"), bulb: bulb, floor: f.id, space: s.id, wall: ref.wall, at: Geometry.snap(len / 2),
                        at2: ref.wall == "c" ? Geometry.snap(s.d / 2) : nil, h: ref.wall == "c" ? f.height - 0.2 : 1.8)
        store.edit { h in h.fixtures.removeAll { $0.bulb == bulb }; h.fixtures.append(x) }
        onPlaced(); dismiss()
    }
}

// MARK: - Floors

struct FloorsSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @Binding var floorId: String
    @State private var deleting: Floor?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach(Array(store.sortedFloors.reversed())) { f in
                        if let fi = store.floorIndex(f.id) {
                            VStack(alignment: .leading) {
                                TextField("Name", text: Binding(get: { f.name }, set: { v in store.editLive { $0.floors[fi].name = v } }))
                                    .font(.headline).onSubmit { store.changed() }
                                MetreStepper(title: "Ceiling height", value: f.height, range: 2.2...6) { v in store.edit { $0.floors[fi].height = v } }
                            }
                            .swipeActions { if store.house.floors.count > 1 { Button("Delete", role: .destructive) { deleting = f } } }
                        }
                    }
                } header: { Text("Top to bottom") } footer: { Text("Swipe a floor to delete it.") }
                Section {
                    Button { add(above: true) } label: { Label("Add a floor above", systemImage: "plus") }
                    Button { add(above: false) } label: { Label("Add a floor below", systemImage: "plus") }
                }
            }
            .navigationTitle("Floors").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { store.changed(); dismiss() } } }
            .confirmationDialog("Delete \(deleting?.name ?? "") and its rooms?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible) {
                Button("Delete", role: .destructive) {
                    guard let f = deleting else { return }
                    store.edit { h in h.floors.removeAll { $0.id == f.id }; h.fixtures.removeAll { $0.floor == f.id } }
                    if floorId == f.id { floorId = store.sortedFloors.first?.id ?? "" }
                    deleting = nil
                }
            }
        }
    }

    private func add(above: Bool) {
        let levels = store.house.floors.map(\.level)
        let lv = above ? (levels.max() ?? 0) + 1 : (levels.min() ?? 0) - 1
        let names = [-1: "Basement", 0: "Ground floor", 1: "First floor", 2: "Second floor", 3: "Third floor"]
        let f = Floor(id: newID("f"), name: names[lv] ?? "Floor \(lv)", level: lv, height: 2.9, spaces: [])
        store.edit { $0.floors.append(f) }
        floorId = f.id
        dismiss()
    }
}
