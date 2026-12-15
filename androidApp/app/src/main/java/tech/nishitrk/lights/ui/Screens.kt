package tech.nishitrk.lights.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tech.nishitrk.lights.Sheet
import tech.nishitrk.lights.Store
import tech.nishitrk.lights.logic.Kinds
import tech.nishitrk.lights.logic.LightColor
import tech.nishitrk.lights.logic.Summary
import tech.nishitrk.lights.logic.Target

@Composable
fun LargeTitle(title: String, sub: String? = null, action: (@Composable () -> Unit)? = null) {
  Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
    Column(Modifier.weight(1f)) {
      Text(title, color = T.text, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
      if (sub != null) Text(sub, color = T.text2, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))
    }
    action?.invoke()
  }
}

@Composable
fun RoundGlassButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
  Box(Modifier.size(44.dp).glass(50.dp).tap(onClick), contentAlignment = Alignment.Center) { Icon(icon, desc, tint = T.text) }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, button: String? = null, onButton: () -> Unit = {}) {
  Column(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(T.on.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
      Icon(icon, null, tint = T.on, modifier = Modifier.size(38.dp))
    }
    Text(title, color = T.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
    Text(body, color = T.text2, textAlign = TextAlign.Center)
    if (button != null) GlassButton(button, Modifier.padding(top = 18.dp), Icons.Rounded.Add, prominent = true, onClick = onButton)
  }
}

// ---------------------------------------------------------------- Home: the 3D house

@Composable
fun HomeScreen(store: Store, open: (Sheet) -> Unit) {
  var floor by rememberSaveable { mutableStateOf("") }
  var fitToken by remember { mutableIntStateOf(0) }
  var hint by remember { mutableStateOf(true) }
  LaunchedEffect(Unit) { delay(3500); hint = false }
  val floors = store.sortedFloors
  val empty = floors.none { it.spaces.isNotEmpty() }
  Box(Modifier.fillMaxSize()) {
    if (store.houseLoaded && !empty) {
      House3D(store.house, store.bulbs, floor.ifEmpty { null }, null, fitToken, modifier = Modifier.fillMaxSize()) { p ->
        when (p) {
          is Pick.BulbHit -> store.bulbs.firstOrNull { it.id == p.bulb }?.let { open(Sheet.Control(Target("bulb", it.id, it.name))) }
          is Pick.SpaceHit -> store.space(p.space)?.let { (f, s) -> open(Sheet.Control(Target("space", s.id, s.name, Kinds.icon(s.kind), f.name))) }
          Pick.None -> {}
        }
      }
    } else if (store.houseLoaded) {
      Box(Modifier.fillMaxSize().padding(top = 160.dp)) {
        EmptyState(Icons.Rounded.Apartment, "Build your home", "Draw your rooms in Build, then put each bulb on its wall. Tap a light in 3D to change it.")
      }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
      Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.glass(26.dp).padding(horizontal = 16.dp, vertical = 10.dp)) {
          Text("Home", color = T.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
          val on = store.bulbs.count { it.state.isOn }
          Text(if (store.bulbs.isEmpty()) "No lights yet" else if (on > 0) "$on light${if (on > 1) "s" else ""} on" else "All off", color = T.text2, fontSize = 14.sp)
        }
        Spacer(Modifier.weight(1f))
        if (floors.size > 1) Row(Modifier.glass(50.dp).padding(4.dp)) {
          (listOf("" to "All") + floors.map { it.id to it.name.removeSuffix(" floor") }).forEach { (id, n) ->
            Box(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(if (floor == id) T.fill else Color.Transparent)
              .tap { floor = id }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
              Text(n, color = if (floor == id) T.text else T.text2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
          }
        }
      }
      if (hint && !empty && store.houseLoaded) Text("Tap a light or a room", color = T.text2, fontSize = 13.sp,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp).glass(50.dp).padding(horizontal = 12.dp, vertical = 6.dp))
      Spacer(Modifier.weight(1f))
      LazyRow(Modifier.padding(bottom = 96.dp).navigationBarsPadding(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
          val all = Target("all", null, "Everything", "power")
          LightTile(if (Summary(store.bulbs).on) "Turn all off" else "Turn all on", groupIcon("power"), store.bulbs, { store.toggle(all) }, { open(Sheet.Control(all)) },
            Modifier.width(168.dp), "${store.bulbs.size} lights", floating = true)
        }
        items(store.groups, key = { "g" + it.id }) { g ->
          val t = Target("group", g.id, g.name, g.icon ?: "bulb")
          LightTile(g.name, groupIcon(g.icon), store.bulbsFor(t), { store.toggle(t) }, { open(Sheet.Control(t)) }, Modifier.width(168.dp), floating = true)
        }
        val rooms = floors.filter { floor.isEmpty() || it.id == floor }.flatMap { f -> f.spaces.map { f to it } }
          .map { (f, s) -> Target("space", s.id, s.name, Kinds.icon(s.kind), f.name) }.filter { store.bulbsFor(it).isNotEmpty() }
        items(rooms, key = { "s" + it.id }) { t ->
          LightTile(t.title, groupIcon(t.icon), store.bulbsFor(t), { store.toggle(t) }, { open(Sheet.Control(t)) }, Modifier.width(168.dp), floating = true)
        }
      }
    }
  }
}

// ---------------------------------------------------------------- Lights

@Composable
fun LightsScreen(store: Store, open: (Sheet) -> Unit) {
  val bulbs = store.bulbs
  val on = bulbs.count { it.state.isOn }
  LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize().statusBarsPadding(),
    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item(span = { GridItemSpan(2) }) {
      LargeTitle("Lights", if (bulbs.isEmpty()) null else "$on of ${bulbs.size} on") { RoundGlassButton(Icons.Rounded.Add, "Add bulb") { open(Sheet.AddBulb()) } }
    }
    if (bulbs.isEmpty()) item(span = { GridItemSpan(2) }) {
      EmptyState(Icons.Rounded.Lightbulb, "No lights yet", "Switch a new bulb on, then add it here.", "Add bulb") { open(Sheet.AddBulb()) }
    }
    val placed = store.house.fixtures.mapNotNull { it.bulb }.toSet()
    for (f in store.sortedFloors) {
      val rooms = f.spaces.filter { store.bulbsFor(Target("space", it.id, "")).isNotEmpty() }
      if (rooms.isNotEmpty() && store.house.floors.size > 1) item(span = { GridItemSpan(2) }) {
        Text(f.name.uppercase(), color = T.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 18.dp, start = 4.dp))
      }
      for (s in rooms) {
        val t = Target("space", s.id, s.name, Kinds.icon(s.kind), f.name)
        val bs = store.bulbsFor(t)
        item(span = { GridItemSpan(2) }, key = "h" + s.id) {
          Row(Modifier.padding(top = 14.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(s.name, color = T.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IosSwitch(Summary(bs).on, { store.send(t, mapOf("state" to if (it) "ON" else "OFF")) })
          }
        }
        items(bs, key = { "b" + it.id }) { b ->
          val bt = Target("bulb", b.id, b.name)
          LightTile(b.name, groupIcon("bulb"), listOf(b), { store.toggle(bt) }, { open(Sheet.Control(bt)) })
        }
      }
    }
    val loose = bulbs.filter { it.id !in placed }
    if (loose.isNotEmpty()) {
      item(span = { GridItemSpan(2) }) {
        Column(Modifier.padding(top = 14.dp, start = 4.dp)) {
          Text("Not placed yet", color = T.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
          Text("Put them on a wall in Build", color = T.text2, fontSize = 14.sp)
        }
      }
      items(loose, key = { "l" + it.id }) { b ->
        val bt = Target("bulb", b.id, b.name)
        LightTile(b.name, groupIcon("bulb"), listOf(b), { store.toggle(bt) }, { open(Sheet.Control(bt)) })
      }
    }
  }
}

// ---------------------------------------------------------------- Groups

@Composable
fun GroupsScreen(store: Store, open: (Sheet) -> Unit) {
  LazyVerticalGrid(GridCells.Adaptive(160.dp), Modifier.fillMaxSize().statusBarsPadding(),
    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item(span = { GridItemSpan(maxLineSpan) }) {
      LargeTitle("Groups", "Any bulbs, from any room, as one light") { RoundGlassButton(Icons.Rounded.Add, "New group") { open(Sheet.EditGroup(null)) } }
    }
    if (store.groups.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
      EmptyState(Icons.Rounded.Hub, "Make a group", "Pick two or more bulbs. Change the group's colour and every bulb in it follows.", "New group") { open(Sheet.EditGroup(null)) }
    }
    items(store.groups, key = { it.id }) { g ->
      val t = Target("group", g.id, g.name, g.icon ?: "bulb")
      val bs = store.bulbsFor(t); val s = Summary(bs)
      val cols = bs.filter { it.state.isOn }.map { LightColor.of(it.state).color() }
      Column(
        Modifier.defaultMinSize(minHeight = 160.dp).card(26.dp)
          .drawBehind {
            cols.getOrNull(0)?.let { drawCircle(Brush.radialGradient(listOf(it.copy(alpha = 0.55f), Color.Transparent), Offset(size.width * 0.2f, size.height * 0.25f), size.width), size.width, Offset(size.width * 0.2f, size.height * 0.25f)) }
            cols.getOrNull(1)?.let { drawCircle(Brush.radialGradient(listOf(it.copy(alpha = 0.5f), Color.Transparent), Offset(size.width * 0.85f, size.height * 0.8f), size.width), size.width, Offset(size.width * 0.85f, size.height * 0.8f)) }
          }
          .tapHold(onTap = { store.toggle(t) }, onLongPress = { open(Sheet.Control(t)) }).padding(18.dp),
      ) {
        Row(verticalAlignment = Alignment.Top) {
          GlowIcon(groupIcon(g.icon), s.on, cols.firstOrNull() ?: T.on)
          Spacer(Modifier.weight(1f))
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            bs.take(6).forEach { b -> Box(Modifier.size(10.dp).clip(CircleShape).background(if (b.state.isOn) LightColor.of(b.state).color() else T.fill)) }
          }
        }
        Spacer(Modifier.height(34.dp))
        Text(g.name, color = T.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("${bs.size} bulbs · ${if (s.on) (if (s.isScene) s.lead.effect else if (s.lead.effect == "music") "Music" else "${s.percent}%") else "Off"}", color = T.text2, fontSize = 14.sp)
      }
    }
  }
}
