import SwiftUI
import WebKit

struct SettingsView: View {
    @Environment(Store.self) private var store
    @Binding var control: Target?
    @State private var adding = false
    @State private var editing: Bulb?
    @State private var connect = false
    @AppStorage("lights.theme") private var theme = "system"
    @AppStorage("lights.accent") private var accent = "yellow"
    @AppStorage("lights.accentCustom") private var accentCustom = "#FF9F0A"

    var body: some View {
        NavigationStack {
            Form {
                if store.status?.demo == true {
                    Section { Text("Demo mode: pretend bulbs and an example house. Nothing here touches real lights.").font(.footnote).foregroundStyle(Theme.text2) }
                }
                Section("Appearance") {
                    Picker(selection: $theme) {
                        Text("System").tag("system"); Text("Light").tag("light"); Text("Dark").tag("dark")
                    } label: { SettingsLabel(title: "Theme", symbol: "circle.lefthalf.filled", color: Color(hex: "#5856D6")) }
                    VStack(alignment: .leading, spacing: 12) {
                        HStack {
                            SettingsLabel(title: "Accent", symbol: "paintpalette.fill", color: Color(hex: "#FF2D55"))
                            Spacer()
                            Text(Accent.name).foregroundStyle(Theme.text2)
                        }
                        HStack(spacing: 10) {
                            ForEach(Accent.presets, id: \.key) { p in
                                Button { accent = p.key } label: {
                                    Circle().fill(Color(hex: p.hex)).frame(width: 30, height: 30)
                                        .overlay(Circle().strokeBorder(Color.primary, lineWidth: accent == p.key ? 2 : 0).padding(-4))
                                }.buttonStyle(.plain).accessibilityLabel(p.name)
                            }
                            ColorPicker("Custom", selection: Binding(get: { Color(hex: accentCustom) }, set: {
                                accentCustom = Accent.hexString($0); accent = "custom"
                            }), supportsOpacity: false).labelsHidden()
                                .overlay(Circle().strokeBorder(Color.primary, lineWidth: accent == "custom" ? 2 : 0).padding(-4).allowsHitTesting(false))
                        }
                        .padding(.leading, 4)
                    }.padding(.vertical, 4)
                }
                Section("Bulbs") {
                    ForEach(store.bulbs) { b in
                        Button { editing = b } label: {
                            HStack {
                                Image(systemName: "lightbulb").foregroundStyle(Theme.text2)
                                VStack(alignment: .leading) {
                                    Text(b.name).foregroundStyle(Color.primary)
                                    Text("\(b.room) · \(b.connected ? "connected" : "not reachable")\(b.driver == "mock" ? " · pretend" : b.driver == "google" ? " · via Google" : "")")
                                        .font(.footnote).foregroundStyle(Theme.text2)
                                }
                                Spacer()
                                Image(systemName: "chevron.right").font(.footnote).foregroundStyle(Theme.text3)
                            }
                        }
                    }
                    Button { adding = true } label: { SettingsLabel(title: "Add bulb", symbol: "plus", color: Color(hex: "#34C759")) }
                }
                Section("Home") {
                    NavigationLink {
                        BuildView(control: $control).navigationTitle("House plan").navigationBarTitleDisplayMode(.inline)
                    } label: {
                        SettingsLabel(title: "House plan", symbol: "building.2.fill", color: Color(hex: "#007AFF"))
                    }
                    NavigationLink { SchedulesView() } label: {
                        SettingsLabel(title: "Schedules & Away", symbol: "clock.fill", color: Color(hex: "#FF9500"))
                    }
                    NavigationLink { GoogleLinkView() } label: {
                        SettingsLabel(title: "Google Home", symbol: "link", color: Color(hex: "#4285F4"))
                    }
                }
                Section("Frame") {
                    Button { connect = true } label: { LabeledContent("Server", value: API.shared.host.replacingOccurrences(of: "https://", with: "").replacingOccurrences(of: "http://", with: "")) }
                        .foregroundStyle(Color.primary)
                    LabeledContent("Version", value: "\(store.status?.server ?? 0)")
                    if let who = store.status?.who { LabeledContent("Signed in", value: who) }
                    LabeledContent("New bulbs use", value: store.status?.defaultDriver == "template" ? "Real Bluetooth" : "Pretend bulbs")
                    LabeledContent("Bulb protocol") {
                        Text(store.status?.profileReady == true ? "Ready" : "Not mapped yet").foregroundStyle(store.status?.profileReady == true ? .green : .orange)
                    }
                }
                Section {
                    LabeledContent("App", value: "\(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?") (\(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "?"))")
                    Link("Builds on GitHub", destination: URL(string: "https://github.com/PoRiFiRo123/room-lights/releases")!)
                } footer: { Text("Room Lights · the same app on the web, Android and iPhone") }
            }
            .navigationTitle("Settings")
            .sheet(isPresented: $adding) { AddBulbFlow() }
            .sheet(item: $editing) { BulbEditor(bulb: $0) }
            .sheet(isPresented: $connect) { ConnectView() }
        }
    }
}

