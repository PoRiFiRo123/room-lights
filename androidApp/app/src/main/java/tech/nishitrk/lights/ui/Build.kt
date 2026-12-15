package tech.nishitrk.lights.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoorFront
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Stairs
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.Window
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tech.nishitrk.lights.Api
import tech.nishitrk.lights.Sheet
import tech.nishitrk.lights.Store
import tech.nishitrk.lights.logic.Fixture
import tech.nishitrk.lights.logic.Floor
import tech.nishitrk.lights.logic.Geometry
import tech.nishitrk.lights.logic.House
import tech.nishitrk.lights.logic.Kinds
import tech.nishitrk.lights.logic.LightColor
import tech.nishitrk.lights.logic.Opening
import tech.nishitrk.lights.logic.Space
import tech.nishitrk.lights.logic.Target
import tech.nishitrk.lights.logic.newId
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private sealed class Panel { data object Inspector : Panel(); data class Attach(val wall: String) : Panel(); data class Place(val wall: String) : Panel(); data object Floors : Panel() }

/** Build: draw the house on a plan (or look at it in 3D), floor by floor (web: renderBuild in js/app.js). */
@Composable
fun BuildScreen(store: Store, open: (Sheet) -> Unit, onBack: (() -> Unit)? = null) {
  val floors = store.sortedFloors
  var floorId by rememberSaveable { mutableStateOf("") }
  if (floors.none { it.id == floorId }) floorId = floors.firstOrNull()?.id ?: ""
  var threeD by remember { mutableStateOf(false) }
  var selected by remember { mutableStateOf<String?>(null) }
  var panel by remember { mutableStateOf<Panel?>(null) }
  var fitToken by remember { mutableIntStateOf(0) }
  val floor = floors.firstOrNull { it.id == floorId }
  val scope = rememberCoroutineScope()
  if (selected != null && store.space(selected) == null) { selected = null }
  LaunchedEffect(selected) { if (selected != null && panel == null) panel = Panel.Inspector; if (selected == null && panel !is Panel.Floors) panel = null }

  fun addFree(kind: String) {
    val f = store.house.floors.firstOrNull { it.id == floorId } ?: return
    val (w, d) = Kinds.defaultSize(kind)
    val right = if (f.spaces.isEmpty()) 0.0 else f.spaces.maxOf { it.x + it.w } + 0.6
    val top = if (f.spaces.isEmpty()) 0.0 else f.spaces.minOf { it.y }
    val s = Space(newId("s"), Kinds.niceName(kind), kind, Geometry.snap(right), Geometry.snap(top), w, d, if (kind == "stairs") "n" else null)
    store.edit { h -> store.mapFloor(h, f.id) { it.copy(spaces = it.spaces + s) } }
    if (f.spaces.isEmpty()) fitToken++
    selected = s.id; panel = Panel.Inspector
  }

  BoxWithConstraints(Modifier.fillMaxSize()) {
    val maxH = maxHeight
    if (floor != null) {
      if (threeD) {
        House3D(store.house, store.bulbs, floor.id, selected, fitToken, modifier = Modifier.fillMaxSize()) { p ->
          selected = when (p) { is Pick.BulbHit -> p.space; is Pick.SpaceHit -> p.space; Pick.None -> null }
        }
      } else {
        PlanCanvas(store, floor.id, selected, fitToken, Modifier.fillMaxSize(), onSelect = { selected = it }, onAttach = { w -> panel = Panel.Attach(w) })
      }
      if (floor.spaces.isEmpty()) Box(Modifier.fillMaxSize().padding(top = 150.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
          EmptyState(Icons.Rounded.GridOn, if (store.house.floors.size > 1) "An empty floor" else "Start with one room",
            "Then tap the yellow + on any wall to add the next room, stairs or a balcony there.")
          if (store.house.floors.none { it.spaces.isNotEmpty() }) GlassButton("Use an example house") {
            scope.launch {
              try {
                val ex: House = Api.get("/static/example-house.json")
                store.edit { it.copy(floors = ex.floors, fixtures = emptyList()) }
                floorId = ex.floors.firstOrNull()?.id ?: floorId; fitToken++
              } catch (e: Exception) { store.error = e.message }
            }
          }
        }
      }
    }
    // top bar: floors, undo, plan/3D
    Row(Modifier.statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      if (onBack != null) {
        Box(Modifier.size(44.dp).glass(50.dp).tap(onBack), contentAlignment = Alignment.Center) {
          Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to Settings", tint = T.text)
        }
        Spacer(Modifier.width(8.dp))
      }
      Row(Modifier.weight(1f).glass(50.dp).horizontalScroll(rememberScrollState()).padding(4.dp)) {
        floors.forEach { f ->
          Box(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(if (f.id == floorId) T.fill else Color.Transparent)
            .tap { floorId = f.id; selected = null }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(f.name, color = if (f.id == floorId) T.text else T.text2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
          }
        }
        Box(Modifier.size(36.dp).tap { selected = null; panel = Panel.Floors }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Layers, "Floors", tint = T.text2) }
      }
      Spacer(Modifier.width(8.dp))
      Box(Modifier.size(44.dp).glass(50.dp).tap { store.undo() }, contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Rounded.Undo, "Undo", tint = if (store.canUndo) T.text else T.text3)
      }
      Spacer(Modifier.width(8.dp))
      Box(Modifier.size(44.dp).glass(50.dp).tap { threeD = !threeD; fitToken++ }, contentAlignment = Alignment.Center) {
        Icon(if (threeD) Icons.Rounded.GridOn else Icons.Rounded.ViewInAr, if (threeD) "Plan" else "3D", tint = T.text)
      }
    }
    if (store.saveText.isNotEmpty()) Text(store.saveText, color = T.text2, fontSize = 12.sp,
      modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 60.dp, end = 14.dp).glass(50.dp).padding(horizontal = 10.dp, vertical = 5.dp))

    val p = panel
    if (p == null) {
      Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp).glass(50.dp).padding(5.dp)) {
        ToolButton("Room", Icons.Rounded.Add) { addFree("room") }
        ToolButton("Stairs", Icons.Rounded.Stairs) { addFree("stairs") }
        ToolButton(null, Icons.Rounded.CenterFocusStrong) { fitToken++ }
      }
    } else {
      // the inspector floats above the tab bar and leaves the top half of the plan free
      Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = 92.dp)
        .heightIn(max = maxH * 0.44f).fillMaxWidth().glass(34.dp, T.sheet.copy(alpha = 0.75f)).verticalScroll(rememberScrollState()).padding(18.dp)) {
        when (p) {
          Panel.Inspector -> selected?.let { Inspector(store, it, onClose = { selected = null }, onAttach = { w -> panel = Panel.Attach(w) },
            onPlace = { w -> panel = Panel.Place(w) }, onControl = { t -> open(Sheet.Control(t)) }, onDeleted = { selected = null }) }
          is Panel.Attach -> selected?.let { AttachPanel(store, it, p.wall, onBack = { panel = Panel.Inspector }) { newId -> selected = newId; panel = Panel.Inspector } }
          is Panel.Place -> selected?.let { PlacePanel(store, it, p.wall, onBack = { panel = Panel.Inspector }, onNew = { open(Sheet.AddBulb(it)) }) { panel = Panel.Inspector } }
          Panel.Floors -> FloorsPanel(store, onClose = { panel = null }) { floorId = it }
        }
      }
    }
  }
}

