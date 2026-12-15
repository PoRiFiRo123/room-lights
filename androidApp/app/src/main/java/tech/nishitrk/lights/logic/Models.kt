package tech.nishitrk.lights.logic

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The Pi's JSON (roomlights/web.py and roomlights/house.py).

@Serializable data class RGB(val r: Int, val g: Int, val b: Int)

@Serializable
data class LightState(
  val state: String,
  val brightness: Int,
  @SerialName("color_mode") val colorMode: String,
  val effect: String,
  val color: RGB? = null,
  @SerialName("color_temp") val colorTemp: Int? = null,
) {
  val isOn get() = state == "ON"
}

@Serializable
data class Bulb(
  val id: String,
  val name: String,
  val room: String,
  val address: String? = null,
  val driver: String? = null,
  val connected: Boolean = false,
  val state: LightState,
  val effects: Boolean? = null,   // false: a Google bulb, no scenes or music
) {
  val canEffects: Boolean get() = effects != false
}

/** Settings › Google Home: Frame's link to Home Assistant, for bulbs only Google can reach. */
@Serializable data class GoogleLink(val linked: Boolean = false, val url: String? = null, val ok: Boolean? = null,
                                    val error: String? = null, val demo: Boolean? = null)

@Serializable data class LightGroup(val id: String, val name: String, val icon: String? = null, val bulbs: List<String>)

/** A WiZ dynamic scene the bulb can run: name + a representative colour for the button. */
@Serializable data class SceneInfo(val name: String, val color: RGB, val accent: RGB? = null, val anim: String? = null)

/** What a schedule or away mode controls (same shape as a control Target). */
@Serializable data class SchedTarget(val kind: String, val id: String? = null)

/** A schedule's action: a control command. Only the keys set are sent; the Pi clamps and checks them. */
@Serializable data class SchedAction(
  val state: String? = null,
  val brightness: Int? = null,
  val effect: String? = null,
  @SerialName("color_temp") val colorTemp: Int? = null,
  val color: RGB? = null,
)

@Serializable data class Schedule(
  val id: String,
  val name: String,
  val enabled: Boolean = true,
  val target: SchedTarget,
  val time: String,              // "HH:MM"
  val days: List<Int> = emptyList(),   // 0=Mon .. 6=Sun; empty = every day
  val action: SchedAction,
)

@Serializable data class Away(
  val enabled: Boolean = false,
  val start: String = "18:30",
  val end: String = "23:00",
  val target: SchedTarget = SchedTarget("all"),
)

@Serializable
data class Status(
  val server: Int? = null,
  val bulbs: List<Bulb> = emptyList(),
  val groups: List<LightGroup> = emptyList(),
  val scenes: List<SceneInfo> = emptyList(),
  val schedules: List<Schedule> = emptyList(),
  val away: Away = Away(),
  @SerialName("house_rev") val houseRev: Int = 0,
  @SerialName("default_driver") val defaultDriver: String? = null,
  @SerialName("profile_ready") val profileReady: Boolean? = null,
  @SerialName("demo_scan") val demoScan: Boolean? = null,
  val demo: Boolean? = null,
  val who: String? = null,
  val google: GoogleLink? = null,
)

@Serializable data class ControlResult(val updated: List<String> = emptyList(), val bulbs: List<Bulb> = emptyList())

@Serializable
data class House(val rev: Int = 0, val floors: List<Floor>, val fixtures: List<Fixture> = emptyList()) {
  companion object { val EMPTY = House(0, listOf(Floor("f1", "Ground floor", 0, 3.0, emptyList())), emptyList()) }
}

@Serializable data class Floor(val id: String, val name: String, val level: Int, val height: Double, val spaces: List<Space> = emptyList())

@Serializable
data class Space(
  val id: String, val name: String, val kind: String,
  val x: Double, val y: Double, val w: Double, val d: Double,
  val dir: String? = null,
  val openings: List<Opening> = emptyList(),
)

@Serializable
data class Opening(val id: String, val wall: String, val kind: String, val at: Double, val width: Double, val height: Double, val sill: Double? = null)

@Serializable
data class Fixture(
  val id: String, val bulb: String? = null, val floor: String, val space: String, val wall: String,
  val at: Double, val at2: Double? = null, val h: Double,
)

@Serializable data class ScanDevice(val address: String, val name: String = "", val rssi: Int? = null, val likely: Boolean = false, val demo: Boolean? = null)
@Serializable data class ScanResult(val devices: List<ScanDevice> = emptyList(), val error: String? = null, val matching: Boolean? = null)
@Serializable data class IdentifyResult(val ok: Boolean? = null, val mock: Boolean? = null)

/** What a control acts on: one bulb, a group, a room on the plan, a floor, or everything. */
data class Target(val kind: String, val id: String?, val title: String, val icon: String = "bulb", val meta: String? = null)

object Kinds {
  val all = listOf("room" to "Room", "hall" to "Hall", "kitchen" to "Kitchen", "bath" to "Bath", "stairs" to "Stairs", "balcony" to "Balcony")
  fun name(k: String) = all.firstOrNull { it.first == k }?.second ?: "Room"
  fun niceName(k: String) = if (k == "bath") "Bathroom" else name(k)
  fun defaultSize(k: String): Pair<Double, Double> = when (k) {
    "hall" -> 1.4 to 3.0; "kitchen" -> 3.0 to 3.0; "bath" -> 2.2 to 2.0; "stairs" -> 1.2 to 3.0; "balcony" -> 3.0 to 1.4; else -> 3.5 to 3.2
  }
  val wallNames = mapOf("n" to "North", "e" to "East", "s" to "South", "w" to "West", "c" to "Ceiling")
  fun icon(k: String) = when (k) { "hall" -> "door"; "kitchen" -> "kitchen"; "bath" -> "bath"; "stairs" -> "stairs"; "balcony" -> "sun"; else -> "sofa" }
}

val GROUP_ICONS = listOf("bulb", "sofa", "bed", "tv", "moon", "sun", "book", "sparkle", "music")

fun newId(prefix: String): String =
  prefix + (System.currentTimeMillis() % 100_000_000).toString(36) + (0 until 46656).random().toString(36)
