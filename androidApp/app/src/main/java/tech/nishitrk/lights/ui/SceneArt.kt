package tech.nishitrk.lights.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotateRad
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.nishitrk.lights.Sheet
import tech.nishitrk.lights.Store
import tech.nishitrk.lights.logic.RGB
import tech.nishitrk.lights.logic.SceneInfo
import tech.nishitrk.lights.logic.Summary
import tech.nishitrk.lights.logic.Target
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Animated art for the Scenes tab: one small looping picture per scene, in the scene's own colours.
 * Same seven styles as web/js/sceneart.js (and roomlights/scenes.py ANIMS):
 *   waves · flame · disco · sunset · float · breathe · twinkle
 */
object SceneArt {
  data class C(val r: Float, val g: Float, val b: Float)
  private val WHITE = C(255f, 255f, 255f)
  private fun c(x: RGB) = C(x.r.toFloat(), x.g.toFloat(), x.b.toFloat())
  private fun mix(a: C, b: C, f: Float) = C(a.r + (b.r - a.r) * f, a.g + (b.g - a.g) * f, a.b + (b.b - a.b) * f)
  private fun col(x: C, a: Float = 1f, k: Float = 1f) =
    Color(min(1f, x.r * k / 255f), min(1f, x.g * k / 255f), min(1f, x.b * k / 255f), a.coerceIn(0f, 1f))
  private fun rnd(i: Int): Float { val x = sin(i * 12.9898) * 43758.5453; return (x - floor(x)).toFloat() }
  private fun s(v: Float) = sin(v.toDouble()).toFloat()
  private fun co(v: Float) = cos(v.toDouble()).toFloat()

  private fun DrawScope.vgrad(top: Color, bottom: Color, y: Float, hh: Float, w: Float) =
    drawRect(Brush.verticalGradient(listOf(top, bottom), startY = y, endY = y + hh), Offset(0f, y), Size(w, hh))
  private fun DrawScope.glow(x: Float, y: Float, r: Float, c: C, a: Float, blend: BlendMode = BlendMode.SrcOver) {
    if (r <= 0f) return
    drawCircle(Brush.radialGradient(listOf(col(c, a), col(c, 0f)), Offset(x, y), r), r, Offset(x, y), blendMode = blend)
  }

  fun draw(d: DrawScope, t: Float, style: String?, c1r: RGB, c2r: RGB?) {
    val c1 = c(c1r); val c2 = c2r?.let { c(it) } ?: mix(c1, WHITE, 0.4f)
    val w = d.size.width; val h = d.size.height
    with(d) {
      when (style) {
        "waves" -> waves(w, h, t, c1, c2)
        "flame" -> flame(w, h, t, c1, c2)
        "disco" -> disco(w, h, t, c1, c2)
        "sunset" -> sunset(w, h, t, c1, c2)
        "float" -> float(w, h, t, c1, c2)
        "twinkle" -> twinkle(w, h, t, c1, c2)
        else -> breathe(w, h, t, c1, c2)
      }
    }
  }

  private fun DrawScope.waves(w: Float, h: Float, t: Float, c1: C, c2: C) {
    vgrad(col(c2, 1f, 0.45f), col(c1, 1f, 0.22f), 0f, h, w)
    for (i in 0 until 3) {
      val y0 = h * (0.42f + i * 0.17f); val a = h * (0.07f - i * 0.012f); val k = (2 * PI.toFloat()) / (w * (0.95f - i * 0.18f))
      val ph = t * (0.9f + i * 0.45f) * (if (i % 2 == 1) -1 else 1)
      val pts = ArrayList<Offset>()
      var x = 0f
      while (true) { pts.add(Offset(x, y0 + a * s(k * x + ph))); if (x >= w) break; x = min(w, x + 4f) }
      val crest = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
      val body = Path().apply { moveTo(0f, h); pts.forEach { lineTo(it.x, it.y) }; lineTo(w, h); close() }
      drawPath(body, col(mix(c1, c2, 0.5f - i * 0.2f), 0.45f + i * 0.2f))
      if (i == 0) drawPath(crest, col(mix(c2, WHITE, 0.5f), 0.55f), style = Stroke(1.5f * density))   // foam
    }
  }

