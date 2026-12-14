import SwiftUI

@main
struct LightsApp: App {
    @State private var store = Store()
    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(store)
                .task { store.start() }
        }
    }
}

enum AppTab: String { case home, lights, groups, build, settings }

struct RootView: View {
    @Environment(Store.self) private var store
    @State private var tab: AppTab = {
        let args = ProcessInfo.processInfo.arguments
        if let i = args.firstIndex(of: "-LightsTab"), i + 1 < args.count, let t = AppTab(rawValue: args[i + 1]) { return t }
        return AppTab(rawValue: UserDefaults.standard.string(forKey: "lights.tab") ?? "") ?? .home
    }()
    @State private var control: Target?
    @AppStorage("lights.theme") private var theme = "system"
    @AppStorage("lights.accent") private var accent = "yellow"
    @AppStorage("lights.accentCustom") private var accentCustom = "#FF9F0A"

    var body: some View {
        ZStack {
            AmbientBackground(colors: store.bulbs.filter { $0.state.isOn }.prefix(4).map { Color(rgb: LightColor.of($0.state)) })
            TabView(selection: $tab) {
                Tab("Home", systemImage: "house.fill", value: AppTab.home) { HomeView(control: $control) }
                Tab("Lights", systemImage: "lightbulb.fill", value: AppTab.lights) { LightsView(control: $control) }
                Tab("Groups", systemImage: "circle.grid.2x1.fill", value: AppTab.groups) { GroupsView(control: $control) }
                Tab("Build", systemImage: "building.2.fill", value: AppTab.build) { BuildView(control: $control) }
                Tab("Settings", systemImage: "gearshape.fill", value: AppTab.settings) { SettingsView() }
            }
            .onChange(of: tab) { _, t in UserDefaults.standard.set(t.rawValue, forKey: "lights.tab") }
            // a new accent redraws every screen (the tab you're on stays)
            .id(accent + accentCustom)
        }
        .tint(Theme.on)
        .preferredColorScheme(theme == "light" ? .light : theme == "dark" ? .dark : nil)
        .sheet(item: $control) { ControlSheet(target: $0) }
        .fullScreenCover(isPresented: Binding(get: { store.needsSetup }, set: { store.needsSetup = $0 })) { ConnectView() }
        .overlay(alignment: .top) {
            if let e = store.error {
                Text(e).font(.footnote.weight(.semibold)).padding(.horizontal, 14).padding(.vertical, 7)
                    .glassCapsule(tint: .red.opacity(0.3)).padding(.top, 4)
                    .onTapGesture { store.error = nil }
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .animation(.snappy, value: store.error)
    }
}

// MARK: - Home: the 3D house

struct HomeView: View {
    @Environment(Store.self) private var store
    @Binding var control: Target?
    @AppStorage("lights.floor") private var floorFilter = ""
    @State private var fitToken = 0
    @State private var showHint = true
    @State private var goBuild = false

    var body: some View {
        let floors = store.sortedFloors
        let empty = !floors.contains { !$0.spaces.isEmpty }
        ZStack {
            if store.houseLoaded && !empty {
                HouseSceneView(house: store.house, bulbs: store.bulbs, floorFilter: floorFilter.isEmpty ? nil : floorFilter,
                               selected: nil, fitToken: fitToken) { pick in
                    switch pick {
                    case .bulb(let id, _): if let b = store.bulbs.first(where: { $0.id == id }) { control = Target(kind: .bulb, id: id, title: b.name) }
                    case .space(let id): if let hit = store.space(id) { control = Target(kind: .space, id: id, title: hit.1.name, icon: Kinds.symbol(hit.1.kind), meta: hit.0.name) }
                    case .none: break
                    }
                }
                .ignoresSafeArea()
            } else if store.houseLoaded {
                ContentUnavailableView {
                    Label("Build your home", systemImage: "building.2")
                } description: {
                    Text("Draw your rooms, then put each bulb on its wall. Tap a light in 3D to change it.")
                } actions: {
                    Text("Open the Build tab to start").foregroundStyle(Theme.on)
                }
            }
            VStack(spacing: 0) {
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Home").font(.system(size: 26, weight: .bold))
                        Text(subtitle).font(.subheadline).foregroundStyle(Theme.text2)
                    }
                    .padding(.horizontal, 16).padding(.vertical, 10).glass(26)
                    Spacer()
                    if floors.count > 1 {
                        HStack(spacing: 2) {
                            ForEach([("", "All")] + floors.map { ($0.id, $0.name.replacingOccurrences(of: " floor", with: "")) }, id: \.0) { id, name in
                                Button(name) { withAnimation { floorFilter = id } }
                                    .font(.subheadline.weight(.semibold))
                                    .padding(.horizontal, 12).frame(height: 36)
                                    .foregroundStyle(floorFilter == id ? Color.primary : Theme.text2)
                                    .background(floorFilter == id ? Theme.fill : .clear, in: Capsule())
                                    .buttonStyle(.plain)
                            }
                        }.padding(4).glassCapsule()
                    }
                }
                .padding(.horizontal, 12).padding(.top, 6)
                if showHint && !empty && store.houseLoaded {
                    Text("Tap a light or a room").font(.footnote).foregroundStyle(Theme.text2)
                        .padding(.horizontal, 12).padding(.vertical, 6).glassCapsule().padding(.top, 14)
                        .task { try? await Task.sleep(nanoseconds: 3_500_000_000); withAnimation { showHint = false } }
                }
                Spacer()
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) { strip }.padding(.horizontal, 14).padding(.vertical, 6)
                }
                .scrollTargetBehavior(.viewAligned)
                .padding(.bottom, 8)
            }
        }
        .onTapGesture(count: 2) { fitToken += 1 }
    }

    private var subtitle: String {
        let on = store.bulbs.filter { $0.state.isOn }.count
        if store.bulbs.isEmpty { return "No lights yet" }
        return on > 0 ? "\(on) light\(on > 1 ? "s" : "") on" : "All off"
    }

    @ViewBuilder private var strip: some View {
        let all = Target(kind: .all, id: nil, title: "Everything", icon: "power")
        let allOn = Summary(store.bulbs).on
        LightTile(title: allOn ? "Turn all off" : "Turn all on", symbol: "power", bulbs: store.bulbs, status: "\(store.bulbs.count) lights", floating: true,
                  onToggle: { store.toggle(all) }, onOpen: { store.toggle(all) }).frame(width: 168)
        ForEach(store.groups) { g in
            let t = Target(kind: .group, id: g.id, title: g.name, icon: GroupIcons.symbol(g.icon))
            LightTile(title: g.name, symbol: GroupIcons.symbol(g.icon), bulbs: store.bulbs(for: t), floating: true, onToggle: { store.toggle(t) }, onOpen: { control = t }).frame(width: 168)
        }
        ForEach(store.sortedFloors.filter { floorFilter.isEmpty || $0.id == floorFilter }) { f in
            ForEach(f.spaces) { s in
                let t = Target(kind: .space, id: s.id, title: s.name, icon: Kinds.symbol(s.kind), meta: f.name)
                let bs = store.bulbs(for: t)
                if !bs.isEmpty {
                    LightTile(title: s.name, symbol: Kinds.symbol(s.kind), bulbs: bs, floating: true, onToggle: { store.toggle(t) }, onOpen: { control = t }).frame(width: 168)
                }
            }
        }
    }
}

