import SwiftUI

/// Rename or remove a bulb.
struct BulbEditor: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let bulb: Bulb
    var onRemoved: () -> Void = {}
    @State private var name = ""
    @State private var confirm = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section { TextField("Name", text: $name) } header: { Text("Name") } footer: {
                    Text("Move it to another room or wall in Build: select the room, then Bulb.")
                }
                Section("Bulb") {
                    LabeledContent("Address", value: bulb.address ?? "?").font(.footnote.monospaced())
                    LabeledContent("Room", value: bulb.room)
                    LabeledContent("Status", value: bulb.connected ? "Connected" : "Not reachable")
                }
                Section { Button("Remove bulb", role: .destructive) { confirm = true } }
                if let error { Section { Text(error).foregroundStyle(.red) } }
            }
            .navigationTitle(bulb.name).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        Task {
                            do { try await API.shared.fire("PATCH", "/api/bulbs/\(bulb.id)", ["name": name]); await store.refresh(); dismiss() }
                            catch { self.error = error.localizedDescription }
                        }
                    }
                }
            }
            .confirmationDialog("Remove \(bulb.name)? You can add it again later.", isPresented: $confirm, titleVisibility: .visible) {
                Button("Remove", role: .destructive) {
                    Task {
                        do {
                            try await API.shared.fire("DELETE", "/api/bulbs/\(bulb.id)")
                            store.houseLoaded = false
                            await store.refresh(); dismiss(); onRemoved()
                        } catch { self.error = error.localizedDescription }
                    }
                }
            }
            .onAppear { name = bulb.name }
        }
        .presentationDetents([.medium, .large])
    }
}

/// Make or change a group: a name, an icon and any bulbs.
struct GroupEditor: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    var group: LightGroup?
    @State private var name = ""
    @State private var icon = "bulb"
    @State private var chosen: Set<String> = []
    @State private var confirmDelete = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("Name") { TextField("Movie night, Desk pair…", text: $name) }
                Section("Icon") {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 10) {
                            ForEach(GroupIcons.all, id: \.self) { i in
                                Button { icon = i } label: {
                                    Image(systemName: GroupIcons.symbol(i)).font(.title3)
                                        .frame(width: 44, height: 44)
                                        .foregroundStyle(icon == i ? Accent.onAccent : Color.primary)
                                        .background(icon == i ? Theme.on : Theme.fill, in: Circle())
                                }.buttonStyle(.plain).accessibilityLabel(i)
                            }
                        }.padding(.vertical, 4)
                    }
                }
                Section {
                    ForEach(store.bulbs) { b in
                        Button {
                            if chosen.contains(b.id) { chosen.remove(b.id) } else { chosen.insert(b.id) }
                        } label: {
                            HStack {
                                Image(systemName: chosen.contains(b.id) ? "checkmark.circle.fill" : "circle")
                                    .foregroundStyle(chosen.contains(b.id) ? Color.blue : Theme.text3).font(.title3)
                                VStack(alignment: .leading) { Text(b.name).foregroundStyle(Color.primary); Text(b.room).font(.footnote).foregroundStyle(Theme.text2) }
                            }
                        }
                    }
                } header: { Text("Bulbs") } footer: { Text("Change the group's colour once and every bulb in it follows.") }
                if group != nil { Section { Button("Delete group", role: .destructive) { confirmDelete = true } } }
                if let error { Section { Text(error).foregroundStyle(.red) } }
            }
            .navigationTitle(group == nil ? "New group" : "Edit group").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(group == nil ? "Create" : "Save") { save() }.disabled(chosen.isEmpty) }
            }
            .confirmationDialog("Delete \(group?.name ?? "")? The bulbs stay.", isPresented: $confirmDelete, titleVisibility: .visible) {
                Button("Delete", role: .destructive) {
                    Task {
                        do { try await API.shared.fire("DELETE", "/api/groups/\(group!.id)"); await store.refresh(); dismiss() }
                        catch { self.error = error.localizedDescription }
                    }
                }
            }
            .onAppear { name = group?.name ?? ""; icon = group?.icon ?? "bulb"; chosen = Set(group?.bulbs ?? []) }
        }
    }

    private func save() {
        let body: [String: Any] = ["name": name.trimmingCharacters(in: .whitespaces).isEmpty ? "Group" : name, "icon": icon,
                                   "bulbs": store.bulbs.map(\.id).filter { chosen.contains($0) }]
        Task {
            do {
                if let group { try await API.shared.fire("PATCH", "/api/groups/\(group.id)", body) }
                else { try await API.shared.fire("POST", "/api/groups", body) }
                await store.refresh(); dismiss()
            } catch { self.error = error.localizedDescription }
        }
    }
}

