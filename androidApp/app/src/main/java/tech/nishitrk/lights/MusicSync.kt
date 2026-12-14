package tech.nishitrk.lights

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.math.roundToInt

// Music sync from the phone's microphone, sending colours straight to one WiZ bulb over the LAN (~18 fps).
// Used when the bulb is reachable directly (home Wi-Fi); otherwise the app asks Frame to listen instead.
// The analysis mirrors roomlights/audio.py (bass/mid/treble, auto-gain, beat jumps the hue).
// RECORD_AUDIO must already be granted (the control sheet asks); otherwise start() returns false → Frame.
object MusicSync {
  @Volatile private var running = false
  private var thread: Thread? = null
  @Volatile var bulbId: String? = null
    private set
  @Volatile private var pct = 100

  fun isRunning() = running
  fun setBrightness(p: Int) { pct = p.coerceAtLeast(1) }

  /** Returns false if the mic can't be opened (e.g. permission denied) — the caller falls back to Frame. */
  fun start(bulbId: String, ip: String, port: Int, keyHex: String, pct: Int): Boolean {
    stop()
    val sr = 44100
    val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    if (minBuf <= 0) return false
    val rec = try {
      AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 4096))
    } catch (_: Exception) { return false }   // SecurityException if RECORD_AUDIO not granted
    if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
    val addr = try { InetAddress.getByName(ip) } catch (_: Exception) { rec.release(); return false }

    this.bulbId = bulbId; this.pct = pct.coerceAtLeast(1); running = true
    try { rec.startRecording() } catch (_: Exception) { rec.release(); running = false; this.bulbId = null; return false }

    thread = Thread {
      val analyzer = Analyzer()
      val buf = ShortArray(1024)
      val f = FloatArray(1024)
      val sock = try { DatagramSocket() } catch (_: Exception) { null }
      var lastSend = 0L
      try {
        while (running) {
          val n = rec.read(buf, 0, buf.size)
          if (n <= 0) continue
          for (i in 0 until n) f[i] = buf[i] / 32768f
          analyzer.feed(f, n, sr.toDouble())
          val now = System.currentTimeMillis()
          if (sock != null && now - lastSend >= 55) {
            lastSend = now
            val (r, g, b) = analyzer.color(pct)
            val msg = WizLocal.signSetPilot(listOf("state" to "true", "r" to "$r", "g" to "$g", "b" to "$b", "dimming" to "100"), keyHex, now / 1000)
            try { val d = msg.toByteArray(); sock.send(DatagramPacket(d, d.size, addr, port)) } catch (_: Exception) {}
          }
        }
      } finally {
        try { rec.stop() } catch (_: Exception) {}
        rec.release(); sock?.close()
      }
    }.also { it.isDaemon = true; it.start() }
    return true
  }

  fun stop() {
    running = false
    thread?.join(300); thread = null
    bulbId = null
  }
}

/** Live-audio → colour. Ported from roomlights/audio.py (no FFT: one-pole split into bass/treble). */
private class Analyzer {
  private var lp = 0f
  private var peakBass = 1e-6f; private var peakMid = 1e-6f; private var peakTreble = 1e-6f
  private var lBass = 0f; private var lMid = 0f; private var lTreble = 0f
  private var bassAvg = 0f
  private var hue = 0.0
  private var lastBeat = 0.0

  fun feed(data: FloatArray, n: Int, sr: Double) {
    if (n <= 0) return
    val w = 2 * Math.PI * 200 / sr
    val a = (w / (1 + w)).toFloat()            // one-pole low-pass at ~200 Hz
    var sb = 0f; var st = 0f; var sm = 0f; var l = lp
    for (i in 0 until n) { val x = data[i]; l += a * (x - l); val hi = x - l; sb += l * l; st += hi * hi; sm += x * x }
    lp = l
    val nn = n.toFloat()
    update(Math.sqrt((sb / nn).toDouble()).toFloat(), Math.sqrt((sm / nn).toDouble()).toFloat(), Math.sqrt((st / nn).toDouble()).toFloat())
  }

  private fun update(bassRaw: Float, midRaw: Float, trebleRaw: Float) {
    val now = System.nanoTime() / 1e9
    peakBass = maxOf(bassRaw, peakBass * 0.995f, 1e-6f); lBass = minOf(1f, bassRaw / peakBass).let { if (it > lBass) it else lBass * 0.85f + it * 0.15f }
    peakMid = maxOf(midRaw, peakMid * 0.995f, 1e-6f); lMid = minOf(1f, midRaw / peakMid).let { if (it > lMid) it else lMid * 0.85f + it * 0.15f }
    peakTreble = maxOf(trebleRaw, peakTreble * 0.995f, 1e-6f); lTreble = minOf(1f, trebleRaw / peakTreble).let { if (it > lTreble) it else lTreble * 0.85f + it * 0.15f }
    bassAvg = bassAvg * 0.95f + lBass * 0.05f
    if (lBass > 0.6f && lBass > bassAvg * 1.4f && now - lastBeat > 0.25) { lastBeat = now; hue = (hue + 0.08) % 1.0 }
    hue = (hue + 0.0008 + lTreble * 0.002) % 1.0
  }

  fun color(maxPct: Int): Triple<Int, Int, Int> {
    val energy = 0.65f * lBass + 0.35f * lMid
    val value = (0.08f + 0.92f * energy) * maxPct / 100f
    return hsv(hue, (1f - 0.3f * lTreble).toDouble(), value.toDouble())
  }

  private fun hsv(h: Double, s: Double, v: Double): Triple<Int, Int, Int> {
    val hh = (((h % 1.0) + 1.0) % 1.0) * 6
    val i = hh.toInt(); val fr = hh - i
    val p = v * (1 - s); val q = v * (1 - s * fr); val t = v * (1 - s * (1 - fr))
    val (r, g, b) = when (i % 6) {
      0 -> Triple(v, t, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, t)
      3 -> Triple(p, q, v); 4 -> Triple(t, p, v); else -> Triple(v, p, q)
    }
    fun q8(x: Double) = (x.coerceIn(0.0, 1.0) * 255).roundToInt()
    return Triple(q8(r), q8(g), q8(b))
  }
}