// MARK: - Lights

struct LightsView: View {
    @Environment(Store.self) private var store
    @Binding var control: Target?
    @State private var adding = false
    private let cols = [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)]

    var body: some View {
        NavigationStack {
            ScrollView {
                if store.bulbs.isEmpty {
                    ContentUnavailableView {
                        Label("No lights yet", systemImage: "lightbulb")
                    } description: { Text("Switch a new bulb on, then add it here.") } actions: {
                        Button { adding = true } label: { Label("Add bulb", systemImage: "plus") }.glassButton(prominent: true)
                    }.padding(.top, 80)
                }
                LazyVStack(alignment: .leading, spacing: 0) {
                    let placed = Set(store.house.fixtures.compactMap(\.bulb))
                    ForEach(store.sortedFloors) { f in
                        let rooms = f.spaces.filter { !store.bulbs(for: Target(kind: .space, id: $0.id, title: "")).isEmpty }
                        if !rooms.isEmpty && store.house.floors.count > 1 {
                            Text(f.name.uppercased()).font(.footnote).foregroundStyle(Theme.text2).padding(.top, 22).padding(.horizontal, 4)
                        }
                        ForEach(rooms) { s in
                            let t = Target(kind: .space, id: s.id, title: s.name, icon: Kinds.symbol(s.kind), meta: f.name)
                            let bs = store.bulbs(for: t)
                            HStack {
                                Text(s.name).font(.title2.bold())
                                Spacer()
                                Toggle(s.name, isOn: Binding(get: { Summary(bs).on }, set: { store.send(t, ["state": $0 ? "ON" : "OFF"]) }))
                                    .labelsHidden().tint(.green)
                            }.padding(.top, 22).padding(.bottom, 10).padding(.horizontal, 4)
                            LazyVGrid(columns: cols, spacing: 10) { ForEach(bs) { tile($0) } }
                        }
                    }
                    let loose = store.bulbs.filter { !placed.contains($0.id) }
                    if !loose.isEmpty {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Not placed yet").font(.title2.bold())
                            Text("Put them on a wall in Build").font(.subheadline).foregroundStyle(Theme.text2)
                        }.padding(.top, 22).padding(.bottom, 10).padding(.horizontal, 4)
                        LazyVGrid(columns: cols, spacing: 10) { ForEach(loose) { tile($0) } }
                    }
                }
                .padding(.horizontal, 18).padding(.bottom, 30)
            }
            .navigationTitle("Lights")
            .toolbar { ToolbarItem(placement: .primaryAction) { Button { adding = true } label: { Image(systemName: "plus") }.accessibilityLabel("Add bulb") } }
            .refreshable { await store.refresh() }
            .scrollContentBackground(.hidden)
            .background { StoreAmbient() }
            .sheet(isPresented: $adding) { AddBulbFlow() }
        }
    }

    private func tile(_ b: Bulb) -> some View {
        let t = Target(kind: .bulb, id: b.id, title: b.name)
        return LightTile(title: b.name, symbol: "lightbulb.fill", bulbs: [b], onToggle: { store.toggle(t) }, onOpen: { control = t })
    }
}