/// Add a bulb: scan, tap one, it blinks, name it and pick its room.
struct AddBulbFlow: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    var preselectSpace: String?
    @State private var result: ScanResult?
    @State private var scanning = false
    @State private var showAll = false
    @State private var picked: ScanDevice?

    var body: some View {
        NavigationStack {
            List {
                if scanning {
                    Section { HStack { Spacer(); VStack(spacing: 12) { ProgressView(); Text("Looking for bulbs nearby…").foregroundStyle(Theme.text2) }; Spacer() }.padding(.vertical, 30) }
                } else if let r = result {
                    if let e = r.error { Section { Text(e).font(.footnote).foregroundStyle(Theme.text2) } }
                    if r.matching == false && !showAll && !r.devices.isEmpty {
                        Section { Text("The bulb's fingerprint isn't set yet, so every named Bluetooth device shows. The bulb is usually the closest (most bars).").font(.footnote).foregroundStyle(Theme.text2) }
                    }
                    Section {
                        if r.devices.isEmpty { Text("No bulbs in range").foregroundStyle(Theme.text2) }
                        ForEach(r.devices) { d in
                            Button { picked = d } label: {
                                HStack {
                                    Image(systemName: "dot.radiowaves.left.and.right").foregroundStyle(Theme.text2)
                                    VStack(alignment: .leading, spacing: 2) {
                                        HStack(spacing: 6) {
                                            Text(d.name.isEmpty ? "Unnamed device" : d.name).foregroundStyle(Color.primary)
                                            if d.likely { Text(d.demo == true ? "DEMO" : "BULB").font(.caption2.bold()).padding(.horizontal, 6).padding(.vertical, 2)
                                                .background(Theme.on.opacity(0.18), in: Capsule()).foregroundStyle(Theme.on) }
                                        }
                                        Text(d.address).font(.caption.monospaced()).foregroundStyle(Theme.text2)
                                    }
                                    Spacer()
                                    Image(systemName: "cellularbars", variableValue: signal(d.rssi)).foregroundStyle(Color.primary)
                                }
                            }
                        }
                    } footer: { Text("Tap one. It blinks so you know it's the right bulb.") }
                }
            }
            .navigationTitle("Add a bulb").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .primaryAction) {
                    Menu { Button("Scan again") { Task { await scan() } }; Toggle("Show all devices", isOn: $showAll) } label: { Image(systemName: "ellipsis.circle") }
                }
            }
            .navigationDestination(item: $picked) { d in ConfirmBulb(device: d, preselectSpace: preselectSpace) { dismiss() } }
            .task { await scan() }
            .onChange(of: showAll) { _, _ in Task { await scan() } }
        }
    }

    private func signal(_ rssi: Int?) -> Double {
        guard let r = rssi else { return 0.25 }
        return r > -60 ? 1 : r > -70 ? 0.75 : r > -82 ? 0.5 : 0.25
    }

    private func scan() async {
        scanning = true
        defer { scanning = false }
        do { result = try await API.shared.send("POST", "/api/scan", ["show_all": showAll]) }
        catch { result = ScanResult(devices: [], error: error.localizedDescription, matching: nil) }
    }
}

struct ConfirmBulb: View {
    @Environment(Store.self) private var store
    let device: ScanDevice
    var preselectSpace: String?
    var onDone: () -> Void
    @State private var name = ""
    @State private var space = ""
    @State private var note: String?
    @State private var blinking = true
    @State private var error: String?

    var body: some View {
        Form {
            Section {
                if blinking { HStack { ProgressView(); Text("Blinking… watch your lights").foregroundStyle(Theme.text2) } }
                else { Text(note ?? "Did it blink? If another light blinked, go back.").foregroundStyle(Theme.text2) }
                Button("Blink again") { Task { await blink() } }
            }
            Section("Name") { TextField("Ceiling, Desk lamp…", text: $name) }
            Section("Room") {
                Picker("Room", selection: $space) {
                    Text("Decide later").tag("")
                    ForEach(store.sortedFloors) { f in
                        ForEach(f.spaces.filter { $0.kind != "stairs" }) { s in
                            Text(store.house.floors.count > 1 ? "\(s.name) · \(f.name)" : s.name).tag(s.id)
                        }
                    }
                }.pickerStyle(.inline).labelsHidden()
            }
            if let error { Section { Text(error).foregroundStyle(.red) } }
        }
        .navigationTitle("Did it blink?")
        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Add") { add() } } }
        .task { space = preselectSpace ?? ""; await blink() }
    }

    private func blink() async {
        blinking = true
        do {
            let r: IdentifyResult = try await API.shared.send("POST", "/api/identify", ["address": device.address])
            note = r.mock == true ? "Demo bulb: the blink shows in Frame's log." : nil
        } catch { note = error.localizedDescription }
        blinking = false
    }

    private func add() {
        let nm = name.trimmingCharacters(in: .whitespaces).isEmpty ? "Bulb \(store.bulbs.count + 1)" : name
        var body: [String: Any] = ["address": device.address, "name": nm]
        if !space.isEmpty { body["space"] = space }
        Task {
            do { try await API.shared.fire("POST", "/api/bulbs", body); store.houseLoaded = false; await store.refresh(); onDone() }
            catch { self.error = error.localizedDescription }
        }
    }
}
