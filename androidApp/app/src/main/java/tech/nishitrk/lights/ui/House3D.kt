package tech.nishitrk.lights.ui

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import tech.nishitrk.lights.logic.Bulb
import tech.nishitrk.lights.logic.Geometry
import tech.nishitrk.lights.logic.House
import tech.nishitrk.lights.logic.LightColor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

sealed class Pick { data class BulbHit(val bulb: String, val space: String) : Pick(); data class SpaceHit(val space: String) : Pick(); data object None : Pick() }

/**
 * The 3D house (web: js/scene.js, iPhone: HouseScene.swift), drawn with OpenGL ES 2 so there's no 3D library to ship.
 * One finger orbits, two fingers pinch to zoom and move, a tap picks a bulb (generous radius) or a room.
 */
@Composable
fun House3D(house: House, bulbs: List<Bulb>, floorFilter: String?, selected: String?, fitToken: Int, showLabels: Boolean = true, modifier: Modifier = Modifier, onPick: (Pick) -> Unit) {
  var labels by remember { mutableStateOf<List<Triple<String, Float, Float>>>(emptyList()) }
  val main = remember { Handler(Looper.getMainLooper()) }
  val renderer = remember { HouseRenderer { l -> main.post { labels = l } } }
  renderer.onPick = { p -> main.post { onPick(p) } }
  renderer.setHouse(house, floorFilter, selected, showLabels)
  renderer.setBulbs(bulbs)
  renderer.requestFit(fitToken)
  renderer.dark = T.dark
  val density = LocalDensity.current
  Box(modifier) {
    AndroidView(factory = { ctx -> HouseGLView(ctx, renderer) }, modifier = Modifier.fillMaxSize(), onRelease = { it.onPause() })
    if (showLabels) labels.forEach { (text, x, y) ->
      Text(text, color = T.text.copy(alpha = 0.86f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.offset { IntOffset(x.toInt() - with(density) { (text.length * 3.4f).sp.roundToPx() }, y.toInt() - 24) }
          .clip(RoundedCornerShape(50)).background(T.glassFill).padding(horizontal = 9.dp, vertical = 4.dp))
    }
  }
}


@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class HouseGLView(ctx: Context, private val r: HouseRenderer) : GLSurfaceView(ctx) {
  init {
    setEGLContextClientVersion(2)
    setEGLConfigChooser(8, 8, 8, 8, 16, 0)
    setRenderer(r)
    renderMode = RENDERMODE_CONTINUOUSLY
  }

  private var lastX = 0f; private var lastY = 0f; private var downX = 0f; private var downY = 0f; private var downT = 0L
  private var pinchD = 0f; private var midX = 0f; private var midY = 0f; private var multi = false

  override fun onTouchEvent(e: MotionEvent): Boolean {
    when (e.actionMasked) {
      MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; downX = e.x; downY = e.y; downT = System.currentTimeMillis(); multi = false; parent?.requestDisallowInterceptTouchEvent(true) }
      MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) {
        multi = true
        pinchD = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); midX = (e.getX(0) + e.getX(1)) / 2; midY = (e.getY(0) + e.getY(1)) / 2
      }
      MotionEvent.ACTION_MOVE -> {
        if (e.pointerCount >= 2) {
          val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
          val mx = (e.getX(0) + e.getX(1)) / 2; val my = (e.getY(0) + e.getY(1)) / 2
          if (pinchD > 0) r.zoom(pinchD / d)
          r.pan(mx - midX, my - midY, height.toFloat())
          pinchD = d; midX = mx; midY = my
        } else if (!multi) {
          r.orbit(e.x - lastX, e.y - lastY)
          lastX = e.x; lastY = e.y
        }
      }
      MotionEvent.ACTION_UP -> {
        if (!multi && hypot(e.x - downX, e.y - downY) < 12 && System.currentTimeMillis() - downT < 500) {
          val x = e.x; val y = e.y
          queueEvent { r.pick(x, y) }
        }
      }
    }
    return true
  }
}