// MARK: - Groups

struct GroupsView: View {
    @Environment(Store.self) private var store
    @Binding var control: Target?
    @State private var editing = false

    var body: some View {
        NavigationStack {
            ScrollView {
                if store.groups.isEmpty {
                    ContentUnavailableView {
                        Label("Make a group", systemImage: "circle.grid.2x1")
                    } description: { Text("Pick two or more bulbs. Change the group's colour and every bulb in it follows.") } actions: {
                        Button { editing = true } label: { Label("New group", systemImage: "plus") }.glassButton(prominent: true).disabled(store.bulbs.count < 2)
                    }.padding(.top, 80)
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 160), spacing: 10)], spacing: 10) {
                    ForEach(store.groups) { g in card(g) }
                }.padding(.horizontal, 18)
            }
            .navigationTitle("Groups")
            .background { StoreAmbient() }
            .toolbar { ToolbarItem(placement: .primaryAction) { Button { editing = true } label: { Image(systemName: "plus") }.accessibilityLabel("New group") } }
            .sheet(isPresented: $editing) { GroupEditor(group: nil) }
        }
    }

    private func card(_ g: LightGroup) -> some View {
        let t = Target(kind: .group, id: g.id, title: g.name, icon: GroupIcons.symbol(g.icon))
        let bs = store.bulbs(for: t), s = Summary(bs)
        let cols = bs.filter { $0.state.isOn }.map { Color(rgb: LightColor.of($0.state)) }
        return VStack(alignment: .leading) {
            HStack(alignment: .top) {
                GlowIcon(symbol: GroupIcons.symbol(g.icon), on: s.on, color: cols.first ?? Theme.on)
                Spacer()
                HStack(spacing: 4) {
                    ForEach(bs.prefix(6)) { b in Circle().fill(b.state.isOn ? Color(rgb: LightColor.of(b.state)) : Theme.fill).frame(width: 10, height: 10) }
                }
            }
            Spacer(minLength: 34)
            Text(g.name).font(.headline)
            Text("\(bs.count) bulbs · \(s.on ? (s.isScene ? s.lead.effect : (s.lead.effect == "music" ? "Music" : "\(s.percent)%")) : "Off")").font(.subheadline).foregroundStyle(Theme.text2)
        }
        .padding(18)
        .frame(maxWidth: .infinity, minHeight: 160, alignment: .leading)
        .background {
            ZStack {
                Theme.surface
                if let c = cols.first { RadialGradient(colors: [c.opacity(0.55), .clear], center: .topLeading, startRadius: 0, endRadius: 180) }
                if cols.count > 1 { RadialGradient(colors: [cols[1].opacity(0.5), .clear], center: .bottomTrailing, startRadius: 0, endRadius: 180) }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: 26))
        .onTapGesture { store.toggle(t) }
        .onLongPressGesture(minimumDuration: 0.4) { control = t }
    }
}

/// Each tab paints its own backdrop (the tab view draws an opaque system background over anything behind it in light mode).
struct StoreAmbient: View {
    @Environment(Store.self) private var store
    var body: some View {
        AmbientBackground(colors: store.bulbs.filter { $0.state.isOn }.prefix(4).map { Color(rgb: LightColor.of($0.state)) }).ignoresSafeArea()
    }
}
