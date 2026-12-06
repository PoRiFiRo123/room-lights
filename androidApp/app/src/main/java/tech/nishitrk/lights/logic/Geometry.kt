package tech.nishitrk.lights.logic

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * House geometry: the same algorithm as web/js/geometry.js and the iPhone app's Geometry.swift.
 * shared/fixtures/expected.json keeps them in step (GeometryTest checks it). World: x east, y up, z south (= plan y).
 */
object Geometry {
  const val T = 0.12
  const val SLAB = 0.1
  const val RAIL_H = 1.0
  const val BULB_OFF = 0.1
  private const val EPS = 0.05

  data class Box(val k: String, val f: String, val s: String, val c: List<Double>, val z: List<Double>)
  data class Label(val text: String, val f: String, val s: String, val p: List<Double>)
  data class BulbSpot(val fixture: String, val bulb: String?, val f: String, val s: String, val wall: String, val p: List<Double>)
  data class Model(val boxes: List<Box>, val labels: List<Label>, val bulbs: List<BulbSpot>, val min: List<Double>, val max: List<Double>)
  data class Line(val axisX: Boolean, val edge: Double, val from: Double, val to: Double, val inward: Double)
  data class Cut(val a: Double, val b: Double, val kind: String, val height: Double, val sill: Double)

  /** JavaScript's Math.round, so all three platforms agree to the millimetre. */
  fun jsRound(v: Double) = floor(v + 0.5)
  fun r3(v: Double) = jsRound(v * 1000) / 1000

  fun elevations(house: House): Map<String, Double> {
    val out = HashMap<String, Double>(); var e = 0.0
    for (f in house.floors.sortedBy { it.level }) { out[f.id] = e; e += f.height + SLAB }
    return out
  }

  fun wallLine(s: Space, wall: String): Line = when (wall) {
    "n" -> Line(true, s.y, s.x, s.x + s.w, 1.0)
    "s" -> Line(true, s.y + s.d, s.x, s.x + s.w, -1.0)
    "w" -> Line(false, s.x, s.y, s.y + s.d, 1.0)
    else -> Line(false, s.x + s.w, s.y, s.y + s.d, -1.0)
  }

  fun cuts(floor: Floor, s: Space, wall: String): List<Cut> {
    val me = wallLine(s, wall)
    val out = ArrayList<Cut>()
    for (o in floor.spaces) for (op in o.openings) {
      val l = wallLine(o, op.wall)
      if (l.axisX != me.axisX || abs(l.edge - me.edge) > EPS) continue
      val a = max(l.from + op.at, me.from); val b = min(l.from + op.at + op.width, me.to)
      if (b - a > 0.01) out.add(Cut(a, b, op.kind, op.height, op.sill ?: 0.0))
    }
    return out.sortedWith(compareBy<Cut>({ it.a }, { it.b }))
  }

  private fun box(out: MutableList<Box>, k: String, f: String, s: String, x0: Double, x1: Double, y0: Double, y1: Double, z0: Double, z1: Double) {
    if (x1 - x0 < 0.001 || y1 - y0 < 0.001 || z1 - z0 < 0.001) return
    out.add(Box(k, f, s, listOf(r3((x0 + x1) / 2), r3((y0 + y1) / 2), r3((z0 + z1) / 2)), listOf(r3(x1 - x0), r3(y1 - y0), r3(z1 - z0))))
  }

  private fun wallBox(out: MutableList<Box>, k: String, f: String, s: Space, line: Line, a: Double, b: Double, y0: Double, y1: Double, thick: Double) {
    val c = line.edge + line.inward * thick / 2
    if (line.axisX) box(out, k, f, s.id, a, b, y0, y1, c - thick / 2, c + thick / 2)
    else box(out, k, f, s.id, c - thick / 2, c + thick / 2, y0, y1, a, b)
  }

  fun build(house: House): Model {
    val elev = elevations(house)
    val boxes = ArrayList<Box>(); val labels = ArrayList<Label>(); val bulbs = ArrayList<BulbSpot>()
    for (floor in house.floors) {
      val e = elev[floor.id] ?: 0.0; val h = floor.height
      for (s in floor.spaces) {
        box(boxes, "slab", floor.id, s.id, s.x, s.x + s.w, e - SLAB, e, s.y, s.y + s.d)
        labels.add(Label(s.name, floor.id, s.id, listOf(r3(s.x + s.w / 2), r3(e + 0.05), r3(s.y + s.d / 2))))
        if (s.kind == "stairs") { stairs(boxes, floor, s, e, h); continue }
        val rail = s.kind == "balcony"
        val wallH = if (rail) RAIL_H else h; val thick = if (rail) 0.06 else T; val kind = if (rail) "rail" else "wall"
        for (wall in listOf("n", "e", "s", "w")) {
          val line = wallLine(s, wall)
          var pos = line.from
          for (cut in cuts(floor, s, wall)) {
            if (cut.a > pos) wallBox(boxes, kind, floor.id, s, line, pos, cut.a, e, e + wallH, thick)
            val a = max(cut.a, pos); val b = cut.b
            if (b > a) {
              if (cut.kind == "window") {
                val top = min(wallH, cut.sill + cut.height)
                wallBox(boxes, kind, floor.id, s, line, a, b, e, e + min(cut.sill, wallH), thick)
                wallBox(boxes, "glass", floor.id, s, line, a, b, e + cut.sill, e + top, 0.03)
                wallBox(boxes, kind, floor.id, s, line, a, b, e + top, e + wallH, thick)
              } else if (!rail) {
                wallBox(boxes, kind, floor.id, s, line, a, b, e + min(cut.height, wallH), e + wallH, thick)
              }
            }
            pos = max(pos, cut.b)
          }
          if (line.to > pos) wallBox(boxes, kind, floor.id, s, line, pos, line.to, e, e + wallH, thick)
        }
      }
    }
    val spaces = HashMap<String, Pair<Floor, Space>>()
    for (f in house.floors) for (s in f.spaces) spaces[s.id] = f to s
    for (x in house.fixtures) {
      val (f, s) = spaces[x.space] ?: continue
      bulbs.add(BulbSpot(x.id, x.bulb, f.id, x.space, x.wall, fixturePoint(s, x, elev[f.id] ?: 0.0, f.height)))
    }
    val (mn, mx) = bounds(boxes)
    return Model(boxes, labels, bulbs, mn, mx)
  }

