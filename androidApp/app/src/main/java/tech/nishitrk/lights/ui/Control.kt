package tech.nishitrk.lights.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tech.nishitrk.lights.Api
import tech.nishitrk.lights.Store
import tech.nishitrk.lights.logic.Bulb
import tech.nishitrk.lights.logic.LightColor
import tech.nishitrk.lights.logic.RGB
import tech.nishitrk.lights.logic.Summary
import tech.nishitrk.lights.logic.Target
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val SWATCHES = listOf(RGB(255, 69, 58), RGB(255, 159, 10), RGB(255, 214, 10), RGB(48, 209, 88), RGB(100, 210, 255), RGB(10, 132, 255), RGB(191, 90, 242), RGB(255, 55, 95))

/** The light controls for one bulb, a group, a room, a floor or the whole house (web: js/controls.js). */
@Composable
fun ControlPanel(store: Store, target: Target, onEditBulb: (Bulb) -> Unit, onEditGroup: (String) -> Unit) {
  val bulbs = store.bulbsFor(target)
  val s = Summary(bulbs)
  var mode by remember(target) { mutableStateOf<String?>(null) }
  var liveBri by remember { mutableStateOf<Float?>(null) }
  var liveHS by remember { mutableStateOf<Pair<Double, Double>?>(null) }
  var liveK by remember { mutableStateOf<Int?>(null) }
  var lastSend by remember { mutableLongStateOf(0L) }
  var note by remember { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()
  val ctx = LocalContext.current
  // Music sync uses the phone mic when the bulb is on the Wi-Fi; ask for it, then start either way (denied → Frame).
  val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
    store.send(target, mapOf("state" to "ON", "effect" to "music"))
  }
  fun startMusic() {
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
      store.send(target, mapOf("state" to "ON", "effect" to "music"))
    } else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
  }
  val fx = bulbs.any { it.canEffects }   // Google bulbs: no scenes or music
  val tab = (mode ?: s.mode).let { if (fx || it == "colour" || it == "white") it else "colour" }
  val glow = (liveHS?.let { LightColor.hsv(it.first, it.second) } ?: LightColor.of(s.lead)).color()

  fun throttled(cmd: Map<String, Any?>, final: Boolean = false) {
    store.hold()
    val now = System.currentTimeMillis()
    if (final || now - lastSend > 110) { lastSend = now; store.send(target, cmd) }
  }

  Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      GlowIcon(groupIcon(target.icon), s.on, glow, 44.dp)
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        Text(target.title, color = T.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        val meta = if (target.kind == "bulb") bulbs.firstOrNull()?.let { it.room + if (it.connected) "" else " · not reachable" } ?: ""
          else "${s.onCount} of ${s.count} on" + (target.meta?.let { " · $it" } ?: "")
        Text(meta, color = T.text2, fontSize = 14.sp)
      }
      IosSwitch(s.on, { store.send(target, mapOf("state" to if (it) "ON" else "OFF")) })
    }
    Spacer(Modifier.height(18.dp))
    Row {
      // brightness pill
      val pct = liveBri ?: if (s.on) s.percent.toFloat() else 0f
      BoxWithConstraints(
        Modifier.size(104.dp, 300.dp).clip(RoundedCornerShape(32.dp)).background(T.fill)
          .pointerInput(target) {
            awaitEachGesture {
              val down = awaitFirstDown()
              fun at(y: Float): Float = ((1 - y / size.height) * 100).coerceIn(1f, 100f).roundToInt().toFloat()
              var p = at(down.position.y); liveBri = p
              throttled(mapOf("state" to "ON", "brightness" to (p * 2.55f).roundToInt()))
              while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull() ?: break
                if (!ch.pressed) break
                ch.consume()
                p = at(ch.position.y); liveBri = p
                throttled(mapOf("state" to "ON", "brightness" to (p * 2.55f).roundToInt()))
              }
              throttled(mapOf("state" to "ON", "brightness" to (p * 2.55f).roundToInt()), final = true)
              scope.launch { delay(1000); liveBri = null }
            }
          },
        contentAlignment = Alignment.BottomCenter,
      ) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(pct / 100f).shadow(20.dp, spotColor = glow).background(glow))
        Text(if (s.on || liveBri != null) "${pct.roundToInt()}%" else "Off", color = if (pct > 88) Color.Black else T.text,
          fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp))
        Icon(Icons.Rounded.Lightbulb, null, tint = Color.Black.copy(alpha = 0.55f), modifier = Modifier.padding(bottom = 14.dp))
      }
      Spacer(Modifier.width(18.dp))
      Column(Modifier.weight(1f)) {
        if (!fx) Text("Through Google Home: colours snap to the nearest named colour, and each change takes a second or two.",
          color = T.text2, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
        Segmented(listOf("colour" to "Colour", "white" to "White") + (if (fx) listOf("scenes" to "Scenes", "music" to "Music") else emptyList()), tab, { mode = it })
        when (tab) {
          "colour" -> {
            val hs = liveHS ?: (if (s.lead.colorMode == "rgb" && s.lead.color != null) LightColor.toHS(s.lead.color) else 30.0 to 0.7)
            Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
              Canvas(
                Modifier.widthIn(max = 230.dp).fillMaxWidth().aspectRatio(1f)
                  .pointerInput(target) {
                    awaitEachGesture {
                      val down = awaitFirstDown()
                      fun pick(o: Offset) {
                        val r = size.width / 2f
                        val dx = o.x - r; val dy = o.y - r
                        val sat = min(1.0, hypot(dx, dy).toDouble() / r)
                        val h = ((-atan2(dy.toDouble(), dx.toDouble()) * 180 / PI) + 360) % 360
                        liveHS = h to sat
                        val c = LightColor.hsv(h, sat)
                        throttled(mapOf("state" to "ON", "color" to mapOf("r" to c.r, "g" to c.g, "b" to c.b)))
                      }
                      pick(down.position)
                      while (true) {
                        val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        ch.consume(); pick(ch.position)
                      }
                      liveHS?.let { val c = LightColor.hsv(it.first, it.second); throttled(mapOf("state" to "ON", "color" to mapOf("r" to c.r, "g" to c.g, "b" to c.b)), final = true) }
                      scope.launch { delay(1200); liveHS = null }
                    }
                  },
              ) {
                val r = size.minDimension / 2
                // hue runs anticlockwise from east (screen y points down), like the web and iPhone wheels
                drawCircle(Brush.sweepGradient(listOf(Color.Red, Color.Magenta, Color.Blue, Color.Cyan, Color.Green, Color.Yellow, Color.Red), center), r)
                drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), center, r * 0.95f), r)
                val a = -hs.first * PI / 180
                val k = Offset(center.x + (cos(a) * hs.second * r).toFloat(), center.y + (sin(a) * hs.second * r).toFloat())
                drawCircle(LightColor.hsv(hs.first, hs.second).color(), 15.dp.toPx(), k)
                drawCircle(Color.White, 15.dp.toPx(), k, style = Stroke(3.dp.toPx()))
              }
            }
            Spacer(Modifier.height(12.dp))
            SWATCHES.chunked(4).forEach { row ->
              Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { c -> Box(Modifier.size(34.dp).clip(CircleShape).background(c.color()).tap { store.send(target, mapOf("state" to "ON", "color" to mapOf("r" to c.r, "g" to c.g, "b" to c.b))) }) }
              }
            }
          }
          "white" -> {
            val k = liveK ?: if (s.lead.colorMode == "color_temp") (s.lead.colorTemp ?: 4000) else 4000
            Spacer(Modifier.height(18.dp))
            BoxWithConstraints(
              Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(Color(0xFFFF9F4A), Color(0xFFFFD9A8), Color(0xFFFFF6EA), Color(0xFFDFE9FF))))
                .pointerInput(target) {
                  awaitEachGesture {
                    val down = awaitFirstDown()
                    fun pick(x: Float) {
                      val f = (x / size.width).coerceIn(0f, 1f)
                      val kk = (((2700 + f * 3800) / 50).roundToInt() * 50)
                      liveK = kk; throttled(mapOf("state" to "ON", "color_temp" to kk))
                    }
                    pick(down.position.x)
                    while (true) {
                      val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: break
                      if (!ch.pressed) break
                      ch.consume(); pick(ch.position.x)
                    }
                    liveK?.let { throttled(mapOf("state" to "ON", "color_temp" to it), final = true) }
                    scope.launch { delay(1200); liveK = null }
                  }
                },
              contentAlignment = Alignment.CenterStart,
            ) {
              val f = (k - 2700) / 3800f
              Box(Modifier.padding(start = (maxWidth - 30.dp) * f).size(30.dp).shadow(4.dp, CircleShape).clip(CircleShape)
                .background(LightColor.kelvin(k).color()).background(Color.Transparent))
            }
            Text("${k}K", color = T.text2, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              listOf("Warm" to 2700, "Neutral" to 4000, "Daylight" to 6000).forEach { (n, kk) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(T.fill)
                  .tap { store.send(target, mapOf("state" to "ON", "color_temp" to kk)) }.padding(vertical = 10.dp),
                  horizontalAlignment = Alignment.CenterHorizontally) {
                  Text(n, color = T.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                  Text("${kk}K", color = T.text2, fontSize = 11.sp)
                }
              }
            }
          }
          "scenes" -> {
            val activeScene = if (s.on) s.lead.effect else ""
            val pulse by rememberInfiniteTransition(label = "scene").animateFloat(
              0.35f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "glow")
            Spacer(Modifier.height(16.dp))
            store.scenes.chunked(2).forEach { row ->
              Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { sc ->
                  val selected = activeScene == sc.name
                  val dot = sc.color.color()
                  Row(
                    Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(14.dp))
                      .background(if (selected) T.tileOn else T.fill)
                      .tap { store.send(target, mapOf("state" to "ON", "effect" to sc.name)) }
                      .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                      Box(Modifier.matchParentSize().drawBehind {
                        val a = if (selected) pulse else 0.5f
                        drawCircle(Brush.radialGradient(listOf(dot.copy(alpha = a), androidx.compose.ui.graphics.Color.Transparent),
                          radius = size.minDimension / 2), radius = size.minDimension / 2)
                      })
                      Box(Modifier.size(16.dp).clip(CircleShape).background(dot))
                    }
                    Spacer(Modifier.width(9.dp))
                    Text(sc.name, color = if (selected) Color.Black else T.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                  }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
              }
            }
            Text("Dynamic scenes run on the bulb. Brightness still works.", color = T.text2, fontSize = 13.sp,
              textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
          }
          else -> {
            val live = s.on && s.lead.effect == "music"
            var t by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(live) { while (live) { withFrameMillis { t = it / 1000f } } }
            Column(Modifier.fillMaxWidth().padding(top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
              Row(Modifier.height(70.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(6) { i ->
                  val h = if (live) 14 + 56 * abs(sin(t * 3.4 + i * 0.9)).toFloat() else 12f
                  Box(Modifier.size(10.dp, h.dp).clip(RoundedCornerShape(5.dp)).background(Brush.verticalGradient(listOf(Color(0xFFFF375F), Color(0xFFFF9F0A), Color(0xFFFFD60A)))))
                }
              }
              Spacer(Modifier.height(18.dp))
              GlassButton(if (live) "Stop music sync" else "Sync to music", Modifier.fillMaxWidth(), if (live) Icons.Rounded.Close else Icons.Rounded.MusicNote, prominent = !live) {
                if (live) store.send(target, mapOf("effect" to "none")) else startMusic()
              }
              Text("Colours follow the beat — your phone's mic when the bulb's on your Wi-Fi, Frame's mic otherwise.", color = T.text2, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            }
          }
        }
      }
    }
    if (target.kind != "bulb" && bulbs.size > 1) {
      LazyRow(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(bulbs, key = { it.id }) { b ->
          Chip(b.name, b.state.isOn, dot = if (b.state.isOn) LightColor.of(b.state).color() else T.text3) { store.toggle(Target("bulb", b.id, b.name)) }
        }
      }
    }
    if (target.kind == "bulb") bulbs.firstOrNull()?.let { b ->
      Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassButton("Blink", Modifier.weight(1f), Icons.Rounded.FlashOn) {
          scope.launch { note = try { Api.fire("POST", "/api/bulbs/${b.id}/identify"); "Blinking" } catch (e: Exception) { e.message } }
        }
        GlassButton("Edit", Modifier.weight(1f), Icons.Rounded.Edit) { onEditBulb(b) }
      }
    }
    if (target.kind == "group") GlassButton("Edit group", Modifier.fillMaxWidth().padding(top = 16.dp), Icons.Rounded.Edit) { target.id?.let(onEditGroup) }
    note?.let { Text(it, color = T.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
  }
}
