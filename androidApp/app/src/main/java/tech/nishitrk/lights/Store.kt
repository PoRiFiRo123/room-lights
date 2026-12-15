package tech.nishitrk.lights

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tech.nishitrk.lights.logic.Bulb
import tech.nishitrk.lights.logic.ControlResult
import tech.nishitrk.lights.logic.Floor
import kotlin.math.roundToInt
import tech.nishitrk.lights.logic.House
import tech.nishitrk.lights.logic.LightGroup
import tech.nishitrk.lights.logic.LightState
import tech.nishitrk.lights.logic.Away
import tech.nishitrk.lights.logic.RGB
import tech.nishitrk.lights.logic.SceneInfo
import tech.nishitrk.lights.logic.Schedule
import tech.nishitrk.lights.logic.Space
import tech.nishitrk.lights.logic.Status
import tech.nishitrk.lights.logic.Summary
import tech.nishitrk.lights.logic.Target

/** Everything the screens show: the Pi's status (bulbs, groups) and the house. Polls every 2.5 s (web: js/app.js). */
class Store : ViewModel() {
  var status by mutableStateOf<Status?>(null)
  var house by mutableStateOf(House.EMPTY)
  var houseLoaded by mutableStateOf(false)
  var error by mutableStateOf<String?>(null)
  var signedOut by mutableStateOf(false)
  var needsSetup by mutableStateOf(false)
  var saveText by mutableStateOf("")
  var canUndo by mutableStateOf(false)
  private var dirty = false
  private var saving = false
  private val undoStack = ArrayDeque<House>()
  private var holdUntil = 0L
  private var poller: Job? = null
  private var saveJob: Job? = null

  val bulbs: List<Bulb> get() = status?.bulbs ?: emptyList()
  val groups: List<LightGroup> get() = status?.groups ?: emptyList()
  val scenes: List<SceneInfo> get() = status?.scenes ?: emptyList()
  val schedules: List<Schedule> get() = status?.schedules ?: emptyList()
  val away: Away get() = status?.away ?: Away()
  val sortedFloors: List<Floor> get() = house.floors.sortedBy { it.level }

  fun start() {
    needsSetup = Api.host.isBlank()
    poller?.cancel()
    poller = viewModelScope.launch {
      while (isActive) { refresh(); delay(2500) }
    }
  }

  suspend fun refresh() {
    if (Api.host.isBlank()) { needsSetup = true; return }
    try {
      var st: Status = Api.get("/api/status")
      error = null; signedOut = false
      WizLocal.maybeRefresh(st.server)
      // Phone-mic music runs without Frame knowing; keep showing it as playing.
      MusicSync.bulbId?.let { mid ->
        st = st.copy(bulbs = st.bulbs.map { if (it.id == mid) it.copy(state = it.state.copy(state = "ON", effect = "music")) else it })
      }
      if (System.currentTimeMillis() >= holdUntil) status = st
      if ((st.houseRev != house.rev || !houseLoaded) && !dirty && !saving) {
        house = Api.get("/api/house"); houseLoaded = true
      }
    } catch (e: SignedOut) {
      signedOut = true; error = e.message
    } catch (e: Exception) {
      error = e.message
    }
  }

  // ---------- lights ----------

  fun bulbsFor(t: Target): List<Bulb> = when (t.kind) {
    "bulb" -> bulbs.filter { it.id == t.id }
    "all" -> bulbs
    "group" -> groups.firstOrNull { it.id == t.id }?.let { g -> bulbs.filter { it.id in g.bulbs } } ?: emptyList()
    else -> {
      val ids = house.fixtures.filter { (if (t.kind == "space") it.space else it.floor) == t.id }.mapNotNull { it.bulb }.toSet()
      bulbs.filter { it.id in ids }
    }
  }

