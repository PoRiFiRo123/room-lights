import SwiftUI

// Timed schedules and Away mode. Reached from Settings. Mirrors the web app's Schedules sheet.

private let DAY_NAMES = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]

private func daysLabel(_ days: [Int]) -> String {
    if days.isEmpty { return "Every day" }
    if days == [0, 1, 2, 3, 4] { return "Weekdays" }
    if days == [5, 6] { return "Weekends" }
    return days.map { DAY_NAMES[$0] }.joined(separator: " ")
}

private func parseTime(_ s: String) -> Date {
    let p = s.split(separator: ":")
    var c = DateComponents(); c.hour = Int(p.first ?? "0") ?? 0; c.minute = Int(p.last ?? "0") ?? 0
    return Calendar.current.date(from: c) ?? Date()
}
private func fmtTime(_ d: Date) -> String {
    let c = Calendar.current.dateComponents([.hour, .minute], from: d)
    return String(format: "%02d:%02d", c.hour ?? 0, c.minute ?? 0)
}

struct SchedulesView: View {
    @Environment(Store.self) private var store
    @State private var editing: Schedule?
    @State private var adding = false
    @State private var error: String?

    private func targetName(_ t: SchedTarget) -> String {
        switch t.kind {
        case "all": return "All lights"
        case "group": return store.groups.first { $0.id == t.id }?.name ?? "Group"
        case "bulb": return store.bulbs.first { $0.id == t.id }?.name ?? "Bulb"
        default: return t.kind
        }
    }
    private func actionLabel(_ a: SchedAction) -> String {
        if a.state == "OFF" { return "Turn off" }
        var bits: [String] = []
        if let e = a.effect, !e.isEmpty { bits.append(e) }
        if let b = a.brightness { bits.append("\(Int((Double(b) / 2.55).rounded()))%") }
        return "Turn on" + (bits.isEmpty ? "" : " · " + bits.joined(separator: " · "))
    }

    var body: some View {
        Form {
            Section {
                Toggle(isOn: Binding(get: { store.away.enabled }, set: { saveAway(enabled: $0) })) {
                    SettingsLabel(title: "Away mode", symbol: "moon.fill", color: Color(hex: "#5E5CE6"))
                }
                if store.away.enabled {
                    DatePicker("From", selection: Binding(get: { parseTime(store.away.start) },
                                                          set: { saveAway(start: fmtTime($0)) }), displayedComponents: .hourAndMinute)
                    DatePicker("Until", selection: Binding(get: { parseTime(store.away.end) },
                                                           set: { saveAway(end: fmtTime($0)) }), displayedComponents: .hourAndMinute)
                }
            } header: { Text("Away") } footer: { Text("Turns lights on and off at random while you're out, so the place looks lived-in.") }

            Section("Schedules") {
                if store.schedules.isEmpty {
                    Text("No schedules yet").foregroundStyle(Theme.text2)
                }
                ForEach(store.schedules) { s in
                    HStack(spacing: 12) {
                        Toggle("", isOn: Binding(get: { s.enabled }, set: { setEnabled(s, $0) })).labelsHidden()
                        Button { editing = s } label: {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(s.name) · \(s.time)").foregroundStyle(Color.primary)
                                Text("\(daysLabel(s.days)) · \(targetName(s.target)) · \(actionLabel(s.action))")
                                    .font(.footnote).foregroundStyle(Theme.text2)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(Rectangle())
                        }.buttonStyle(.plain)
                    }
                }
                Button { adding = true } label: { SettingsLabel(title: "Add schedule", symbol: "plus", color: Color(hex: "#34C759")) }
            }
            if let error { Section { Text(error).foregroundStyle(.red) } }
        }
        .navigationTitle("Schedules & Away").navigationBarTitleDisplayMode(.inline)
        .sheet(item: $editing) { ScheduleEditor(schedule: $0) }
        .sheet(isPresented: $adding) { ScheduleEditor(schedule: nil) }
    }

    private func setEnabled(_ s: Schedule, _ on: Bool) {
        Task {
            do { try await API.shared.fire("PATCH", "/api/schedules/\(s.id)", ["enabled": on]); await store.refresh() }
            catch { self.error = error.localizedDescription }
        }
    }
    private func saveAway(enabled: Bool? = nil, start: String? = nil, end: String? = nil) {
        let a = store.away
        let body: [String: Any] = ["enabled": enabled ?? a.enabled, "start": start ?? a.start,
                                   "end": end ?? a.end, "target": ["kind": "all"]]
        Task {
            do { try await API.shared.fire("PUT", "/api/away", body); await store.refresh() }
            catch { self.error = error.localizedDescription }
        }
    }
}