  private fun DrawScope.flame(w: Float, h: Float, t: Float, c1: C, c2: C) {
    vgrad(Color(0xFF0E0806), col(c1, 1f, 0.28f), 0f, h, w)
    for (i in 0 until 5) {
      val x = w * (0.18f + 0.16f * i) + s(t * 1.7f + i * 2) * w * 0.02f
      val hh = h * (0.42f + 0.14f * s(t * 3.1f + i * 1.7f) + 0.07f * s(t * 7.3f + i))
      val cy = h - hh * 0.35f; val rx = w * 0.12f; val ry = hh * 0.85f
      drawOval(Brush.radialGradient(0f to col(mix(c2, WHITE, 0.35f), 0.95f), 0.45f to col(c1, 0.7f), 1f to col(c1, 0f),
        center = Offset(x, h - hh * 0.25f), radius = ry), Offset(x - rx, cy - ry), Size(rx * 2, ry * 2))
    }
    for (i in 0 until 7) {   // embers drifting up
      val p = (t * (0.22f + rnd(i) * 0.15f) + rnd(i + 9)) % 1f
      drawCircle(col(c2, 0.9f * (1 - p)), 1.6f * density, Offset(w * (0.12f + 0.76f * rnd(i + 3)) + s(t * 2 + i) * 6 * density, h - p * h))
    }
  }

  private fun DrawScope.disco(w: Float, h: Float, t: Float, c1: C, c2: C) {
    drawRect(Color(0xFF0A0810))
    val cols = listOf(c1, c2, mix(c1, c2, 0.5f))
    for (i in 0 until 5) {   // sweeping beams from the top
      val a = PI.toFloat() / 2 + s(t * 0.9f + i * 1.3f) * 0.75f; val len = h * 1.6f; val sp = 0.11f
      val o = Offset(w * (0.2f + 0.15f * i), -h * 0.08f)
      val beam = Path().apply {
        moveTo(o.x, o.y); lineTo(o.x + co(a - sp) * len, o.y + s(a - sp) * len); lineTo(o.x + co(a + sp) * len, o.y + s(a + sp) * len); close()
      }
      drawPath(beam, Brush.linearGradient(listOf(col(cols[i % 3], 0.6f), col(cols[i % 3], 0f)), o, Offset(o.x + co(a) * len, o.y + s(a) * len)),
        blendMode = BlendMode.Plus)
    }
    for (i in 0 until 16) {  // sparkles
      val a = max(0f, s(t * 4 + i * 2.3f))
      glow(rnd(i) * w, rnd(i + 40) * h, (5 + a * 4) * density, cols[i % 3], a * 0.9f, BlendMode.Plus)
    }
  }

  private fun DrawScope.sunset(w: Float, h: Float, t: Float, c1: C, c2: C) {
    val hz = h * 0.66f
    vgrad(col(c2, 1f, 0.55f), col(mix(c1, WHITE, 0.15f)), 0f, hz, w)
    val sy = hz + s(t * 0.35f) * h * 0.16f - h * 0.04f
    glow(w * 0.5f, sy, h * 0.55f, mix(c1, WHITE, 0.3f), 0.55f)
    drawCircle(col(mix(c1, WHITE, 0.45f)), h * 0.17f, Offset(w * 0.5f, sy))
    vgrad(col(c1, 1f, 0.35f), col(c2, 1f, 0.2f), hz, h - hz, w)
    for (i in 0 until 6) {   // shimmer on the water
      val y = hz + 5 * density + i * (h - hz) / 6; val half = w * (0.06f + 0.1f * (1 - i / 6f)) * (0.6f + 0.4f * s(t * 2 + i * 1.4f))
      drawRect(col(mix(c1, WHITE, 0.4f), 0.55f - i * 0.07f), Offset(w * 0.5f - half, y), Size(half * 2, 2 * density))
    }
  }

  private fun DrawScope.float(w: Float, h: Float, t: Float, c1: C, c2: C) {
    vgrad(col(c1, 1f, 0.32f), col(c2, 1f, 0.2f), 0f, h, w)
    for (i in 0 until 14) {  // soft shapes drifting up and swaying
      val sp = 0.07f + rnd(i + 5) * 0.09f; val p = (t * sp + rnd(i)) % 1f
      val x = rnd(i + 20) * w + s(t * 1.3f + i) * w * 0.05f; val y = h * 1.1f - p * h * 1.25f
      val r = (4 + rnd(i + 30) * 8) * (w / 170f)
      translate(x, y) {
        rotateRad(s(t + i) * 0.8f, Offset.Zero) {
          drawOval(col(if (i % 2 == 1) c1 else mix(c2, WHITE, 0.2f), 0.8f), Offset(-r, -r * 0.55f), Size(r * 2, r * 1.1f))
        }
      }
    }
  }

