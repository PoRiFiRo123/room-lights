import AVFoundation
import Foundation

// Music sync from the phone's microphone, sending colours straight to one WiZ bulb over the LAN (~15 fps).
// Used when the bulb is reachable directly (home Wi-Fi); otherwise the app asks Frame to listen instead.
// The analysis mirrors roomlights/audio.py (bass/mid/treble, auto-gain, beat jumps the hue).
final class MusicSync {
    private let engine = AVAudioEngine()
    private var analyzer = Analyzer()
    private var timer: DispatchSourceTimer?
    private(set) var bulbId: String?
    private var ip = "", keyHex = ""
    private var port = 38899, pct = 100
    private let lock = NSLock()

    var isRunning: Bool { bulbId != nil }

    /// Returns false if the mic is unavailable/denied — the caller then falls back to Frame.
    func start(bulbId: String, ip: String, port: Int, keyHex: String, pct: Int) async -> Bool {
        guard await Self.permission() else { return false }
        self.bulbId = bulbId; self.ip = ip; self.port = port; self.keyHex = keyHex; self.pct = max(1, pct)
        analyzer = Analyzer()
        do {
            let session = AVAudioSession.sharedInstance()
            // Listen without turning the phone into "call mode": keep other apps' music playing (mixWithOthers),
            // out of the main speaker not the earpiece (defaultToSpeaker), and Bluetooth speakers/AirPods in
            // full-quality A2DP rather than the call profile. Default mode = no voice processing on playback.
            try session.setCategory(.playAndRecord, mode: .default,
                                    options: [.mixWithOthers, .defaultToSpeaker, .allowBluetoothA2DP])
            try session.setActive(true)
            let input = engine.inputNode
            let fmt = input.outputFormat(forBus: 0)
            let sr = fmt.sampleRate
            input.removeTap(onBus: 0)
            input.installTap(onBus: 0, bufferSize: 2048, format: fmt) { [weak self] buf, _ in
                guard let self, let ch = buf.floatChannelData?[0] else { return }
                self.lock.lock(); self.analyzer.feed(ch, Int(buf.frameLength), sr); self.lock.unlock()
            }
            engine.prepare()
            try engine.start()
        } catch { stop(); return false }
        let t = DispatchSource.makeTimerSource(queue: DispatchQueue.global(qos: .userInitiated))
        t.schedule(deadline: .now() + 0.06, repeating: 0.06)   // ~16 fps
        t.setEventHandler { [weak self] in self?.tick() }
        t.resume()
        timer = t
        return true
    }

    func setBrightness(_ pct: Int) { self.pct = max(1, pct) }

    private func tick() {
        lock.lock(); let (r, g, b) = analyzer.color(maxPct: pct); lock.unlock()
        let pairs = [("state", "true"), ("r", "\(r)"), ("g", "\(g)"), ("b", "\(b)"), ("dimming", "100")]
        guard let msg = WizLocal.signSetPilot(pairs: pairs, keyHex: keyHex, ts: Int(Date().timeIntervalSince1970)) else { return }
        let ip = self.ip, port = self.port
        Task { _ = await WizLocal.sendUDP(msg, ip: ip, port: port, timeout: 0.05) }  // keep up the pace; don't wait
    }

    func stop() {
        timer?.cancel(); timer = nil
        engine.inputNode.removeTap(onBus: 0)
        if engine.isRunning { engine.stop() }
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        bulbId = nil
    }

    static func permission() async -> Bool {
        await withCheckedContinuation { cont in
            AVAudioApplication.requestRecordPermission { granted in cont.resume(returning: granted) }
        }
    }
}

/// Live-audio → colour. Ported from roomlights/audio.py (no FFT: one-pole split into bass/treble).
private struct Analyzer {
    private var lp: Float = 0
    private var peak = (bass: Float(1e-6), mid: Float(1e-6), treble: Float(1e-6))
    private var level = (bass: Float(0), mid: Float(0), treble: Float(0))
    private var bassAvg: Float = 0
    private var hue: Double = 0
    private var lastBeat: Double = 0

    mutating func feed(_ data: UnsafePointer<Float>, _ n: Int, _ sr: Double) {
        guard n > 0 else { return }
        let w = 2 * Double.pi * 200 / sr
        let a = Float(w / (1 + w))               // one-pole low-pass at ~200 Hz
        var sb: Float = 0, st: Float = 0, sm: Float = 0, l = lp
        for i in 0..<n {
            let x = data[i]
            l += a * (x - l)
            let hi = x - l
            sb += l * l; st += hi * hi; sm += x * x
        }
        lp = l
        let nn = Float(n)
        update((sb / nn).squareRoot(), (sm / nn).squareRoot(), (st / nn).squareRoot())
    }

    private mutating func update(_ bassRaw: Float, _ midRaw: Float, _ trebleRaw: Float) {
        let now = Date().timeIntervalSinceReferenceDate
        func band(_ v: Float, _ peak: inout Float, _ lvl: inout Float) {
            peak = max(v, peak * 0.995, 1e-6)
            let norm = min(1, v / peak)
            lvl = norm > lvl ? norm : lvl * 0.85 + norm * 0.15
        }
        band(bassRaw, &peak.bass, &level.bass)
        band(midRaw, &peak.mid, &level.mid)
        band(trebleRaw, &peak.treble, &level.treble)
        bassAvg = bassAvg * 0.95 + level.bass * 0.05
        if level.bass > 0.6, level.bass > bassAvg * 1.4, now - lastBeat > 0.25 {
            lastBeat = now; hue = (hue + 0.08).truncatingRemainder(dividingBy: 1)
        }
        hue = (hue + 0.0008 + Double(level.treble) * 0.002).truncatingRemainder(dividingBy: 1)
    }

    func color(maxPct: Int) -> (Int, Int, Int) {
        let energy = 0.65 * level.bass + 0.35 * level.mid
        let value = (0.08 + 0.92 * energy) * Float(maxPct) / 100
        return hsv(hue, Double(1 - 0.3 * level.treble), Double(value))
    }

    private func hsv(_ h: Double, _ s: Double, _ v: Double) -> (Int, Int, Int) {
        let hh = ((h.truncatingRemainder(dividingBy: 1) + 1).truncatingRemainder(dividingBy: 1)) * 6
        let i = Int(hh), f = hh - Double(Int(hh))
        let p = v * (1 - s), q = v * (1 - s * f), t = v * (1 - s * (1 - f))
        let (r, g, b): (Double, Double, Double)
        switch i % 6 {
        case 0: (r, g, b) = (v, t, p)
        case 1: (r, g, b) = (q, v, p)
        case 2: (r, g, b) = (p, v, t)
        case 3: (r, g, b) = (p, q, v)
        case 4: (r, g, b) = (t, p, v)
        default: (r, g, b) = (v, p, q)
        }
        func q8(_ x: Double) -> Int { Int((max(0, min(1, x)) * 255).rounded()) }
        return (q8(r), q8(g), q8(b))
    }
}
