package tech.nishitrk.lights

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Direct control of WiZ bulbs over the home Wi-Fi (UDP 38899), so the app works at home even when Frame is
// down, with less lag. Everything else (status, groups, scenes, music, schedules, away, remote) still goes
// through Frame. A control command on a single WiZ bulb tries this first and falls back to Frame when the bulb
// can't be reached directly. The signing must match roomlights/wiz.py exactly — the shared vector in
// test_wiz.py / WizLocalTest / WizLocalTests keeps all three in step.

@Serializable
data class WizLocalInfo(val key: String? = null, val bulbs: List<WizBulbInfo> = emptyList())

@Serializable
data class WizBulbInfo(val id: String, val mac: String, val ip: String, val port: Int)

object WizLocal {
  private var keyHex: String? = null
  private val hosts = mutableMapOf<String, Pair<String, Int>>()   // bulb id -> (ip, port)
  private val cooldown = mutableMapOf<String, Long>()             // bulb id -> don't try direct until (epoch ms)
  private var lastFetch = 0L

  /** Pull the key + bulb addresses from Frame, at most once a minute. No-op on an older Pi. */
  suspend fun maybeRefresh(server: Int?) {
    if ((server ?: 0) < 5) return
    val now = System.currentTimeMillis()
    if (now - lastFetch < 60_000) return
    lastFetch = now
    try {
      val info: WizLocalInfo = Api.get("/api/wiz-local")
      keyHex = info.key
      hosts.clear()
      info.bulbs.forEach { hosts[it.id] = it.ip to it.port }
    } catch (_: Exception) { /* leave the old cache; we'll fall back to Frame */ }
  }

  /** The key + address for a bulb we can drive directly, if we have them (used by music sync). */
  fun directInfo(bulbId: String): Triple<String, Int, String>? {
    val key = keyHex ?: return null
    val addr = hosts[bulbId] ?: return null
    return Triple(addr.first, addr.second, key)
  }

  /** Try to apply [cmd] to one WiZ bulb directly. Returns true if handled on the LAN (skip Frame). */
  suspend fun handle(bulbId: String, curBrightness: Int, cmd: Map<String, Any?>): Boolean {
    if (cmd["effect"] != null) return false                        // scenes and music go through Frame
    val key = keyHex ?: return false
    val addr = hosts[bulbId] ?: return false
    cooldown[bulbId]?.let { if (it > System.currentTimeMillis()) return false }
    val pairs = params(cmd, curBrightness) ?: return false
    val msg = signSetPilot(pairs, key, System.currentTimeMillis() / 1000)
    val ok = withContext(Dispatchers.IO) { sendUdp(msg, addr.first, addr.second) }
    if (ok) { cooldown.remove(bulbId); return true }
    cooldown[bulbId] = System.currentTimeMillis() + 30_000         // don't hammer a bulb we can't reach
    return false
  }

  // command -> WiZ setPilot params (ordered). Mirrors WizDriver in wiz.py.
  fun params(cmd: Map<String, Any?>, curBrightness: Int): List<Pair<String, String>>? {
    if (cmd["state"] == "OFF") return listOf("state" to "false")
    val bri = (cmd["brightness"] as? Int) ?: curBrightness
    val dim = max(10, min(100, (bri / 2.55).roundToInt()))
    (cmd["color"] as? Map<*, *>)?.let { c ->
      return listOf("state" to "true", "r" to "${(c["r"] as? Int) ?: 0}", "g" to "${(c["g"] as? Int) ?: 0}",
        "b" to "${(c["b"] as? Int) ?: 0}", "dimming" to "$dim")
    }
    (cmd["color_temp"] as? Int)?.let { k -> return listOf("state" to "true", "temp" to "${max(2200, min(6500, k))}", "dimming" to "$dim") }
    if (cmd["brightness"] != null) return listOf("dimming" to "$dim")
    if (cmd["state"] == "ON") return listOf("state" to "true")
    return null
  }

  // signing (must match wiz.py `encode`)
  fun signSetPilot(pairs: List<Pair<String, String>>, keyHex: String, ts: Long): String {
    val full = pairs + ("sigTs" to ts.toString())
    val params = "{" + full.joinToString(",") { "\"${it.first}\":${it.second}" } + "}"
    val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(hex(keyHex), "HmacSHA256")) }.doFinal(params.toByteArray())
    val hmac = Base64.getEncoder().encodeToString(mac)
    return "{\"method\":\"setPilot\",\"env\":\"pro\",\"params\":$params,\"hmac\":\"$hmac\"}"
  }

  private fun hex(s: String): ByteArray {
    val t = s.trim()
    return ByteArray(t.length / 2) { ((Character.digit(t[it * 2], 16) shl 4) + Character.digit(t[it * 2 + 1], 16)).toByte() }
  }

  private fun sendUdp(msg: String, ip: String, port: Int, timeoutMs: Int = 400): Boolean = try {
    DatagramSocket().use { sock ->
      sock.soTimeout = timeoutMs
      val data = msg.toByteArray()
      sock.send(DatagramPacket(data, data.size, InetAddress.getByName(ip), port))
      val buf = ByteArray(2048)
      val reply = DatagramPacket(buf, buf.size)
      sock.receive(reply)   // SocketTimeoutException if nothing answers
      !String(reply.data, 0, reply.length).contains("\"error\"")   // any non-error reply = accepted
    }
  } catch (_: Exception) { false }
}
