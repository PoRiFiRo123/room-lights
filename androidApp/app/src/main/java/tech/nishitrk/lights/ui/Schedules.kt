package tech.nishitrk.lights.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tech.nishitrk.lights.Api
import tech.nishitrk.lights.Store
import tech.nishitrk.lights.logic.Schedule
import tech.nishitrk.lights.logic.SchedAction
import tech.nishitrk.lights.logic.SchedTarget
import kotlin.math.roundToInt

private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private fun daysLabel(days: List<Int>): String = when {
  days.isEmpty() -> "Every day"
  days == listOf(0, 1, 2, 3, 4) -> "Weekdays"
  days == listOf(5, 6) -> "Weekends"
  else -> days.joinToString(" ") { DAY_NAMES[it] }
}

private fun targetName(store: Store, t: SchedTarget): String = when (t.kind) {
  "all" -> "All lights"
  "group" -> store.groups.firstOrNull { it.id == t.id }?.name ?: "Group"
  "bulb" -> store.bulbs.firstOrNull { it.id == t.id }?.name ?: "Bulb"
  else -> t.kind
}

private fun actionLabel(a: SchedAction): String {
  if (a.state == "OFF") return "Turn off"
  val bits = buildList {
    a.effect?.takeIf { it.isNotEmpty() }?.let { add(it) }
    a.brightness?.let { add("${(it / 2.55).roundToInt()}%") }
  }
  return "Turn on" + if (bits.isEmpty()) "" else " · " + bits.joinToString(" · ")
}

