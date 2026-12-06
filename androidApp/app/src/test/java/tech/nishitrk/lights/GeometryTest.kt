package tech.nishitrk.lights

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.nishitrk.lights.logic.Geometry
import tech.nishitrk.lights.logic.House
import tech.nishitrk.lights.logic.LightColor
import tech.nishitrk.lights.logic.RGB
import tech.nishitrk.lights.logic.Space
import java.io.File

/**
 * Geometry must match web/js/geometry.js exactly: shared/fixtures/expected.json is made from the JS code.
 * The iPhone test (LightsTests.swift) checks the same cases.
 */
class GeometryTest {
  private val json = Json { ignoreUnknownKeys = true }
  private fun fixture(name: String): File = listOf("../../shared/fixtures/$name", "../shared/fixtures/$name", "shared/fixtures/$name").map { File(it) }.first { it.exists() }
  private val house: House = json.decodeFromString(House.serializer(), fixture("sample-house.json").readText())
  private val want: JsonObject = json.parseToJsonElement(fixture("expected.json").readText()).jsonObject
  private fun nums(a: Any?): List<Double> = (a as JsonArray).map { it.jsonPrimitive.double }

  @Test fun countsAndBounds() {
    val m = Geometry.build(house)
    assertEquals(want["total"]!!.jsonPrimitive.int, m.boxes.size)
    val counts = m.boxes.groupingBy { it.k }.eachCount()
    for ((k, v) in want["counts"]!!.jsonObject) assertEquals(k, v.jsonPrimitive.int, counts[k])
    val b = want["bounds"]!!.jsonObject
    assertEquals(nums(b["min"]), m.min)
    assertEquals(nums(b["max"]), m.max)
    assertEquals(want["labels"]!!.jsonPrimitive.int, m.labels.size)
  }

  @Test fun firstBoxesAndGlass() {
    val m = Geometry.build(house)
    want["first"]!!.jsonArray.forEachIndexed { i, e ->
      val w = e.jsonObject
      assertEquals("box $i", w["k"]!!.jsonPrimitive.content, m.boxes[i].k)
      assertEquals("box $i", w["s"]!!.jsonPrimitive.content, m.boxes[i].s)
      assertEquals("box $i centre", nums(w["c"]), m.boxes[i].c)
      assertEquals("box $i size", nums(w["z"]), m.boxes[i].z)
    }
    val glass = want["glass"]!!.jsonArray
    val mine = m.boxes.filter { it.k == "glass" }
    assertEquals(glass.size, mine.size)
    mine.zip(glass).forEach { (a, w) -> assertEquals(nums(w.jsonObject["c"]), a.c); assertEquals(nums(w.jsonObject["z"]), a.z) }
  }

  @Test fun bulbPositions() {
    val m = Geometry.build(house)
    val bulbs = want["bulbs"]!!.jsonArray
    assertEquals(bulbs.size, m.bulbs.size)
    m.bulbs.zip(bulbs).forEach { (a, w) ->
      assertEquals(w.jsonObject["fixture"]!!.jsonPrimitive.content, a.fixture)
      assertEquals(a.fixture, nums(w.jsonObject["p"]), a.p)
    }
  }

  @Test fun attachAndMagnet() {
    val living = house.floors[0].spaces[0]
    val e = Geometry.attach(living, "e", 3.0, 2.5, "room", "new", "door1")
    val we = want["attach_e"]!!.jsonObject
    assertEquals(we["x"]!!.jsonPrimitive.double, e.x, 0.0)
    assertEquals(we["y"]!!.jsonPrimitive.double, e.y, 0.0)
    val wo = we["openings"]!!.jsonArray[0].jsonObject
    assertEquals(wo["wall"]!!.jsonPrimitive.content, e.openings[0].wall)
    assertEquals(wo["at"]!!.jsonPrimitive.double, e.openings[0].at, 0.0)
    val st = Geometry.attach(living, "n", 1.2, 3.0, "stairs", "st", "x")
    val ws = want["attach_n_stairs"]!!.jsonObject
    assertEquals(ws["dir"]!!.jsonPrimitive.content, st.dir)
    assertEquals(ws["y"]!!.jsonPrimitive.double, st.y, 0.0)
    assertTrue(st.openings.isEmpty())
    val m = Geometry.magnet(house.floors[0], Space("drag", "", "room", 8.5, 0.13, 2.0, 2.0))
    val wm = want["magnet"]!!.jsonObject
    assertEquals(wm["x"]!!.jsonPrimitive.double, m.first, 0.0)
    assertEquals(wm["y"]!!.jsonPrimitive.double, m.second, 0.0)
  }

  @Test fun colours() {
    assertEquals(RGB(255, 0, 0), LightColor.hsv(0.0))
    assertEquals(RGB(0, 255, 0), LightColor.hsv(120.0))
    assertEquals(255, LightColor.kelvin(6600).r)
    val (h, s) = LightColor.toHS(RGB(0, 0, 255))
    assertEquals(240.0, h, 0.01); assertEquals(1.0, s, 0.01)
  }
}