@Composable
private fun ToolButton(text: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
  Row(Modifier.height(42.dp).clip(RoundedCornerShape(50)).tap(onClick).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, text ?: "Fit", tint = T.text, modifier = Modifier.size(20.dp))
    if (text != null) { Spacer(Modifier.width(6.dp)); Text(text, color = T.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
  }
}

@Composable
private fun KindChips(selected: String, onPick: (String) -> Unit) {
  Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Kinds.all.forEach { (k, n) -> Chip(n, k == selected) { onPick(k) } }
  }
}

// ---------------------------------------------------------------- the plan

/** Plan colours for light and dark (web: --plan-* and --k-* in app.css, iPhone: PlanView.Palette). */
private class PlanPal(val bg: Color, val line: Color, val wall: Color, val rail: Color, val text: Color, val fills: Map<String, Color>)
private val PLAN_DARK = PlanPal(Color(0xFF0A0B0E), Color.White, Color(0xFFECE8DF), Color(0xFF9AA3AD), Color.White,
  mapOf("room" to Color(0xFF3A2F26), "hall" to Color(0xFF2F2C29), "kitchen" to Color(0xFF263236), "bath" to Color(0xFF223443), "stairs" to Color(0xFF33291F), "balcony" to Color(0xFF2A2E33)))
private val pal: PlanPal get() = if (T.dark) PLAN_DARK else PLAN_LIGHT
private val PLAN_LIGHT = PlanPal(Color(0xFFFBFBFD), Color.Black, Color(0xFF3A3A3C), Color(0xFF8E8E93), Color(0xFF1C1C1E),
  mapOf("room" to Color(0xFFF1E7DB), "hall" to Color(0xFFECEBE8), "kitchen" to Color(0xFFE1EDF0), "bath" to Color(0xFFDDE9F5), "stairs" to Color(0xFFEEE2D3), "balcony" to Color(0xFFE6E9ED)))

private sealed class Drag {
  data class Pan(val tx0: Float, val ty0: Float, var moved: Boolean = false) : Drag()
  data class Move(val id: String, val x0: Double, val y0: Double, var moved: Boolean = false) : Drag()
  data class Resize(val id: String, val handle: String, val w0: Double, val d0: Double) : Drag()
  data class Add(val wall: String) : Drag()
}