struct ScheduleEditor: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    var schedule: Schedule?

    @State private var name = ""
    @State private var time = Date()
    @State private var days: Set<Int> = []
    @State private var targetKey = "all"
    @State private var turnOn = true
    @State private var scene = ""
    @State private var brightness = 70.0
    @State private var confirmDelete = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("Name") { TextField("Lights off, Wake up…", text: $name) }
                Section {
                    DatePicker("Time", selection: $time, displayedComponents: .hourAndMinute)
                }
                Section("Days") {
                    HStack(spacing: 6) {
                        ForEach(0..<7, id: \.self) { i in
                            let on = days.contains(i)
                            Button { if on { days.remove(i) } else { days.insert(i) } } label: {
                                Text(DAY_NAMES[i]).font(.footnote.weight(.semibold))
                                    .frame(maxWidth: .infinity, minHeight: 34)
                                    .foregroundStyle(on ? Color.black : Color.primary)
                                    .background(on ? Theme.tileOn : Theme.fill, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                            }.buttonStyle(.plain)
                        }
                    }
                    if days.isEmpty { Text("Every day").font(.footnote).foregroundStyle(Theme.text2) }
                }
                Section("Control") {
                    Picker("Control", selection: $targetKey) {
                        Text("All lights").tag("all")
                        ForEach(store.groups) { g in Text(g.name).tag("group:\(g.id)") }
                        ForEach(store.bulbs) { b in Text("\(b.name) (\(b.room))").tag("bulb:\(b.id)") }
                    }.labelsHidden().pickerStyle(.menu)
                }
                Section("Action") {
                    Picker("Action", selection: $turnOn) { Text("Turn on").tag(true); Text("Turn off").tag(false) }
                        .pickerStyle(.segmented)
                    if turnOn {
                        Picker("Scene", selection: $scene) {
                            Text("White / keep").tag("")
                            ForEach(store.scenes) { s in Text(s.name).tag(s.name) }
                        }.pickerStyle(.menu)
                        VStack(alignment: .leading) {
                            Text("Brightness \(Int(brightness))%").font(.footnote).foregroundStyle(Theme.text2)
                            Slider(value: $brightness, in: 1...100)
                        }
                    }
                }
                if schedule != nil { Section { Button("Delete schedule", role: .destructive) { confirmDelete = true } } }
                if let error { Section { Text(error).foregroundStyle(.red) } }
            }
            .navigationTitle(schedule == nil ? "New schedule" : "Edit schedule").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(schedule == nil ? "Add" : "Save") { save() } }
            }
            .confirmationDialog("Delete \"\(schedule?.name ?? "")\"?", isPresented: $confirmDelete, titleVisibility: .visible) {
                Button("Delete", role: .destructive) {
                    Task {
                        do { try await API.shared.fire("DELETE", "/api/schedules/\(schedule!.id)"); await store.refresh(); dismiss() }
                        catch { self.error = error.localizedDescription }
                    }
                }
            }
            .onAppear(perform: load)
        }
    }

    private func load() {
        guard let s = schedule else { time = parseTime("22:00"); return }
        name = s.name
        time = parseTime(s.time)
        days = Set(s.days)
        targetKey = s.target.kind == "all" ? "all" : "\(s.target.kind):\(s.target.id ?? "")"
        turnOn = s.action.state != "OFF"
        scene = s.action.effect ?? ""
        brightness = Double(Int((Double(s.action.brightness ?? 180) / 2.55).rounded()))
    }

    private func save() {
        var target: [String: Any] = ["kind": "all"]
        if targetKey != "all" {
            let p = targetKey.split(separator: ":", maxSplits: 1)
            target = ["kind": String(p[0]), "id": String(p.count > 1 ? p[1] : "")]
        }
        var action: [String: Any]
        if turnOn {
            action = ["state": "ON", "brightness": max(1, Int((brightness * 2.55).rounded()))]
            if !scene.isEmpty { action["effect"] = scene }
        } else {
            action = ["state": "OFF"]
        }
        let body: [String: Any] = ["name": name.trimmingCharacters(in: .whitespaces).isEmpty ? "Schedule" : name,
                                   "time": fmtTime(time), "days": days.sorted(), "target": target, "action": action]
        Task {
            do {
                if let s = schedule { try await API.shared.fire("PATCH", "/api/schedules/\(s.id)", body) }
                else { try await API.shared.fire("POST", "/api/schedules", body) }
                await store.refresh(); dismiss()
            } catch { self.error = error.localizedDescription }
        }
    }
}