@Composable
private fun TimeButton(value: String, onChange: (String) -> Unit) {
  val ctx = LocalContext.current
  Box(
    Modifier.clip(RoundedCornerShape(10.dp)).background(T.fill).tap {
      val parts = value.split(":").mapNotNull { it.toIntOrNull() }
      TimePickerDialog(ctx, { _, h, m -> onChange("%02d:%02d".format(h, m)) },
        parts.getOrElse(0) { 22 }, parts.getOrElse(1) { 0 }, true).show()
    }.padding(horizontal = 14.dp, vertical = 8.dp),
  ) { Text(value, color = T.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun SchedulesScreen(store: Store, onEdit: (Schedule?) -> Unit) {
  val scope = rememberCoroutineScope()
  var err by remember { mutableStateOf<String?>(null) }
  val away = store.away

  fun saveAway(enabled: Boolean = away.enabled, start: String = away.start, end: String = away.end) {
    scope.launch {
      try {
        Api.fire("PUT", "/api/away", mapOf("enabled" to enabled, "start" to start, "end" to end, "target" to mapOf("kind" to "all")))
        store.refresh()
      } catch (e: Exception) { err = e.message }
    }
  }
  fun setEnabled(s: Schedule, on: Boolean) {
    scope.launch { try { Api.fire("PATCH", "/api/schedules/${s.id}", mapOf("enabled" to on)); store.refresh() } catch (e: Exception) { err = e.message } }
  }

  Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    SheetHeader("Schedules & Away", "Let the lights run themselves")
    ListGroup {
      ListRow(divider = false) {
        SettingsIcon(Icons.Rounded.Bedtime, Color(0xFF5E5CE6)); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text("Away mode", color = T.text)
          Text("Light rooms at random while you're out", color = T.text2, fontSize = 13.sp)
        }
        IosSwitch(away.enabled, { saveAway(enabled = it) })
      }
      if (away.enabled) {
        ListRow { Text("From", color = T.text, modifier = Modifier.weight(1f)); TimeButton(away.start) { saveAway(start = it) } }
        ListRow { Text("Until", color = T.text, modifier = Modifier.weight(1f)); TimeButton(away.end) { saveAway(end = it) } }
      }
    }
    Caps("Schedules", Modifier.padding(start = 0.dp))
    ListGroup {
      if (store.schedules.isEmpty()) ListRow(divider = false) { Text("No schedules yet", color = T.text2) }
      store.schedules.forEachIndexed { i, s ->
        ListRow(divider = i > 0, onClick = { onEdit(s) }) {
          IosSwitch(s.enabled, { setEnabled(s, it) })
          Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f)) {
            Text("${s.name} · ${s.time}", color = T.text)
            Text("${daysLabel(s.days)} · ${targetName(store, s.target)} · ${actionLabel(s.action)}", color = T.text2, fontSize = 13.sp)
          }
        }
      }
    }
    Spacer(Modifier.height(16.dp))
    GlassButton("Add schedule", Modifier.fillMaxWidth(), Icons.Rounded.Add, prominent = true) { onEdit(null) }
    err?.let { Text(it, color = T.red, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
  }
}

@Composable
fun ScheduleEditor(store: Store, schedule: Schedule?, onDone: () -> Unit) {
  var name by remember { mutableStateOf(schedule?.name ?: "") }
  var time by remember { mutableStateOf(schedule?.time ?: "22:00") }
  val days = remember { mutableStateListOf<Int>().apply { addAll(schedule?.days ?: emptyList()) } }
  var targetKey by remember {
    mutableStateOf(schedule?.target?.let { if (it.kind == "all") "all" else "${it.kind}:${it.id}" } ?: "all")
  }
  var turnOn by remember { mutableStateOf((schedule?.action?.state ?: "ON") != "OFF") }
  var scene by remember { mutableStateOf(schedule?.action?.effect ?: "") }
  var bri by remember { mutableStateOf(((schedule?.action?.brightness ?: 180) / 2.55).toFloat()) }
  var confirm by remember { mutableStateOf(false) }
  var err by remember { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()

  Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    SheetHeader(if (schedule == null) "New schedule" else "Edit schedule", "What happens, and when")
    Field("Name", name, { name = it }, "Lights off, Wake up…")

    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      Text("Time", color = T.text2, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 6.dp))
      TimeButton(time) { time = it }
    }

    Caps("Days", Modifier.padding(start = 0.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      DAY_NAMES.forEachIndexed { i, n ->
        Chip(n, i in days) { if (i in days) days.remove(i) else days.add(i) }
      }
    }
    if (days.isEmpty()) Text("Every day", color = T.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, start = 2.dp))

    Caps("Control", Modifier.padding(start = 0.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Chip("All lights", targetKey == "all") { targetKey = "all" }
      store.groups.forEach { g -> Chip(g.name, targetKey == "group:${g.id}") { targetKey = "group:${g.id}" } }
      store.bulbs.forEach { b -> Chip(b.name, targetKey == "bulb:${b.id}") { targetKey = "bulb:${b.id}" } }
    }

    Caps("Action", Modifier.padding(start = 0.dp))
    Segmented(listOf("on" to "Turn on", "off" to "Turn off"), if (turnOn) "on" else "off", { turnOn = it == "on" })
    if (turnOn) {
      Caps("Scene", Modifier.padding(start = 0.dp))
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("White / keep", scene.isEmpty()) { scene = "" }
        store.scenes.forEach { s -> Chip(s.name, scene == s.name, dot = s.color.color()) { scene = s.name } }
      }
      Caps("Brightness ${bri.roundToInt()}%", Modifier.padding(start = 0.dp))
      Slider(value = bri, onValueChange = { bri = it }, valueRange = 1f..100f)
    }

    Spacer(Modifier.height(16.dp))
    GlassButton(if (schedule == null) "Add schedule" else "Save", Modifier.fillMaxWidth(), prominent = true) {
      val target: Map<String, Any?> = if (targetKey == "all") mapOf("kind" to "all")
        else targetKey.split(":", limit = 2).let { mapOf("kind" to it[0], "id" to it.getOrElse(1) { "" }) }
      val action: Map<String, Any?> = if (!turnOn) mapOf("state" to "OFF")
        else buildMap {
          put("state", "ON"); put("brightness", (bri * 2.55).roundToInt().coerceAtLeast(1))
          if (scene.isNotEmpty()) put("effect", scene)
        }
      val body = mapOf("name" to name.ifBlank { "Schedule" }, "time" to time,
        "days" to days.sorted(), "target" to target, "action" to action)
      scope.launch {
        try {
          if (schedule == null) Api.fire("POST", "/api/schedules", body) else Api.fire("PATCH", "/api/schedules/${schedule.id}", body)
          store.refresh(); onDone()
        } catch (e: Exception) { err = e.message }
      }
    }
    if (schedule != null) {
      Spacer(Modifier.height(10.dp))
      GlassButton(if (confirm) "Tap again to delete" else "Delete schedule", Modifier.fillMaxWidth(), Icons.Rounded.Delete, danger = true) {
        if (!confirm) { confirm = true; return@GlassButton }
        scope.launch { try { Api.fire("DELETE", "/api/schedules/${schedule.id}"); store.refresh(); onDone() } catch (e: Exception) { err = e.message } }
      }
    }
    err?.let { Text(it, color = T.red, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
  }
}