class HouseRenderer(private val onLabels: (List<Triple<String, Float, Float>>) -> Unit) : GLSurfaceView.Renderer {
  var onPick: (Pick) -> Unit = {}
  @Volatile private var model: Geometry.Model? = null
  @Volatile private var visible: Set<String> = emptySet()
  @Volatile private var drawBoxes: List<DrawBox> = emptyList()
  @Volatile private var bulbs: Map<String, Bulb> = emptyMap()
  private var key: Any? = null
  private var fitToken = -1
  @Volatile private var wantFit = true

  // camera (orbit around target)
  private var yaw = -0.55f; private var pitch = 0.72f; private var dist = 18f
  private val target = floatArrayOf(4f, 1f, 3f)
  private var w = 1; private var h = 1
  private val proj = FloatArray(16); private val view = FloatArray(16); private val vp = FloatArray(16)
  private val mvp = FloatArray(16); private val modelM = FloatArray(16)
  private var prog = 0
  private lateinit var cube: FloatBuffer
  private lateinit var sphere: FloatBuffer
  private var sphereCount = 0
  private var lastLabels = 0L

  data class DrawBox(val k: String, val f: String, val s: String, val c: FloatArray, val z: FloatArray, val color: FloatArray, val emissive: FloatArray, val alpha: Float)

  fun setHouse(house: House, floor: String?, selected: String?, labels: Boolean) {
    val k = listOf(house, floor, selected, labels)
    if (k == key) return
    key = k
    val m = Geometry.build(house)
    val floors = house.floors.sortedBy { it.level }
    var vis = floors.map { it.id }.toSet()
    if (floor != null) { val i = floors.indexOfFirst { it.id == floor }; if (i >= 0) vis = floors.take(i + 1).map { it.id }.toSet() }
    val top = floor ?: floors.lastOrNull()?.id
    val kinds = HashMap<String, String>(); val heights = HashMap<String, Double>()
    for (f in house.floors) { heights[f.id] = f.height; for (s in f.spaces) kinds[s.id] = s.kind }
    val elev = Geometry.elevations(house)
    val out = ArrayList<DrawBox>()
    for (b in m.boxes) {
      if (b.f !in vis) continue
      var cy = b.c[1]; var sy = b.z[1]
      if ((b.k == "wall" || b.k == "glass") && b.f == top) {
        val cut = (elev[b.f] ?: 0.0) + (heights[b.f] ?: 3.0) * 0.55
        val y0 = b.c[1] - b.z[1] / 2; val y1 = min(b.c[1] + b.z[1] / 2, cut)
        if (y1 - y0 < 0.02) continue
        cy = (y0 + y1) / 2; sy = y1 - y0
      }
      val sel = b.s == selected
      val col = when (b.k) {
        "slab" -> floorColor(kinds[b.s])
        "wall" -> if (sel) floatArrayOf(1f, 0.84f, 0.04f) else floatArrayOf(0.95f, 0.93f, 0.89f)
        "rail" -> floatArrayOf(0.66f, 0.69f, 0.72f)
        "glass" -> floatArrayOf(0.62f, 0.82f, 1f)
        else -> floatArrayOf(0.81f, 0.78f, 0.72f)
      }
      val em = if (sel) floatArrayOf(0.25f, 0.2f, 0f) else floatArrayOf(0f, 0f, 0f)
      out.add(DrawBox(b.k, b.f, b.s, floatArrayOf(b.c[0].toFloat(), cy.toFloat(), b.c[2].toFloat()), floatArrayOf(b.z[0].toFloat(), sy.toFloat(), b.z[2].toFloat()),
        col, em, if (b.k == "glass") 0.35f else 1f))
    }
    // opaque first, glass last
    drawBoxes = out.sortedBy { if (it.k == "glass") 1 else 0 }
    visible = vis
    model = m
    showLabels = labels
  }
  @Volatile private var showLabels = true
  /** Light: a pale studio floor and brighter daylight. Dark: night, so the bulbs carry the room. */
  @Volatile var dark = true