/** Build's top-down plan (web: js/plan.js): drag rooms (they snap), resize from the handles, + on a wall to attach, pinch to zoom. */
@Composable
fun PlanCanvas(store: Store, floorId: String, selected: String?, fitToken: Int, modifier: Modifier, onSelect: (String?) -> Unit, onAttach: (String) -> Unit) {
  var scale by remember { mutableFloatStateOf(120f) }
  var tx by remember { mutableFloatStateOf(0f) }
  var ty by remember { mutableFloatStateOf(0f) }
  var size by remember { mutableStateOf(IntSize.Zero) }
  val measurer = rememberTextMeasurer()
  val density = androidx.compose.ui.platform.LocalDensity.current.density
  val floor = store.house.floors.firstOrNull { it.id == floorId }

  fun fit() {
    val w = size.width.toFloat().takeIf { it > 0 } ?: return; val h = size.height.toFloat()
    val f = store.house.floors.firstOrNull { it.id == floorId }
    if (f == null || f.spaces.isEmpty()) { scale = 46 * density; tx = w / 2; ty = h * 0.42f; return }
    val x0 = f.spaces.minOf { it.x }; val y0 = f.spaces.minOf { it.y }; val x1 = f.spaces.maxOf { it.x + it.w }; val y1 = f.spaces.maxOf { it.y + it.d }
    val top = 80 * density; val bottom = 170 * density
    val s = min((w - 60 * density) / (x1 - x0 + 1.4).toFloat(), (h - top - bottom) / (y1 - y0 + 1.4).toFloat()).coerceIn(14 * density, 140 * density)
    scale = s; tx = w / 2 - ((x0 + x1) / 2).toFloat() * s; ty = top + (h - top - bottom) / 2 - ((y0 + y1) / 2).toFloat() * s
  }
  LaunchedEffect(fitToken, floorId, size, store.houseLoaded) { fit() }
  LaunchedEffect(selected) {
    // keep the selected room and its + buttons above the inspector (the lower half)
    val sp = store.space(selected)?.second ?: return@LaunchedEffect
    val w = size.width.toFloat(); val h = size.height.toFloat(); val top = 76 * density; val bottom = h * 0.5f
    val fitS = min((w - 100 * density) / sp.w.toFloat(), (bottom - top - 80 * density) / sp.d.toFloat())
    if (scale > fitS) scale = max(12 * density, fitS)
    val x0 = sp.x.toFloat() * scale + tx - 40 * density; val x1 = (sp.x + sp.w).toFloat() * scale + tx + 40 * density
    val y0 = sp.y.toFloat() * scale + ty - 40 * density; val y1 = (sp.y + sp.d).toFloat() * scale + ty + 40 * density
    if (x0 < 10 || x1 > w - 10) tx += w / 2 - (x0 + x1) / 2
    if (y0 < top || y1 > bottom) ty += (top + bottom) / 2 - (y0 + y1) / 2
  }

  fun X(x: Double) = x.toFloat() * scale + tx
  fun Y(y: Double) = y.toFloat() * scale + ty
  fun rectOf(sp: Space) = Rect(X(sp.x), Y(sp.y), X(sp.x + sp.w), Y(sp.y + sp.d))
  fun plus(sp: Space): List<Pair<String, Offset>> { val r = rectOf(sp); val off = 26 * density
    return listOf("n" to Offset(r.center.x, r.top - off), "e" to Offset(r.right + off, r.center.y), "s" to Offset(r.center.x, r.bottom + off), "w" to Offset(r.left - off, r.center.y)) }
  fun handles(sp: Space): List<Pair<String, Offset>> { val r = rectOf(sp)
    return listOf("e" to Offset(r.right, r.top + r.height * 0.25f), "s" to Offset(r.left + r.width * 0.25f, r.bottom), "se" to Offset(r.right, r.bottom)) }

  Canvas(modifier.background(pal.bg).onSizeChanged { size = it }.pointerInput(floorId, selected) {
    awaitEachGesture {
      val down = awaitFirstDown()
      val f = store.house.floors.firstOrNull { it.id == floorId } ?: return@awaitEachGesture
      val p = down.position
      val sel = f.spaces.firstOrNull { it.id == selected }
      var drag: Drag = run {
        if (sel != null) {
          plus(sel).firstOrNull { hypot(it.second.x - p.x, it.second.y - p.y) < 22 * density }?.let { return@run Drag.Add(it.first) }
          handles(sel).firstOrNull { hypot(it.second.x - p.x, it.second.y - p.y) < 18 * density }?.let { return@run Drag.Resize(sel.id, it.first, sel.w, sel.d) }
        }
        f.spaces.lastOrNull { rectOf(it).inflate(4 * density).contains(p) }?.let { Drag.Move(it.id, it.x, it.y) } ?: Drag.Pan(tx, ty)
      }
      if (drag is Drag.Move || drag is Drag.Resize) store.snapshot()
      var pinch: Triple<Float, Float, Offset>? = null   // start distance, start scale, last midpoint
      while (true) {
        val ev = awaitPointerEvent()
        val pressed = ev.changes.filter { it.pressed }
        if (pressed.isEmpty()) break
        if (pressed.size >= 2) {
          val a = pressed[0].position; val b = pressed[1].position
          val d = hypot(a.x - b.x, a.y - b.y); val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
          val pz = pinch ?: Triple(d, scale, mid).also { pinch = it }
          val ns = (pz.second * d / pz.first).coerceIn(12 * density, 180 * density)
          tx = mid.x - (mid.x - tx) * ns / scale; ty = mid.y - (mid.y - ty) * ns / scale
          tx += mid.x - pz.third.x; ty += mid.y - pz.third.y
          pinch = Triple(pz.first, pz.second, mid)
          scale = ns
          drag = Drag.Pan(tx, ty, true)
          ev.changes.forEach { it.consume() }
          continue
        }
        val ch = pressed[0]; ch.consume()
        val dx = ch.position.x - p.x; val dy = ch.position.y - p.y
        when (val dr = drag) {
          is Drag.Pan -> if (pinch == null) { tx = dr.tx0 + dx; ty = dr.ty0 + dy; if (hypot(dx, dy) > 4 * density) dr.moved = true }
          is Drag.Move -> if (dr.moved || hypot(dx, dy) > 6 * density) {
            if (!dr.moved) { dr.moved = true; if (selected != dr.id) onSelect(dr.id) }
            store.editLive { h ->
              store.mapSpace(h, dr.id) { s0 ->
                val moved = s0.copy(x = dr.x0 + dx / scale, y = dr.y0 + dy / scale)
                val fl = h.floors.first { fl -> fl.spaces.any { it.id == dr.id } }
                val m = Geometry.magnet(fl, moved); moved.copy(x = m.first, y = m.second)
              }
            }
          }
          is Drag.Resize -> store.editLive { h ->
            store.mapSpace(h, dr.id) { s0 ->
              s0.copy(w = if (dr.handle != "s") ((Geometry.snap(dr.w0 + dx / scale) * 100).roundToInt() / 100.0).coerceIn(0.6, 40.0) else s0.w,
                d = if (dr.handle != "e") ((Geometry.snap(dr.d0 + dy / scale) * 100).roundToInt() / 100.0).coerceIn(0.6, 40.0) else s0.d)
            }
          }
          is Drag.Add -> {}
        }
      }
      when (val dr = drag) {
        is Drag.Add -> onAttach(dr.wall)
        is Drag.Move -> if (dr.moved) store.changed() else onSelect(dr.id)
        is Drag.Resize -> store.changed()
        is Drag.Pan -> if (!dr.moved) onSelect(null)
      }
    }
  }) {
    val f = floor ?: return@Canvas
    // grid
    val step = if (scale < 22 * density) 2.0 else if (scale < 40 * density) 1.0 else 0.5
    var gx = kotlin.math.floor((-tx / scale) / step) * step
    while (gx <= (this.size.width - tx) / scale) {
      val major = kotlin.math.abs(gx % 1.0) < 1e-6
      drawLine(pal.line.copy(alpha = if (major) 0.08f else 0.035f), Offset(X(gx), 0f), Offset(X(gx), this.size.height)); gx += step
    }
    var gy = kotlin.math.floor((-ty / scale) / step) * step
    while (gy <= (this.size.height - ty) / scale) {
      val major = kotlin.math.abs(gy % 1.0) < 1e-6
      drawLine(pal.line.copy(alpha = if (major) 0.08f else 0.035f), Offset(0f, Y(gy)), Offset(this.size.width, Y(gy))); gy += step
    }
    // the floor below, faintly
    val fs = store.sortedFloors; val fi = fs.indexOfFirst { it.id == f.id }
    if (fi > 0) fs[fi - 1].spaces.forEach { sp ->
      val r = rectOf(sp)
      drawRect(pal.line.copy(alpha = 0.2f), r.topLeft, r.size, style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))))
    }
    for (sp in f.spaces) drawSpace(f, sp, sp.id == selected, scale, ::X, ::Y, measurer, density)
    // bulbs
    val elev = Geometry.elevations(store.house)
    val byId = store.bulbs.associateBy { it.id }
    for (x in store.house.fixtures) {
      if (x.floor != f.id) continue
      val sp = f.spaces.firstOrNull { it.id == x.space } ?: continue
      val pt = Geometry.fixturePoint(sp, x, elev[f.id] ?: 0.0, f.height)
      val b = x.bulb?.let { byId[it] }; val on = b?.state?.isOn == true
      val c = if (on) LightColor.of(b!!.state).color() else Color(0xFF636366)
      val r = (scale * 0.14f).coerceIn(5 * density, 10 * density)
      val o = Offset(X(pt[0]), Y(pt[2]))
      if (on) drawCircle(c.copy(alpha = 0.22f), r * 2.6f, o)
      drawCircle(c, r, o); drawCircle(pal.line.copy(alpha = 0.45f), r, o, style = Stroke(1.5f * density))
    }
    // tools on the selected room
    f.spaces.firstOrNull { it.id == selected }?.let { sp ->
      plus(sp).forEach { (_, o) ->
        drawCircle(T.on, 15 * density, o)
        drawLine(Color.Black, Offset(o.x - 6 * density, o.y), Offset(o.x + 6 * density, o.y), 2.4f * density)
        drawLine(Color.Black, Offset(o.x, o.y - 6 * density), Offset(o.x, o.y + 6 * density), 2.4f * density)
      }
      handles(sp).forEach { (_, o) ->
        drawRoundRect(Color.White, Offset(o.x - 8 * density, o.y - 8 * density), Size(16 * density, 16 * density), CornerRadius(5 * density))
      }
    }
  }
}