/// First run (and Settings › Server): where Frame is, and how to sign in.
struct ConnectView: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var host = API.shared.host
    @State private var token = API.shared.token ?? ""
    @State private var checking = false
    @State private var result: String?
    @State private var cloudflare = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    VStack(alignment: .leading, spacing: 10) {
                        Image(systemName: "lightbulb.2.fill").font(.system(size: 40)).foregroundStyle(Theme.on)
                        Text("Connect to Frame").font(.title.bold())
                        Text("Frame is the Raspberry Pi that talks to your bulbs. At home use its address and port 8090. Away from home use its Cloudflare address.")
                            .foregroundStyle(Theme.text2)
                    }.padding(.vertical, 8)
                }
                Section {
                    TextField("http://192.168.1.20:8090", text: $host).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField("Token (only if you set one)", text: $token)
                } header: { Text("Address") } footer: { Text("The token is web.token in Frame's config.yaml.") }
                Section {
                    Button { Task { await check() } } label: { HStack { Text("Connect"); Spacer(); if checking { ProgressView() } } }
                    if host.hasPrefix("https://") {
                        Button("Sign in with Cloudflare Access") { save(); cloudflare = true }
                    }
                    #if targetEnvironment(simulator)
                    Button("Try the demo (on this Mac's simulator)") { host = API.demoHost; Task { await check() } }.foregroundStyle(Theme.text2)
                    #endif
                }
                if let result { Section { Text(result).foregroundStyle(result.hasPrefix("Connected") ? .green : .red) } }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { if !API.shared.host.isEmpty { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } } }
            .sheet(isPresented: $cloudflare) {
                NavigationStack {
                    AccessWebView(host: host) { cookie in
                        API.shared.cfCookie = cookie
                        cloudflare = false
                        Task { await check() }
                    }
                    .ignoresSafeArea(edges: .bottom)
                    .navigationTitle("Sign in").navigationBarTitleDisplayMode(.inline)
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { cloudflare = false } } }
                }
            }
        }
    }

    private func save() {
        var h = host.trimmingCharacters(in: .whitespaces)
        if !h.isEmpty && !h.hasPrefix("http") { h = "http://" + h }
        if !h.isEmpty, URL(string: h)?.port == nil, h.hasPrefix("http://") { h += ":8090" }
        host = h
        API.shared.host = h
        API.shared.token = token.isEmpty ? nil : token
    }

    private func check() async {
        save()
        checking = true
        defer { checking = false }
        do {
            _ = try await API.shared.status()
            result = "Connected"
            store.houseLoaded = false
            store.needsSetup = false
            await store.refresh()
            dismiss()
        } catch LightsError.signedOut {
            result = host.hasPrefix("https://") ? "Sign in with Cloudflare Access first." : "Frame wants a token."
        } catch { result = error.localizedDescription }
    }
}

/// Cloudflare Access email-code sign-in in a web view (like the Frame app), then keeps the CF_Authorization cookie.
struct AccessWebView: UIViewRepresentable {
    let host: String
    let onCookie: (String) -> Void
    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIView(context: Context) -> WKWebView {
        let wv = WKWebView(frame: .zero, configuration: WKWebViewConfiguration())
        wv.navigationDelegate = context.coordinator
        wv.isOpaque = false; wv.backgroundColor = .black
        if let url = URL(string: host + "/") { wv.load(URLRequest(url: url)) }
        return wv
    }
    func updateUIView(_ uiView: WKWebView, context: Context) {}

    final class Coordinator: NSObject, WKNavigationDelegate {
        let parent: AccessWebView
        var done = false
        init(_ p: AccessWebView) { parent = p }
        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            guard !done, let url = webView.url, url.host == URL(string: parent.host)?.host else { return }
            webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { cookies in
                guard let c = cookies.first(where: { $0.name == "CF_Authorization" }) else { return }
                DispatchQueue.main.async {
                    guard !self.done else { return }
                    self.done = true
                    self.parent.onCookie(c.value)
                }
            }
        }
    }
}

/// A Settings row label with a small coloured squircle icon, like iOS Settings (and Paisa Pulse).
struct SettingsLabel: View {
    var title: String
    var symbol: String
    var color: Color
    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: symbol).font(.system(size: 14, weight: .semibold)).foregroundStyle(.white)
                .frame(width: 29, height: 29).background(color, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
            Text(title).foregroundStyle(Color.primary)
        }
    }
}