  private fun floorColor(kind: String?) = when (kind) {
    "hall" -> floatArrayOf(0.35f, 0.33f, 0.31f); "kitchen" -> floatArrayOf(0.31f, 0.35f, 0.37f); "bath" -> floatArrayOf(0.3f, 0.38f, 0.44f)
    "stairs" -> floatArrayOf(0.36f, 0.32f, 0.28f); "balcony" -> floatArrayOf(0.33f, 0.35f, 0.36f); else -> floatArrayOf(0.42f, 0.35f, 0.29f)
  }

  fun setBulbs(list: List<Bulb>) { bulbs = list.associateBy { it.id } }
  fun requestFit(token: Int) { if (token != fitToken) { fitToken = token; wantFit = true } }

  fun orbit(dx: Float, dy: Float) { yaw -= dx * 0.006f; pitch = (pitch + dy * 0.006f).coerceIn(0.08f, 1.45f) }
  fun zoom(f: Float) { dist = (dist * f).coerceIn(3f, 80f) }
  fun pan(dx: Float, dy: Float, viewH: Float) {
    val s = dist * 0.0018f * (900f / max(400f, viewH))
    // move the target across the ground: right with the finger, and away when the finger pulls down
    target[0] -= (cos(yaw) * dx + sin(yaw) * dy) * s
    target[2] -= (-sin(yaw) * dx + cos(yaw) * dy) * s
  }

  private fun fit() {
    val m = model ?: return
    val cx = ((m.min[0] + m.max[0]) / 2).toFloat(); val cz = ((m.min[2] + m.max[2]) / 2).toFloat(); val cy = ((m.min[1] + m.max[1]) / 3).toFloat()
    val r = max(hypot(m.max[0] - m.min[0], m.max[2] - m.min[2]).toFloat() / 2, 3f)
    val vfov = 42f * PI.toFloat() / 180; val hfov = 2 * atan(tan(vfov / 2) * w.toFloat() / max(1, h))
    dist = r / sin(min(vfov, hfov) / 2) * 0.92f
    target[0] = cx; target[1] = cy; target[2] = cz + r * 0.12f
    // same direction as the web: (-0.55, 0.78, 0.9)
    val n = sqrt(0.55f * 0.55f + 0.78f * 0.78f + 0.9f * 0.9f)
    pitch = asin(0.78f / n); yaw = kotlin.math.atan2(-0.55f, 0.9f)
  }

  private fun eye(): FloatArray = floatArrayOf(
    target[0] + dist * cos(pitch) * sin(yaw), target[1] + dist * sin(pitch), target[2] + dist * cos(pitch) * cos(yaw))