private fun DrawScope.drawSpace(f: Floor, sp: Space, sel: Boolean, scale: Float, X: (Double) -> Float, Y: (Double) -> Float,
                                measurer: androidx.compose.ui.text.TextMeasurer, density: Float) {
  val r = Rect(X(sp.x), Y(sp.y), X(sp.x + sp.w), Y(sp.y + sp.d))
  drawRoundRect(pal.fills[sp.kind] ?: pal.fills.getValue("room"), r.topLeft, r.size, CornerRadius(2 * density))
  if (sp.kind == "stairs") {
    val horiz = sp.dir == "e" || sp.dir == "w"
    for (i in 1 until 10) {
      val t = i / 10f
      if (horiz) drawLine(pal.line.copy(alpha = 0.22f), Offset(r.left + r.width * t, r.top), Offset(r.left + r.width * t, r.bottom))
      else drawLine(pal.line.copy(alpha = 0.22f), Offset(r.left, r.top + r.height * t), Offset(r.right, r.top + r.height * t))
    }
    val v = when (sp.dir ?: "n") { "s" -> 0f to 1f; "e" -> 1f to 0f; "w" -> -1f to 0f; else -> 0f to -1f }
    val l = min(r.width, r.height) * 0.32f + (if (horiz) r.width else r.height) * 0.18f
    val c = r.center
    drawLine(T.on, Offset(c.x - v.first * l, c.y - v.second * l), Offset(c.x + v.first * l, c.y + v.second * l), 2.5f * density)
    drawCircle(T.on, 4 * density, Offset(c.x + v.first * l, c.y + v.second * l))
    drawRect(pal.line.copy(alpha = 0.35f), r.topLeft, r.size, style = Stroke(1.5f))
  } else {
    val rail = sp.kind == "balcony"
    val thick = max(2.5f * density, Geometry.T.toFloat() * scale)
    val wallColor = if (rail) pal.rail else pal.wall
    for (wall in listOf("n", "e", "s", "w")) {
      val line = Geometry.wallLine(sp, wall); val c = line.edge + line.inward * Geometry.T / 2
      var pos = line.from
      fun seg(a: Double, b: Double, color: Color, width: Float, dashed: Boolean = false) {
        if (b - a < 0.005) return
        val s = if (line.axisX) Offset(X(a), Y(c)) else Offset(X(c), Y(a))
        val e = if (line.axisX) Offset(X(b), Y(c)) else Offset(X(c), Y(b))
        drawLine(color, s, e, width, cap = StrokeCap.Square, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null)
      }
      for (cut in Geometry.cuts(f, sp, wall)) {
        seg(pos, cut.a, wallColor, if (rail) 2 * density else thick, rail)
        if (cut.kind == "window") seg(cut.a, cut.b, Color(0xFF7CC4FF), max(2 * density, thick * 0.45f))
        else if (cut.kind == "door" && !rail) {
          // door swing: a quarter circle into the room from the hinge
          val rr = ((cut.b - cut.a) * scale).toFloat()
          val hinge = if (line.axisX) Offset(X(cut.a), Y(c)) else Offset(X(c), Y(cut.a))
          val inward = line.inward.toFloat()
          val start = if (line.axisX) 0f else 90f
          val sweep = if (line.axisX) 90f * inward else -90f * inward
          drawArc(pal.line.copy(alpha = 0.35f), start, sweep, true, Offset(hinge.x - rr, hinge.y - rr), Size(rr * 2, rr * 2),
            style = Stroke(1 * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f))))
        }
        pos = max(pos, cut.b)
      }
      seg(pos, line.to, wallColor, if (rail) 2 * density else thick, rail)
    }
  }
  if (sel) drawRoundRect(T.on, r.topLeft, r.size, CornerRadius(2 * density), style = Stroke(2.5f * density))
  val fsz = (scale * 0.28f / density).coerceIn(10f, 16f)
  val pad = max(Geometry.T.toFloat() * scale, 3 * density) + 6 * density
  if (r.width > 50 * density && r.height > 28 * density) {
    drawText(measurer, sp.name, Offset(r.left + pad, r.top + pad), TextStyle(color = pal.text, fontSize = fsz.sp, fontWeight = FontWeight.Bold))
    if (r.height > 48 * density) drawText(measurer, String.format("%.1f × %.1f m", sp.w, sp.d), Offset(r.left + pad, r.top + pad + fsz * 1.35f * density),
      TextStyle(color = pal.text.copy(alpha = 0.55f), fontSize = (fsz * 0.78f).sp))
  }
}