  private fun DrawScope.breathe(w: Float, h: Float, t: Float, c1: C, c2: C) {
    drawRect(col(c1, 1f, 0.2f))
    glow(w * (0.35f + 0.15f * s(t * 0.5f)), h * (0.45f + 0.15f * co(t * 0.4f)), w * (0.6f + 0.08f * s(t * 0.8f)), c1, 0.9f)
    glow(w * (0.68f + 0.14f * co(t * 0.45f)), h * (0.6f + 0.12f * s(t * 0.6f)), w * 0.52f, c2, 0.8f)
  }

  private fun DrawScope.twinkle(w: Float, h: Float, t: Float, c1: C, c2: C) {
    vgrad(Color(0xFF06060E), col(c1, 1f, 0.22f), 0f, h, w)
    val cols = listOf(c1, c2, mix(WHITE, c2, 0.2f))
    for (i in 0 until 22) {
      val a = 0.2f + 0.8f * max(0f, s(t * (1.5f + rnd(i + 3) * 2) + i * 1.9f))
      val x = rnd(i) * w; val y = rnd(i + 50) * h * 0.92f; val cc = cols[i % 3]; val sz = (1.2f + rnd(i + 70) * 2.2f) * density
      glow(x, y, sz * 4, cc, a * 0.6f)
      drawCircle(col(cc, a), sz, Offset(x, y))
    }
  }
}

/** The Scenes tab (web: renderScenes in js/app.js): pick what to light, tap a card to run its scene. */
@Composable
fun ScenesScreen(store: Store, @Suppress("UNUSED_PARAMETER") open: (Sheet) -> Unit) {
  val haptic = LocalHapticFeedback.current
  val targets = buildList {
    add(Target("all", null, "All lights"))
    store.groups.forEach { add(Target("group", it.id, it.name)) }
    for (f in store.sortedFloors) for (s in f.spaces) {
      val t = Target("space", s.id, s.name)
      if (store.bulbsFor(t).isNotEmpty()) add(t)
    }
    if (store.bulbs.size > 1) store.bulbs.filter { it.canEffects }.forEach { add(Target("bulb", it.id, it.name)) }
  }
  val key: (Target) -> String = { "${it.kind}:${it.id ?: ""}" }
  var targetKey by rememberSaveable { mutableStateOf("all:") }
  val target = targets.firstOrNull { key(it) == targetKey } ?: targets.first()
  val sum = Summary(store.bulbsFor(target))
  val playing = if (sum.on) sum.lead.effect else null

  // one clock for every card, ~30 fps
  var time by remember { mutableFloatStateOf(0f) }
  LaunchedEffect(Unit) {
    var last = 0L
    while (true) withInfiniteAnimationFrameMillis { ms -> if (ms - last >= 33) { last = ms; time = (ms % 10_000_000L) / 1000f } }
  }

  LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize().statusBarsPadding(),
    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 120.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    item(span = { GridItemSpan(2) }) { LargeTitle("Scenes", "Moods that run on the bulb itself") }
    if (targets.size > 1) item(span = { GridItemSpan(2) }) {
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 4.dp)) {
        items(targets, key = { key(it) }) { t ->
          val on = key(t) == key(target)
          Text(t.title, color = if (on) Color.Black else T.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) T.tileOn else T.fill)
              .tap { targetKey = key(t) }.padding(horizontal = 14.dp, vertical = 8.dp))
        }
      }
    }
    if (store.scenes.isEmpty()) item(span = { GridItemSpan(2) }) {
      EmptyState(Icons.Rounded.AutoAwesome, "No scenes", "Scenes appear once Frame has a WiZ bulb.")
    }
    itemsIndexed(store.scenes, key = { _, s -> s.name }) { i, sc ->
      SceneCard(sc, i, { time }, playing == sc.name) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        store.send(target, mapOf("state" to "ON", "effect" to sc.name))
      }
    }
  }
}

@Composable
private fun SceneCard(sc: SceneInfo, index: Int, time: () -> Float, on: Boolean, onTap: () -> Unit) {
  val shape = RoundedCornerShape(22.dp)
  Box(Modifier.fillMaxWidth().height(118.dp).shadow(8.dp, shape).clip(shape)
    .then(if (on) Modifier.border(2.5.dp, Color.White, shape) else Modifier).tap(onTap)) {
    Canvas(Modifier.fillMaxSize()) { SceneArt.draw(this, time() + index * 0.37f, sc.anim, sc.color, sc.accent) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))))
    Text(sc.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
      modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 10.dp, bottom = 11.dp))
    if (on) Row(Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.9f))
      .padding(start = 7.dp, end = 9.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
      Icon(Icons.Rounded.MusicNote, null, tint = Color.Black, modifier = Modifier.size(12.dp))
      Spacer(Modifier.width(4.dp))
      Text("Playing", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
  }
}