  fun fixturePoint(s: Space, x: Fixture, e: Double, h: Double): List<Double> {
    if (x.wall == "c") return listOf(r3(s.x + x.at), r3(e + h - 0.18), r3(s.y + (x.at2 ?: (s.d / 2))))
    val line = wallLine(s, x.wall); val y = r3(e + x.h)
    val c = r3(line.edge + line.inward * (T + BULB_OFF)); val along = r3(line.from + x.at)
    return if (line.axisX) listOf(along, y, c) else listOf(c, y, along)
  }

  private fun stairs(boxes: MutableList<Box>, floor: Floor, s: Space, e: Double, h: Double) {
    val n = max(4, jsRound(h / 0.18).toInt()); val rise = (h + SLAB) / n
    val along = if (s.dir == "n" || s.dir == "s") s.d else s.w
    val run = along / n
    for (i in 0 until n) {
      val top = e + (i + 1) * rise
      var x0 = s.x; var x1 = s.x + s.w; var z0 = s.y; var z1 = s.y + s.d
      when (s.dir ?: "n") {
        "n" -> { z1 = s.y + s.d - i * run; z0 = z1 - run }
        "s" -> { z0 = s.y + i * run; z1 = z0 + run }
        "w" -> { x1 = s.x + s.w - i * run; x0 = x1 - run }
        else -> { x0 = s.x + i * run; x1 = x0 + run }
      }
      box(boxes, "step", floor.id, s.id, x0, x1, top - min(rise * 1.6, top - e), top, z0, z1)
    }
  }

  private fun bounds(boxes: List<Box>): Pair<List<Double>, List<Double>> {
    if (boxes.isEmpty()) return listOf(0.0, 0.0, 0.0) to listOf(4.0, 3.0, 4.0)
    val mn = DoubleArray(3) { Double.POSITIVE_INFINITY }; val mx = DoubleArray(3) { Double.NEGATIVE_INFINITY }
    for (b in boxes) for (i in 0..2) { mn[i] = min(mn[i], b.c[i] - b.z[i] / 2); mx[i] = max(mx[i], b.c[i] + b.z[i] / 2) }
    return mn.map { r3(it) } to mx.map { r3(it) }
  }

  // ---------- editing helpers (same as geometry.js) ----------

  fun snap(v: Double, step: Double = 0.05) = jsRound(v / step) * step

  fun attach(s: Space, wall: String, w: Double, d: Double, kind: String, id: String, openId: String): Space {
    val (x, y) = when (wall) {
      "n" -> (s.x + (s.w - w) / 2) to (s.y - d)
      "s" -> (s.x + (s.w - w) / 2) to (s.y + s.d)
      "w" -> (s.x - w) to (s.y + (s.d - d) / 2)
      else -> (s.x + s.w) to (s.y + (s.d - d) / 2)
    }
    val opposite = mapOf("n" to "s", "s" to "n", "e" to "w", "w" to "e")[wall] ?: "s"
    val len = if (opposite == "n" || opposite == "s") w else d
    val shared = min(len, if (wall == "n" || wall == "s") s.w else s.d)
    val width = min(if (kind == "balcony") 1.0 else 0.9, max(0.3, shared - 0.2))
    val base = Space(id, Kinds.niceName(kind), kind, r3(snap(x)), r3(snap(y)), w, d)
    return if (kind == "stairs") base.copy(dir = wall)
    else base.copy(openings = listOf(Opening(openId, opposite, if (kind == "hall") "arch" else "door", r3(snap((len - width) / 2)), width, 2.1, 0.0)))
  }

  fun overlaps(floor: Floor, s: Space): List<Space> = floor.spaces.filter { o ->
    o.id != s.id && min(o.x + o.w, s.x + s.w) - max(o.x, s.x) > 0.1 && min(o.y + o.d, s.y + s.d) - max(o.y, s.y) > 0.1
  }

  fun magnet(floor: Floor, s: Space, reach: Double = 0.25): Pair<Double, Double> {
    var bestX = reach; var bestY = reach; var dx = 0.0; var dy = 0.0
    for (o in floor.spaces) {
      if (o.id == s.id) continue
      for ((mine, theirs) in listOf(s.x to o.x, s.x to o.x + o.w, s.x + s.w to o.x, s.x + s.w to o.x + o.w)) {
        val g = abs(theirs - mine); if (g < bestX) { bestX = g; dx = theirs - mine }
      }
      for ((mine, theirs) in listOf(s.y to o.y, s.y to o.y + o.d, s.y + s.d to o.y, s.y + s.d to o.y + o.d)) {
        val g = abs(theirs - mine); if (g < bestY) { bestY = g; dy = theirs - mine }
      }
    }
    return r3(snap(s.x + dx)) to r3(snap(s.y + dy))
  }
}