// ---------------------------------------------------------------- inspector

@Composable
private fun Inspector(store: Store, spaceId: String, onClose: () -> Unit, onAttach: (String) -> Unit, onPlace: (String) -> Unit, onControl: (Target) -> Unit, onDeleted: () -> Unit) {
  val (floor, s) = store.space(spaceId) ?: return
  var wall by rememberSaveable { mutableStateOf("n") }
  var name by remember(spaceId) { mutableStateOf(s.name) }
  var confirm by remember(spaceId) { mutableStateOf(false) }
  val fixtures = store.house.fixtures.filter { it.space == s.id }
  val clash = Geometry.overlaps(floor, s)
  fun edit(fn: (Space) -> Space) = store.edit { h -> clampOps(store.mapSpace(h, s.id, fn), s.id) }

  Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      BasicTextField(name, { name = it }, singleLine = true, textStyle = TextStyle(color = T.text, fontSize = 22.sp, fontWeight = FontWeight.Bold), cursorBrush = SolidColor(T.on),
        modifier = Modifier.fillMaxWidth().onFocusLost { if (name != s.name) edit { it.copy(name = name.ifBlank { Kinds.niceName(it.kind) }) } })
      Text("${floor.name} · ${String.format("%.2f × %.2f m", s.w, s.d)}", color = T.text2, fontSize = 14.sp)
    }
    Box(Modifier.size(40.dp).glass(50.dp).tap {
      if (name != s.name) edit { it.copy(name = name.ifBlank { Kinds.niceName(it.kind) }) }
      onClose()
    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, "Done", tint = T.text) }
  }
  Spacer(Modifier.height(12.dp))
  KindChips(s.kind) { k ->
    edit { sp ->
      val nm = if (sp.name == Kinds.niceName(sp.kind)) Kinds.niceName(k) else sp.name
      name = nm
      if (k == "stairs") sp.copy(kind = k, name = nm, dir = sp.dir ?: "n", openings = emptyList()) else sp.copy(kind = k, name = nm, dir = null)
    }
  }
  if (clash.isNotEmpty()) Text("Overlaps ${clash.joinToString { it.name }}", color = T.orange, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
  Spacer(Modifier.height(14.dp))
  ListGroup {
    ListRow(divider = false) { Text("Width", color = T.text, modifier = Modifier.weight(1f)); Stepper(s.w, { v -> edit { it.copy(w = v) } }) }
    ListRow { Text("Depth", color = T.text, modifier = Modifier.weight(1f)); Stepper(s.d, { v -> edit { it.copy(d = v) } }) }
    if (s.kind == "stairs") ListRow {
      Text("Goes up to the", color = T.text, modifier = Modifier.weight(1f))
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("n", "e", "s", "w").forEach { d -> Chip(d.uppercase(), s.dir == d) { edit { it.copy(dir = d) } } } }
    }
  }
  if (s.kind != "stairs") {
    Caps("Walls", Modifier.padding(start = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      listOf("n", "e", "s", "w").forEach { w ->
        Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(14.dp)).background(if (w == wall) T.on else T.fill).tap { wall = w },
          contentAlignment = Alignment.Center) { Text(Kinds.wallNames.getValue(w), color = if (w == wall) T.onAccent else T.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
      }
    }
    Spacer(Modifier.height(10.dp))
    val len = if (wall == "n" || wall == "s") s.w else s.d
    ListGroup {
      s.openings.filter { it.wall == wall }.forEachIndexed { i, o ->
        ListRow(divider = i > 0) {
          Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(if (o.kind == "window") Icons.Rounded.Window else Icons.Rounded.DoorFront, null, tint = T.text2, modifier = Modifier.size(20.dp))
              Spacer(Modifier.width(8.dp))
              Text("${if (o.kind == "window") "Window" else if (o.kind == "arch") "Opening" else "Door"} · ${String.format("%.1f m", o.width)}", color = T.text, modifier = Modifier.weight(1f))
              Box(Modifier.size(36.dp).tap { edit { sp -> sp.copy(openings = sp.openings.filter { it.id != o.id }) } }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Delete, "Remove", tint = T.red) }
            }
            LiveSlider(store, o.at, 0.0, max(0.01, len - o.width)) { v -> store.editLive { h -> store.mapSpace(h, s.id) { sp -> sp.copy(openings = sp.openings.map { if (it.id == o.id) it.copy(at = v) else it }) } } }
          }
        }
      }
      fixtures.filter { it.wall == wall }.forEachIndexed { i, x -> FixtureRow(store, x, len, floor, i > 0 || s.openings.any { it.wall == wall }) }
      Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Door", false) { addOpening(store, s, wall, "door") }
        Chip("Window", false) { addOpening(store, s, wall, "window") }
        Chip("Opening", false) { addOpening(store, s, wall, "arch") }
        Chip("Bulb", false) { onPlace(wall) }
        Chip("+ Room here", false) { onAttach(wall) }
      }
    }
    Caps("Ceiling", Modifier.padding(start = 6.dp))
    ListGroup {
      fixtures.filter { it.wall == "c" }.forEachIndexed { i, x -> FixtureRow(store, x, s.w, floor, i > 0) }
      ListRow(divider = fixtures.any { it.wall == "c" }, onClick = { onPlace("c") }) {
        Icon(Icons.Rounded.Lightbulb, null, tint = T.text2); Spacer(Modifier.width(12.dp)); Text("Hang a bulb from the ceiling", color = T.text)
      }
    }
  }
  Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    if (fixtures.isNotEmpty()) GlassButton("Lights", Modifier.weight(1f), Icons.Rounded.Tune) { onControl(Target("space", s.id, s.name, Kinds.icon(s.kind), floor.name)) }
    GlassButton(if (confirm) "Tap to delete" else "Delete", Modifier.weight(1f), Icons.Rounded.Delete, danger = true) {
      if (!confirm) { confirm = true; return@GlassButton }
      onDeleted()
      store.edit { h -> h.copy(floors = h.floors.map { f -> f.copy(spaces = f.spaces.filter { it.id != s.id }) }, fixtures = h.fixtures.filter { it.space != s.id }) }
    }
  }
}

