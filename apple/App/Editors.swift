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
                        Section { Text("Philips WiZ bulbs on your Wi-Fi show here. A new one? Set it up once in the WiZ app, then scan again.").font(.footnote).foregroundStyle(Theme.text2) }
                    }
                    Section {
                        if r.devices.isEmpty { Text("No bulbs found").foregroundStyle(Theme.text2) }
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
                Section {
                    NavigationLink { AddGoogleBulb(preselectSpace: preselectSpace) { dismiss() } } label: {
                        SettingsLabel(title: "A light in Google Home", symbol: "link", color: Color(hex: "#4285F4"))
                    }
                } footer: { Text("For bulbs Frame can't reach, like Crompton.") }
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


/// A bulb only Google Home can reach (like Crompton): Frame sends Google sentences through Home Assistant.
struct AddGoogleBulb: View {
    @Environment(Store.self) private var store
    var preselectSpace: String?
    var onDone: () -> Void
    @State private var googleName = ""
    @State private var name = ""
    @State private var space = ""
    @State private var error: String?
    @State private var adding = false

    var body: some View {
        Form {
            if store.status?.google?.linked != true {
                Section {
                    Text("Link Google Home first. Frame reaches Google through Home Assistant on Frame and its Google Assistant SDK integration.")
                        .foregroundStyle(Theme.text2)
                    NavigationLink("Link Google Home") { GoogleLinkView() }
                }
            } else {
                Section {
                    TextField("Crompton bulb", text: $googleName).textInputAutocapitalization(.never).autocorrectionDisabled()
                } header: { Text("Its name in Google Home") } footer: { Text("Exactly as the Google Home app shows it.") }
                Section("Name here (optional)") { TextField("Same as in Google Home", text: $name) }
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
                Section { Text("On, off, brightness, colour and white work. No scenes or music sync.").font(.footnote).foregroundStyle(Theme.text2) }
                if let error { Section { Text(error).foregroundStyle(.red) } }
            }
        }
        .navigationTitle("Google Home light")
        .toolbar {
            if store.status?.google?.linked == true {
                ToolbarItem(placement: .confirmationAction) { Button("Add") { add() }.disabled(adding) }
            }
        }
        .task { space = preselectSpace ?? "" }
    }

    private func add() {
        let gn = googleName.trimmingCharacters(in: .whitespaces)
        guard !gn.isEmpty else { error = "Type the light's name exactly as Google Home shows it."; return }
        let nm = name.trimmingCharacters(in: .whitespaces)
        adding = true
        Task {
            defer { adding = false }
            do {
                _ = try await API.shared.addGoogleBulb(googleName: gn, name: nm.isEmpty ? gn : nm, space: space.isEmpty ? nil : space)
                store.houseLoaded = false; await store.refresh(); onDone()
            } catch { self.error = error.localizedDescription }
        }
    }
}

/// Settings › Google Home: where Home Assistant is, and its access token (web: openGoogle in js/app.js).
struct GoogleLinkView: View {
    @Environment(Store.self) private var store
    @State private var link: GoogleLink?
    @State private var url = "http://localhost:8123"
    @State private var token = ""
    @State private var busy = false
    @State private var message: String?

    var body: some View {
        Form {
            Section {
                HStack {
                    Text("Status")
                    Spacer()
                    Text(statusText).foregroundStyle(link?.ok == true ? Color.green : link?.linked == true ? Color.orange : Theme.text2)
                        .multilineTextAlignment(.trailing)
                }
            } footer: {
                Text("For lights Frame can't reach (like Crompton). Frame asks Home Assistant to tell Google, as if you'd said it.")
            }
            Section {
                TextField("http://localhost:8123", text: $url).textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
            } header: { Text("Home Assistant address") }
            Section {
                SecureField(link?.linked == true ? "Saved. Paste a new one to replace it" : "Paste the token", text: $token)
            } header: { Text("Access token") } footer: {
                Text("1. In Home Assistant: Add Integration › Google Assistant SDK.\n2. Your profile › Security › Long-lived access tokens › Create token.\n3. Paste it here.")
            }
            Section {
                Button(link?.linked == true ? "Save and test" : "Link") { save() }.disabled(busy)
                if link?.linked == true, link?.demo != true { Button("Unlink", role: .destructive) { unlink() }.disabled(busy) }
            }
            if let message { Section { Text(message).font(.footnote) } }
        }
        .navigationTitle("Google Home")
        .task { await load() }
    }

    private var statusText: String {
        guard let l = link else { return "…" }
        if l.demo == true { return "Demo: pretend link" }
        if !l.linked { return "Not linked" }
        return l.ok == true ? "Linked and working" : (l.error ?? "Linked, not checked")
    }

    private func load() async {
        do { let l = try await API.shared.google(); link = l; if let u = l.url { url = u } }
        catch { message = error.localizedDescription }
    }
    private func save() {
        busy = true
        Task {
            defer { busy = false }
            do {
                let l = try await API.shared.linkGoogle(url: url.trimmingCharacters(in: .whitespaces), token: token.trimmingCharacters(in: .whitespaces))
                link = l; token = ""
                message = l.ok == true ? "Google Home linked." : (l.error ?? "Saved, but the test failed.")
                await store.refresh()
            } catch { message = error.localizedDescription }
        }
    }
    private func unlink() {
        busy = true
        Task {
            defer { busy = false }
            do { link = try await API.shared.unlinkGoogle(); message = "Unlinked."; await store.refresh() }
            catch { message = error.localizedDescription }
        }
    }
}