  override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
    GLES20.glClearColor(0.02f, 0.024f, 0.031f, 1f)
    GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    prog = program(VS, FS)
    cube = buffer(cubeVerts())
    val sv = sphereVerts(16, 24); sphereCount = sv.size / 6; sphere = buffer(sv)
  }

  override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
    w = width; h = height
    GLES20.glViewport(0, 0, width, height)
    Matrix.perspectiveM(proj, 0, 42f, width.toFloat() / max(1, height), 0.1f, 200f)
    wantFit = true
  }

  override fun onDrawFrame(gl: GL10?) {
    if (wantFit && model != null) { fit(); wantFit = false }
    if (dark) GLES20.glClearColor(0f, 0f, 0f, 1f) else GLES20.glClearColor(0.949f, 0.949f, 0.969f, 1f)
    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
    val e = eye()
    Matrix.setLookAtM(view, 0, e[0], e[1], e[2], target[0], target[1], target[2], 0f, 1f, 0f)
    Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
    GLES20.glUseProgram(prog)

    // lights: up to 8 bulbs that are on
    val m = model
    val spots = m?.bulbs?.filter { it.f in visible } ?: emptyList()
    val lp = FloatArray(24); val lc = FloatArray(24); var n = 0
    val bulbColors = HashMap<String, FloatArray?>()
    for (sp in spots) {
      val b = sp.bulb?.let { bulbs[it] }
      if (b != null && b.state.isOn) {
        val c = LightColor.of(b.state); val k = 0.4f + 1.6f * b.state.brightness / 255f
        val col = floatArrayOf(c.r / 255f, c.g / 255f, c.b / 255f)
        bulbColors[sp.fixture] = col
        if (n < 8) {
          lp[n * 3] = sp.p[0].toFloat(); lp[n * 3 + 1] = sp.p[1].toFloat(); lp[n * 3 + 2] = sp.p[2].toFloat()
          lc[n * 3] = col[0] * k; lc[n * 3 + 1] = col[1] * k; lc[n * 3 + 2] = col[2] * k; n++
        }
      } else bulbColors[sp.fixture] = null
    }
    GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uN"), n)
    GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uDay"), if (dark) 1f else 1.75f)
    GLES20.glUniform3fv(GLES20.glGetUniformLocation(prog, "uLP"), 8, lp, 0)
    GLES20.glUniform3fv(GLES20.glGetUniformLocation(prog, "uLC"), 8, lc, 0)

    // ground
    drawMesh(cube, 36, floatArrayOf(4f, -0.13f, 3f), floatArrayOf(120f, 0.02f, 120f), if (dark) floatArrayOf(0.043f, 0.05f, 0.063f) else floatArrayOf(0.6f, 0.61f, 0.64f), floatArrayOf(0f, 0f, 0f), 1f)
    for (b in drawBoxes) {
      if (b.alpha < 1f) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false) }
      drawMesh(cube, 36, b.c, b.z, b.color, b.emissive, b.alpha)
      if (b.alpha < 1f) { GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(true) }
    }
    for (sp in spots) {
      val col = bulbColors[sp.fixture]
      val pos = floatArrayOf(sp.p[0].toFloat(), sp.p[1].toFloat(), sp.p[2].toFloat())
      if (col != null) {
        drawMesh(sphere, sphereCount, pos, floatArrayOf(0.22f, 0.22f, 0.22f), col, floatArrayOf(col[0] * 1.6f, col[1] * 1.6f, col[2] * 1.6f), 1f)
        // halo
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE); GLES20.glDepthMask(false)
        drawMesh(sphere, sphereCount, pos, floatArrayOf(0.55f, 0.55f, 0.55f), col, floatArrayOf(col[0], col[1], col[2]), 0.22f)
        GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(true)
      } else drawMesh(sphere, sphereCount, pos, floatArrayOf(0.22f, 0.22f, 0.22f), floatArrayOf(0.28f, 0.28f, 0.29f), floatArrayOf(0f, 0f, 0f), 1f)
    }

    // room labels, projected for the Compose overlay (about 15 times a second)
    val now = System.currentTimeMillis()
    if (showLabels && m != null && now - lastLabels > 66) {
      lastLabels = now
      val out = ArrayList<Triple<String, Float, Float>>()
      val v = FloatArray(4); val p = FloatArray(4)
      for (l in m.labels) {
        if (l.f !in visible) continue
        v[0] = l.p[0].toFloat(); v[1] = l.p[1].toFloat() + 0.25f; v[2] = l.p[2].toFloat(); v[3] = 1f
        Matrix.multiplyMV(p, 0, vp, 0, v, 0)
        if (p[3] <= 0f) continue
        out.add(Triple(l.text, (p[0] / p[3] + 1) / 2 * w, (1 - p[1] / p[3]) / 2 * h))
      }
      onLabels(out)
    }
  }

  private fun drawMesh(buf: FloatBuffer, count: Int, c: FloatArray, z: FloatArray, color: FloatArray, em: FloatArray, alpha: Float) {
    Matrix.setIdentityM(modelM, 0)
    Matrix.translateM(modelM, 0, c[0], c[1], c[2])
    Matrix.scaleM(modelM, 0, z[0], z[1], z[2])
    Matrix.multiplyMM(mvp, 0, vp, 0, modelM, 0)
    GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uMVP"), 1, false, mvp, 0)
    GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uM"), 1, false, modelM, 0)
    GLES20.glUniform4f(GLES20.glGetUniformLocation(prog, "uColor"), color[0], color[1], color[2], alpha)
    GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uEm"), em[0], em[1], em[2])
    val aPos = GLES20.glGetAttribLocation(prog, "aPos"); val aN = GLES20.glGetAttribLocation(prog, "aN")
    buf.position(0); GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, buf); GLES20.glEnableVertexAttribArray(aPos)
    buf.position(3); GLES20.glVertexAttribPointer(aN, 3, GLES20.GL_FLOAT, false, 24, buf); GLES20.glEnableVertexAttribArray(aN)
    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
  }

  /** Runs on the GL thread: a ray from the camera through the tap. Bulbs win within a generous radius. */
  fun pick(x: Float, y: Float) {
    val m = model ?: return
    val inv = FloatArray(16)
    if (!Matrix.invertM(inv, 0, vp, 0)) return
    val nx = 2 * x / w - 1; val ny = 1 - 2 * y / h
    val a = FloatArray(4); val b = FloatArray(4)
    Matrix.multiplyMV(a, 0, inv, 0, floatArrayOf(nx, ny, -1f, 1f), 0)
    Matrix.multiplyMV(b, 0, inv, 0, floatArrayOf(nx, ny, 1f, 1f), 0)
    val o = floatArrayOf(a[0] / a[3], a[1] / a[3], a[2] / a[3])
    val d = floatArrayOf(b[0] / b[3] - o[0], b[1] / b[3] - o[1], b[2] / b[3] - o[2])
    val len = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); for (i in 0..2) d[i] /= len
    var best: Geometry.BulbSpot? = null; var bestD = 0.45f
    for (sp in m.bulbs) {
      if (sp.f !in visible || sp.bulb == null) continue
      val v = floatArrayOf(sp.p[0].toFloat() - o[0], sp.p[1].toFloat() - o[1], sp.p[2].toFloat() - o[2])
      val t = v[0] * d[0] + v[1] * d[1] + v[2] * d[2]
      if (t < 0) continue
      val px = v[0] - t * d[0]; val py = v[1] - t * d[1]; val pz = v[2] - t * d[2]
      val dd = sqrt(px * px + py * py + pz * pz)
      if (dd < bestD) { bestD = dd; best = sp }
    }
    best?.let { onPick(Pick.BulbHit(it.bulb!!, it.s)); return }
    var hitT = Float.MAX_VALUE; var hitS: String? = null
    for (bx in drawBoxes) {
      if (bx.k == "glass") continue
      val t = rayBox(o, d, bx.c, bx.z) ?: continue
      if (t < hitT) { hitT = t; hitS = bx.s }
    }
    onPick(hitS?.let { Pick.SpaceHit(it) } ?: Pick.None)
  }

  private fun rayBox(o: FloatArray, d: FloatArray, c: FloatArray, z: FloatArray): Float? {
    var tmin = -Float.MAX_VALUE; var tmax = Float.MAX_VALUE
    for (i in 0..2) {
      val lo = c[i] - z[i] / 2; val hi = c[i] + z[i] / 2
      if (kotlin.math.abs(d[i]) < 1e-6f) { if (o[i] < lo || o[i] > hi) return null; continue }
      var t1 = (lo - o[i]) / d[i]; var t2 = (hi - o[i]) / d[i]
      if (t1 > t2) { val tt = t1; t1 = t2; t2 = tt }
      tmin = max(tmin, t1); tmax = min(tmax, t2)
      if (tmin > tmax) return null
    }
    return if (tmax < 0) null else max(tmin, 0f)
  }

  companion object {
    const val VS = """
      uniform mat4 uMVP; uniform mat4 uM;
      attribute vec3 aPos; attribute vec3 aN;
      varying vec3 vN; varying vec3 vW;
      void main() { vN = aN; vW = (uM * vec4(aPos, 1.0)).xyz; gl_Position = uMVP * vec4(aPos, 1.0); }
    """
    const val FS = """
      precision mediump float;
      uniform vec4 uColor; uniform vec3 uEm; uniform int uN; uniform vec3 uLP[8]; uniform vec3 uLC[8]; uniform float uDay;
      varying vec3 vN; varying vec3 vW;
      void main() {
        vec3 n = normalize(vN);
        // sky and ground (hemisphere), a soft sun, then every bulb that's on
        vec3 light = mix(vec3(0.16, 0.13, 0.10), vec3(0.62, 0.68, 0.82), n.y * 0.5 + 0.5) * 0.85 * uDay;
        light += vec3(1.0, 0.94, 0.86) * max(dot(n, normalize(vec3(-0.4, 0.85, 0.5))), 0.0) * 0.55 * uDay;
        for (int i = 0; i < 8; i++) {
          if (i >= uN) break;
          vec3 L = uLP[i] - vW; float d = length(L);
          float att = 1.0 / (1.0 + 0.35 * d + 0.55 * d * d);
          light += uLC[i] * max(dot(n, L / d), 0.0) * att * 3.2;
        }
        gl_FragColor = vec4(uColor.rgb * light + uEm, uColor.a);
      }
    """

    fun program(vs: String, fs: String): Int {
      fun shader(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
      val p = GLES20.glCreateProgram()
      GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs))
      GLES20.glLinkProgram(p)
      return p
    }

    fun buffer(a: FloatArray): FloatBuffer =
      ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

    /** A unit cube centred on 0, as triangles with face normals (x, y, z, nx, ny, nz). */
    fun cubeVerts(): FloatArray {
      val f = ArrayList<Float>()
      fun face(n: FloatArray, a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray) {
        for (v in listOf(a, b, c, a, c, d)) { f.addAll(v.toList()); f.addAll(n.toList()) }
      }
      val h = 0.5f
      face(floatArrayOf(0f, 0f, 1f), floatArrayOf(-h, -h, h), floatArrayOf(h, -h, h), floatArrayOf(h, h, h), floatArrayOf(-h, h, h))
      face(floatArrayOf(0f, 0f, -1f), floatArrayOf(h, -h, -h), floatArrayOf(-h, -h, -h), floatArrayOf(-h, h, -h), floatArrayOf(h, h, -h))
      face(floatArrayOf(1f, 0f, 0f), floatArrayOf(h, -h, h), floatArrayOf(h, -h, -h), floatArrayOf(h, h, -h), floatArrayOf(h, h, h))
      face(floatArrayOf(-1f, 0f, 0f), floatArrayOf(-h, -h, -h), floatArrayOf(-h, -h, h), floatArrayOf(-h, h, h), floatArrayOf(-h, h, -h))
      face(floatArrayOf(0f, 1f, 0f), floatArrayOf(-h, h, h), floatArrayOf(h, h, h), floatArrayOf(h, h, -h), floatArrayOf(-h, h, -h))
      face(floatArrayOf(0f, -1f, 0f), floatArrayOf(-h, -h, -h), floatArrayOf(h, -h, -h), floatArrayOf(h, -h, h), floatArrayOf(-h, -h, h))
      return f.toFloatArray()
    }

    /** A unit-diameter sphere (radius 0.5) so it scales like the cube. */
    fun sphereVerts(stacks: Int, slices: Int): FloatArray {
      val out = ArrayList<Float>()
      fun p(i: Int, j: Int): FloatArray {
        val th = PI * i / stacks; val ph = 2 * PI * j / slices
        return floatArrayOf((sin(th) * cos(ph)).toFloat(), cos(th).toFloat(), (sin(th) * sin(ph)).toFloat())
      }
      for (i in 0 until stacks) for (j in 0 until slices) {
        val a = p(i, j); val b = p(i + 1, j); val c = p(i + 1, j + 1); val d = p(i, j + 1)
        for (v in listOf(a, b, c, a, c, d)) { out.add(v[0] * 0.5f); out.add(v[1] * 0.5f); out.add(v[2] * 0.5f); out.add(v[0]); out.add(v[1]); out.add(v[2]) }
      }
      return out.toFloatArray()
    }
  }
}