/** Saves a typed name when the field loses focus. */
private fun Modifier.onFocusLost(fn: () -> Unit): Modifier = this.onFocusChanged { if (!it.isFocused) fn() }

private fun addOpening(store: Store, s: Space, wall: String, kind: String) {
  val len = if (wall == "n" || wall == "s") s.w else s.d
  val width = min(if (kind == "door") 0.9 else 1.2, len - 0.2)
  val o = Opening(newId("o"), wall, kind, Geometry.snap((len - width) / 2), width, if (kind == "window") 1.2 else 2.1, if (kind == "window") 0.9 else 0.0)
  store.edit { h -> store.mapSpace(h, s.id) { it.copy(openings = it.openings + o) } }
}

/** Openings and bulbs must stay on their walls when a room shrinks. */
private fun clampOps(h: House, sid: String): House {
  val sp = h.floors.flatMap { it.spaces }.firstOrNull { it.id == sid } ?: return h
  val fixed = sp.copy(openings = sp.openings.map { o ->
    val len = if (o.wall == "n" || o.wall == "s") sp.w else sp.d
    val w = min(o.width, len - 0.1); o.copy(width = w, at = o.at.coerceIn(0.0, max(0.0, len - w)))
  })
  return h.copy(floors = h.floors.map { f -> f.copy(spaces = f.spaces.map { if (it.id == sid) fixed else it }) },
    fixtures = h.fixtures.map { x ->
      if (x.space != sid) x else {
        val len = if (x.wall == "n" || x.wall == "s" || x.wall == "c") sp.w else sp.d
        x.copy(at = x.at.coerceIn(0.0, len), at2 = x.at2?.coerceIn(0.0, sp.d))
      }
    })
}

