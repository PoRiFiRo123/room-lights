package tech.nishitrk.lights.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tech.nishitrk.lights.Api
import tech.nishitrk.lights.Store
import tech.nishitrk.lights.logic.Bulb
import tech.nishitrk.lights.logic.GROUP_ICONS
import tech.nishitrk.lights.logic.IdentifyResult
import tech.nishitrk.lights.logic.LightGroup
import tech.nishitrk.lights.logic.ScanDevice
import tech.nishitrk.lights.logic.ScanResult
import tech.nishitrk.lights.logic.GoogleLink
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.PasswordVisualTransformation

@Composable
fun SheetHeader(title: String, meta: String? = null, trailing: @Composable () -> Unit = {}) {
  Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(title, color = T.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
      if (meta != null) Text(meta, color = T.text2, fontSize = 14.sp)
    }
    trailing()
  }
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, placeholder: String = "", secret: Boolean = false) {
  Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
    Text(label, color = T.text2, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
    Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(16.dp)).background(T.fill).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
      if (value.isEmpty()) Text(placeholder, color = T.text3, fontSize = 17.sp)
      BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = T.text, fontSize = 17.sp), cursorBrush = SolidColor(T.on),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, modifier = Modifier.fillMaxWidth())
    }
  }
}

/** Rename or remove a bulb. */
@Composable
fun BulbEditor(store: Store, bulb: Bulb, onDone: () -> Unit) {
  var name by remember { mutableStateOf(bulb.name) }
  var err by remember { mutableStateOf<String?>(null) }
  var confirm by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    SheetHeader(bulb.name, bulb.address)
    Field("Name", name, { name = it })
    Note("Move it to another room or wall in Build: select the room, then Bulb.")
    GlassButton("Save", Modifier.fillMaxWidth(), prominent = true) {
      scope.launch { try { Api.fire("PATCH", "/api/bulbs/${bulb.id}", mapOf("name" to name)); store.refresh(); onDone() } catch (e: Exception) { err = e.message } }
    }
    Spacer(Modifier.height(10.dp))
    GlassButton(if (confirm) "Tap again to remove" else "Remove bulb", Modifier.fillMaxWidth(), Icons.Rounded.Delete, danger = true) {
      if (!confirm) { confirm = true; return@GlassButton }
      scope.launch { try { Api.fire("DELETE", "/api/bulbs/${bulb.id}"); store.houseLoaded = false; store.refresh(); onDone() } catch (e: Exception) { err = e.message } }
    }
    err?.let { Text(it, color = T.red, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
  }
}

/** Make or change a group: a name, an icon and any bulbs. */
@Composable
fun GroupEditor(store: Store, group: LightGroup?, onDone: () -> Unit) {
  var name by remember { mutableStateOf(group?.name ?: "") }
  var icon by remember { mutableStateOf(group?.icon ?: "bulb") }
  val chosen = remember { mutableStateListOf<String>().apply { addAll(group?.bulbs ?: emptyList()) } }
  var err by remember { mutableStateOf<String?>(null) }
  var confirm by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    SheetHeader(if (group == null) "New group" else "Edit group", "Change it once, every bulb follows")
    Field("Name", name, { name = it }, "Movie night, Desk pair…")
    Caps("Icon", Modifier.padding(start = 0.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      GROUP_ICONS.forEach { i ->
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (i == icon) T.on else T.fill).tap { icon = i }, contentAlignment = Alignment.Center) {
          Icon(groupIcon(i), i, tint = if (i == icon) T.onAccent else T.text)
        }
      }
    }
    Caps("Bulbs", Modifier.padding(start = 0.dp))
    ListGroup {
      store.bulbs.forEachIndexed { idx, b ->
        ListRow(divider = idx > 0, onClick = { if (b.id in chosen) chosen.remove(b.id) else chosen.add(b.id) }) {
          Box(Modifier.size(24.dp).clip(CircleShape).then(if (b.id in chosen) Modifier.background(T.tint) else Modifier.border(2.dp, T.text3, CircleShape)), contentAlignment = Alignment.Center) {
            if (b.id in chosen) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
          }
          Spacer(Modifier.width(12.dp))
          Column { Text(b.name, color = T.text); Text(b.room, color = T.text2, fontSize = 13.sp) }
        }
      }
    }
    Spacer(Modifier.height(16.dp))
    GlassButton(if (group == null) "Create group" else "Save", Modifier.fillMaxWidth(), prominent = true, enabled = chosen.isNotEmpty()) {
      val body = mapOf("name" to name.ifBlank { "Group" }, "icon" to icon, "bulbs" to store.bulbs.map { it.id }.filter { it in chosen })
      scope.launch {
        try {
          if (group == null) Api.fire("POST", "/api/groups", body) else Api.fire("PATCH", "/api/groups/${group.id}", body)
          store.refresh(); onDone()
        } catch (e: Exception) { err = e.message }
      }
    }
    if (group != null) {
      Spacer(Modifier.height(10.dp))
      GlassButton(if (confirm) "Tap again to delete" else "Delete group", Modifier.fillMaxWidth(), Icons.Rounded.Delete, danger = true) {
        if (!confirm) { confirm = true; return@GlassButton }
        scope.launch { try { Api.fire("DELETE", "/api/groups/${group.id}"); store.refresh(); onDone() } catch (e: Exception) { err = e.message } }
      }
    }
    err?.let { Text(it, color = T.red, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
  }
}

/** Add a bulb: scan, tap one, it blinks, name it and pick its room. */
@Composable
fun AddBulbFlow(store: Store, preselectSpace: String? = null, onGoogle: () -> Unit = {}, onDone: () -> Unit) {
  var result by remember { mutableStateOf<ScanResult?>(null) }
  var scanning by remember { mutableStateOf(false) }
  var showAll by remember { mutableStateOf(false) }
  var picked by remember { mutableStateOf<ScanDevice?>(null) }
  val scope = rememberCoroutineScope()
  fun scan() {
    scope.launch {
      scanning = true
      result = try { Api.call("POST", "/api/scan", mapOf("show_all" to showAll)) } catch (e: Exception) { ScanResult(emptyList(), e.message, null) }
      scanning = false
    }
  }
  LaunchedEffect(Unit) { scan() }

  val dev = picked
  if (dev != null) { ConfirmBulb(store, dev, preselectSpace, onBack = { picked = null }, onDone = onDone); return }

  Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    SheetHeader("Add a bulb", "Switch it on. New WiZ bulb? Set it up in the WiZ app first.")
    val r = result
    if (scanning || r == null) {
      Column(Modifier.fillMaxWidth().padding(vertical = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = T.text, strokeWidth = 3.dp, modifier = Modifier.size(26.dp))
        Text("Looking for bulbs nearby…", color = T.text2, modifier = Modifier.padding(top = 14.dp))
      }
    } else {
      r.error?.let { Note(it) }
      if (r.matching == false && !showAll && r.devices.isNotEmpty()) Note("Philips WiZ bulbs on your Wi-Fi show here. A new one? Set it up once in the WiZ app, then scan again.")
      ListGroup {
        if (r.devices.isEmpty()) ListRow(divider = false) { Text("No bulbs found", color = T.text2) }
        r.devices.forEachIndexed { i, d ->
          ListRow(divider = i > 0, onClick = { picked = d }) {
            Icon(Icons.Rounded.Bluetooth, null, tint = T.text2)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name.ifBlank { "Unnamed device" }, color = T.text)
                if (d.likely) Text(if (d.demo == true) "DEMO" else "BULB", color = T.on, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                  modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(50)).background(T.on.copy(alpha = 0.18f)).padding(horizontal = 8.dp, vertical = 2.dp))
              }
              Text(d.address, color = T.text2, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
            SignalBars(d.rssi)
          }
        }
      }
      Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassButton("Scan again", Modifier.weight(1f), Icons.Rounded.Refresh) { scan() }
        GlassButton(if (showAll) "Likely only" else "Show all", Modifier.weight(1f)) { showAll = !showAll; scan() }
      }
    }
    Spacer(Modifier.height(14.dp))
    ListGroup {
      ListRow(divider = false, onClick = onGoogle) {
        SettingsIcon(Icons.Rounded.Link, Color(0xFF4285F4)); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text("A light in Google Home", color = T.text)
          Text("For bulbs Frame can't reach, like Crompton", color = T.text2, fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = T.text3)
      }
    }
  }
}