  /** Optimistic: change the local copy first, the Pi catches up. */
  fun send(t: Target, cmd: Map<String, Any?>) {
    val targetBulbs = bulbsFor(t)
    val ids = targetBulbs.map { it.id }.toSet()
    status?.let { st ->
      status = st.copy(bulbs = st.bulbs.map { b -> if (b.id in ids) b.copy(state = apply(b.state, cmd)) else b })
    }
    // One WiZ bulb → try straight over the Wi-Fi first (works even if Frame is down), else Frame.
    val direct = targetBulbs.singleOrNull()
    viewModelScope.launch {
      var didDirect = false
      if (direct != null) {
        val eff = cmd["effect"] as? String
        val briOnly = cmd["brightness"] != null && cmd["color"] == null && cmd["color_temp"] == null && eff == null && cmd["state"] == null
        if (eff == "music") {
          val info = WizLocal.directInfo(direct.id)
          if (info != null && MusicSync.start(direct.id, info.first, info.second, info.third,
              (direct.state.brightness / 2.55).roundToInt().coerceAtLeast(1))) return@launch   // phone mic drives it
        }
        if (MusicSync.isRunning() && MusicSync.bulbId == direct.id) {
          if (briOnly) { MusicSync.setBrightness((((cmd["brightness"] as? Int) ?: direct.state.brightness) / 2.55).roundToInt().coerceAtLeast(1)); return@launch }
          if (eff != "music") MusicSync.stop()      // a colour/white/off/scene change ends mic music
        }
        didDirect = WizLocal.handle(direct.id, direct.state.brightness, cmd)
      }
      // Always tell Frame too, even after a direct send, so its idea of the bulb matches. Otherwise the
      // next refresh flips the button back, and Frame re-applies its old state after a reconnect.
      try {
        val target = mutableMapOf<String, Any?>("kind" to t.kind)
        t.id?.let { target["id"] = it }
        val r: ControlResult = Api.call("POST", "/api/control", mapOf("target" to target, "cmd" to cmd))
        if (System.currentTimeMillis() >= holdUntil) status = status?.copy(bulbs = r.bulbs)
      } catch (e: Exception) { if (!didDirect) error = e.message }   // direct worked: Frame being away is fine
    }
  }

  private fun apply(s0: LightState, cmd: Map<String, Any?>): LightState {
    var s = s0
    (cmd["state"] as? String)?.let { s = s.copy(state = it) }
    (cmd["brightness"] as? Int)?.let { s = s.copy(brightness = it) }
    @Suppress("UNCHECKED_CAST")
    (cmd["color"] as? Map<String, Int>)?.let { c ->
      s = s.copy(color = RGB(c["r"] ?: 0, c["g"] ?: 0, c["b"] ?: 0), colorMode = "rgb", effect = if (cmd["effect"] == null) "none" else s.effect)
    }
    (cmd["color_temp"] as? Int)?.let { s = s.copy(colorTemp = it, colorMode = "color_temp", effect = if (cmd["effect"] == null) "none" else s.effect) }
    (cmd["effect"] as? String)?.let { s = s.copy(effect = it) }
    return s
  }

  fun toggle(t: Target) = send(t, mapOf("state" to if (Summary(bulbsFor(t)).on) "OFF" else "ON"))
  fun hold() { holdUntil = System.currentTimeMillis() + 1200 }

  // ---------- house editing (Build) ----------

  fun edit(change: (House) -> House) { snapshot(); house = change(house); changed() }
  /** Live drags: change without an undo step (call snapshot() once before). */
  fun editLive(change: (House) -> House) { house = change(house) }
  fun snapshot() { undoStack.addLast(house); if (undoStack.size > 60) undoStack.removeFirst(); canUndo = true }
  fun undo() {
    val last = undoStack.removeLastOrNull() ?: return
    house = last.copy(rev = house.rev); canUndo = undoStack.isNotEmpty(); changed()
  }

  fun changed() {
    dirty = true; saveText = "Saving…"
    saveJob?.cancel()
    saveJob = viewModelScope.launch { delay(700); save() }
  }

  private suspend fun save() {
    if (saving) { changed(); return }
    saving = true
    try {
      val body = mapOf("base_rev" to house.rev, "house" to Api.json.encodeToJsonElement(House.serializer(), house))
      val saved: House = Api.call("PUT", "/api/house", body)
      house = house.copy(rev = saved.rev); dirty = false; saveText = "Saved"
    } catch (c: Conflict) {
      house = c.house; dirty = false; saveText = ""; error = "Changed on another device. Showing the latest."
    } catch (e: Exception) {
      saveText = "Not saved"; error = e.message
    } finally { saving = false }
  }

  fun space(id: String?): Pair<Floor, Space>? {
    if (id == null) return null
    for (f in house.floors) f.spaces.firstOrNull { it.id == id }?.let { return f to it }
    return null
  }

  /** Replace one space anywhere in the house. */
  fun mapSpace(h: House, id: String, fn: (Space) -> Space): House =
    h.copy(floors = h.floors.map { f -> f.copy(spaces = f.spaces.map { if (it.id == id) fn(it) else it }) })

  fun mapFloor(h: House, id: String, fn: (Floor) -> Floor): House = h.copy(floors = h.floors.map { if (it.id == id) fn(it) else it })
}