/** A slider that edits live and saves (one undo step) when the finger lifts. */
@Composable
private fun LiveSlider(store: Store, value: Double, lo: Double, hi: Double, onValue: (Double) -> Unit) {
  var dragging by remember { mutableStateOf(false) }
  Slider(value.toFloat(), onValueChange = { if (!dragging) { dragging = true; store.snapshot() }; onValue(Geometry.snap(it.toDouble())) },
    valueRange = lo.toFloat()..hi.toFloat(), onValueChangeFinished = { dragging = false; store.changed() },
    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = T.on, inactiveTrackColor = T.fill))
}

@Composable
private fun FixtureRow(store: Store, x: Fixture, len: Double, floor: Floor, divider: Boolean) {
  val b = store.bulbs.firstOrNull { it.id == x.bulb }
  val on = b?.state?.isOn == true
  ListRow(divider = divider) {
    Column(Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(if (on) LightColor.of(b!!.state).color() else Color(0xFF636366)))
        Spacer(Modifier.width(10.dp))
        Text(b?.name ?: "Empty socket", color = T.text, modifier = Modifier.weight(1f))
        Box(Modifier.size(36.dp).tap { store.edit { h -> h.copy(fixtures = h.fixtures.filter { it.id != x.id }) } }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Delete, "Remove", tint = T.red) }
      }
      Text("Along", color = T.text2, fontSize = 12.sp)
      LiveSlider(store, x.at, 0.0, max(0.01, len)) { v -> store.editLive { h -> h.copy(fixtures = h.fixtures.map { if (it.id == x.id) it.copy(at = v) else it }) } }
      if (x.wall != "c") {
        Text("Height", color = T.text2, fontSize = 12.sp)
        LiveSlider(store, x.h, 0.3, max(0.4, floor.height - 0.2)) { v -> store.editLive { h -> h.copy(fixtures = h.fixtures.map { if (it.id == x.id) it.copy(h = v) else it }) } }
      }
    }
  }
}

// ---------------------------------------------------------------- attach, place, floors

@Composable
private fun PanelHeader(title: String, meta: String?, onBack: () -> Unit) {
  Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 14.dp)) {
    Box(Modifier.size(40.dp).glass(50.dp).tap(onBack), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = T.text) }
    Spacer(Modifier.width(12.dp))
    Column { Text(title, color = T.text, fontSize = 20.sp, fontWeight = FontWeight.Bold); if (meta != null) Text(meta, color = T.text2, fontSize = 14.sp) }
  }
}

@Composable
private fun AttachPanel(store: Store, spaceId: String, wall: String, onBack: () -> Unit, onAdded: (String) -> Unit) {
  val (floor, s) = store.space(spaceId) ?: return
  val horizontal = wall == "n" || wall == "s"
  var kind by remember { mutableStateOf("room") }
  var along by remember { mutableStateOf(if (horizontal) 3.5 else 3.2) }
  var deep by remember { mutableStateOf(if (horizontal) 3.2 else 3.5) }
  PanelHeader("Add to the ${Kinds.wallNames.getValue(wall).lowercase()} wall", "of ${s.name}, with a doorway through", onBack)
  KindChips(kind) { k ->
    kind = k
    val (w, d) = Kinds.defaultSize(k)
    along = if (horizontal) w else d; deep = if (horizontal) d else w
    if (k == "balcony" || k == "hall") along = if (horizontal) s.w else s.d
  }
  Spacer(Modifier.height(14.dp))
  ListGroup {
    ListRow(divider = false) { Text(if (horizontal) "Width (along the wall)" else "Depth (along the wall)", color = T.text, modifier = Modifier.weight(1f)); Stepper(along, { along = it }) }
    ListRow { Text(if (horizontal) "Depth" else "Width", color = T.text, modifier = Modifier.weight(1f)); Stepper(deep, { deep = it }) }
  }
  GlassButton("Add ${Kinds.name(kind).lowercase()}", Modifier.fillMaxWidth().padding(top = 16.dp), Icons.Rounded.Add, prominent = true) {
    val w = if (horizontal) along else deep; val d = if (horizontal) deep else along
    val ns = Geometry.attach(s, wall, w, d, kind, newId("s"), newId("o"))
    store.edit { h -> store.mapFloor(h, floor.id) { it.copy(spaces = it.spaces + ns) } }
    val clash = Geometry.overlaps(store.house.floors.first { it.id == floor.id }, ns)
    if (clash.isNotEmpty()) store.error = "Overlaps ${clash.joinToString { it.name }}: drag it into place"
    onAdded(ns.id)
  }
}