/** A bulb only Google Home can reach (like Crompton): Frame sends Google sentences through Home Assistant. */
@Composable
fun AddGoogleBulb(store: Store, preselectSpace: String?, onLink: () -> Unit, onDone: () -> Unit) {
  var gname by remember { mutableStateOf("") }
  var name by remember { mutableStateOf("") }
  var space by remember { mutableStateOf(preselectSpace ?: "") }
  var err by remember { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()
  Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    SheetHeader("A light in Google Home", "On, off, brightness, colour and white. No scenes or music.")
    if (store.status?.google?.linked != true) {
      Note("Link Google Home first. Frame reaches Google through Home Assistant on Frame and its Google Assistant SDK integration.")
      GlassButton("Link Google Home", Modifier.fillMaxWidth().padding(top = 8.dp), prominent = true) { onLink() }
      return@Column
    }
    Field("Its name in Google Home", gname, { gname = it }, "Crompton bulb")
    Field("Name here (optional)", name, { name = it }, "Same as in Google Home")
    val spaces = store.sortedFloors.flatMap { f -> f.spaces.filter { it.kind != "stairs" }.map { f to it } }
    if (spaces.isNotEmpty()) {
      Caps("Room", Modifier.padding(start = 0.dp))
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Decide later", space.isEmpty()) { space = "" }
        spaces.forEach { (f, s) -> Chip(if (store.house.floors.size > 1) "${s.name} · ${f.name.removeSuffix(" floor")}" else s.name, space == s.id) { space = s.id } }
      }
    }
    GlassButton("Add light", Modifier.fillMaxWidth().padding(top = 18.dp), prominent = true) {
      val gn = gname.trim()
      if (gn.isEmpty()) { err = "Type the light's name exactly as Google Home shows it."; return@GlassButton }
      val body = mutableMapOf<String, Any?>("google_name" to gn, "name" to name.trim().ifEmpty { gn })
      if (space.isNotEmpty()) body["space"] = space
      scope.launch { try { Api.fire("POST", "/api/bulbs", body); store.houseLoaded = false; store.refresh(); onDone() } catch (e: Exception) { err = e.message } }
    }
    err?.let { Text(it, color = T.red, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
  }
}

/** Settings › Google Home: where Home Assistant is, and its access token (web: openGoogle in js/app.js). */
@Composable
fun GoogleLinkScreen(store: Store) {
  var link by remember { mutableStateOf<GoogleLink?>(null) }
  var url by remember { mutableStateOf("http://localhost:8123") }
  var token by remember { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var msg by remember { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()
  LaunchedEffect(Unit) {
    try { val l: GoogleLink = Api.get("/api/google"); link = l; l.url?.let { url = it } } catch (e: Exception) { msg = e.message }
  }
  val l = link
  val state = when {
    l == null -> "…"
    l.demo == true -> "Demo: pretend link"
    !l.linked -> "Not linked"
    l.ok == true -> "Linked and working"
    else -> l.error ?: "Linked, not checked"
  }
  Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    SheetHeader("Google Home", state)
    Note("For lights Frame can't reach (like Crompton). Frame asks Home Assistant to tell Google, as if you'd said it.\n" +
      "1. In Home Assistant: Add Integration › Google Assistant SDK.\n2. Your profile › Security › Long-lived access tokens › Create token.\n3. Paste it here.")
    Field("Home Assistant address", url, { url = it }, "http://localhost:8123")
    Field("Access token", token, { token = it }, if (l?.linked == true) "Saved. Paste a new one to replace it" else "Paste the token", secret = true)
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      if (l?.linked == true && l.demo != true) GlassButton("Unlink", Modifier.weight(1f), danger = true, enabled = !busy) {
        scope.launch { busy = true; try { link = Api.call("DELETE", "/api/google", emptyMap<String, Any?>()); msg = "Unlinked."; store.refresh() } catch (e: Exception) { msg = e.message }; busy = false }
      }
      GlassButton(if (l?.linked == true) "Save and test" else "Link", Modifier.weight(1f), prominent = true, enabled = !busy) {
        scope.launch {
          busy = true
          try {
            val r: GoogleLink = Api.call("PUT", "/api/google", mapOf("url" to url.trim(), "token" to token.trim()))
            link = r; token = ""
            msg = if (r.ok == true) "Google Home linked." else r.error ?: "Saved, but the test failed."
            store.refresh()
          } catch (e: Exception) { msg = e.message }
          busy = false
        }
      }
    }
    msg?.let { Text(it, color = T.text2, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp)) }
  }
}