@Composable
private fun PlacePanel(store: Store, spaceId: String, wall: String, onBack: () -> Unit, onNew: (String) -> Unit, onPlaced: () -> Unit) {
  val (floor, s) = store.space(spaceId) ?: return
  val placed = store.house.fixtures.mapNotNull { it.bulb }.toSet()
  PanelHeader("Which bulb?", "${if (wall == "c") "On the ceiling" else Kinds.wallNames.getValue(wall) + " wall"} of ${s.name}", onBack)
  ListGroup {
    store.bulbs.sortedBy { if (it.id in placed) 1 else 0 }.forEachIndexed { i, b ->
      ListRow(divider = i > 0, onClick = {
        val len = if (wall == "n" || wall == "s" || wall == "c") s.w else s.d
        val x = Fixture(newId("x"), b.id, floor.id, s.id, wall, Geometry.snap(len / 2), if (wall == "c") Geometry.snap(s.d / 2) else null, if (wall == "c") floor.height - 0.2 else 1.8)
        store.edit { h -> h.copy(fixtures = h.fixtures.filter { it.bulb != b.id } + x) }
        onPlaced()
      }) {
        Icon(Icons.Rounded.Lightbulb, null, tint = T.text2); Spacer(Modifier.width(12.dp))
        Column { Text(b.name, color = T.text); Text(if (b.id in placed) "Now in ${b.room} · moves here" else "Not placed", color = T.text2, fontSize = 13.sp) }
      }
    }
    ListRow(divider = store.bulbs.isNotEmpty(), onClick = { onNew(s.id) }) {
      Icon(Icons.Rounded.Add, null, tint = T.tint); Spacer(Modifier.width(12.dp)); Text("Add a new bulb", color = T.tint)
    }
  }
}

@Composable
private fun FloorsPanel(store: Store, onClose: () -> Unit, onFloor: (String) -> Unit) {
  var confirm by remember { mutableStateOf<String?>(null) }
  PanelHeader("Floors", "Top to bottom; the number is the ceiling height", onClose)
  ListGroup {
    store.sortedFloors.reversed().forEachIndexed { i, f ->
      var name by remember(f.id) { mutableStateOf(f.name) }
      ListRow(divider = i > 0) {
        BasicTextField(name, { name = it }, singleLine = true, textStyle = TextStyle(color = T.text, fontSize = 16.sp), cursorBrush = SolidColor(T.on),
          modifier = Modifier.weight(1f).onFocusLost { if (name != f.name) store.edit { h -> store.mapFloor(h, f.id) { it.copy(name = name.ifBlank { "Floor" }) } } })
        Stepper(f.height, { v -> store.edit { h -> store.mapFloor(h, f.id) { it.copy(height = v) } } }, min = 2.2, max = 6.0)
        if (store.house.floors.size > 1) Box(Modifier.size(36.dp).tap {
          if (confirm != f.id) { confirm = f.id; return@tap }
          store.edit { h -> h.copy(floors = h.floors.filter { it.id != f.id }, fixtures = h.fixtures.filter { it.floor != f.id }) }
          confirm = null; store.sortedFloors.firstOrNull()?.let { onFloor(it.id) }
        }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Delete, "Delete floor", tint = if (confirm == f.id) T.red else T.text2) }
      }
    }
  }
  if (confirm != null) Text("Tap the bin again to delete that floor and its rooms.", color = T.red, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
  Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    fun add(above: Boolean) {
      val levels = store.house.floors.map { it.level }
      val lv = if (above) (levels.maxOrNull() ?: 0) + 1 else (levels.minOrNull() ?: 0) - 1
      val nm = mapOf(-1 to "Basement", 0 to "Ground floor", 1 to "First floor", 2 to "Second floor", 3 to "Third floor")[lv] ?: "Floor $lv"
      val f = Floor(newId("f"), nm, lv, 2.9, emptyList())
      store.edit { it.copy(floors = it.floors + f) }
      onFloor(f.id); onClose()
    }
    GlassButton("Floor below", Modifier.weight(1f), Icons.Rounded.Add) { add(false) }
    GlassButton("Floor above", Modifier.weight(1f), Icons.Rounded.Add, prominent = true) { add(true) }
  }
}