@Composable
fun SignalBars(rssi: Int?) {
  val n = when { rssi == null -> 1; rssi > -60 -> 4; rssi > -70 -> 3; rssi > -82 -> 2; else -> 1 }
  Row(Modifier.height(14.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
    (1..4).forEach { i -> Box(Modifier.size(3.dp, (i * 3.5).dp).clip(RoundedCornerShape(1.dp)).background(if (i <= n) T.text else T.text3)) }
  }
}

@Composable
private fun ConfirmBulb(store: Store, device: ScanDevice, preselectSpace: String?, onBack: () -> Unit, onDone: () -> Unit) {
  var name by remember { mutableStateOf("") }
  var space by remember { mutableStateOf(preselectSpace ?: "") }
  var note by remember { mutableStateOf<String?>(null) }
  var blinking by remember { mutableStateOf(true) }
  var err by remember { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()
  fun blink() {
    scope.launch {
      blinking = true
      note = try { val r: IdentifyResult = Api.call("POST", "/api/identify", mapOf("address" to device.address)); if (r.mock == true) "Demo bulb: the blink shows in Frame's log." else null } catch (e: Exception) { e.message }
      blinking = false
    }
  }
  LaunchedEffect(device) { blink() }
  Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    SheetHeader(if (blinking) "Blinking…" else "Did it blink?", if (blinking) "Watch your lights" else "If another light blinked, go back")
    note?.let { Note(it) }
    Field("Name", name, { name = it }, "Ceiling, Desk lamp…")
    val spaces = store.sortedFloors.flatMap { f -> f.spaces.filter { it.kind != "stairs" }.map { f to it } }
    if (spaces.isNotEmpty()) {
      Caps("Room", Modifier.padding(start = 0.dp))
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Decide later", space.isEmpty()) { space = "" }
        spaces.forEach { (f, s) -> Chip(if (store.house.floors.size > 1) "${s.name} · ${f.name.removeSuffix(" floor")}" else s.name, space == s.id) { space = s.id } }
      }
    }
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      GlassButton("Back", Modifier.weight(1f)) { onBack() }
      GlassButton("Add bulb", Modifier.weight(1f), prominent = true) {
        val body = mutableMapOf<String, Any?>("address" to device.address, "name" to name.ifBlank { "Bulb ${store.bulbs.size + 1}" })
        if (space.isNotEmpty()) body["space"] = space
        scope.launch { try { Api.fire("POST", "/api/bulbs", body); store.houseLoaded = false; store.refresh(); onDone() } catch (e: Exception) { err = e.message } }
      }
    }
    GlassButton("Blink again", Modifier.fillMaxWidth().padding(top = 10.dp), Icons.Rounded.FlashOn) { blink() }
    err?.let { Text(it, color = T.red, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
  }
}
