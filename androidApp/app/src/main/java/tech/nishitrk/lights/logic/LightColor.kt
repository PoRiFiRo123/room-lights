package tech.nishitrk.lights.logic

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Colour maths shared with web/js/ui.js and apple/App/Theme.swift. */
object LightColor {
  fun hsv(h: Double, s: Double = 1.0, v: Double = 1.0): RGB {
    fun f(n: Double): Int {
      val k = (n + h / 60) % 6
      return (255 * (v - v * s * max(0.0, min(min(k, 4 - k), 1.0)))).roundToInt()
    }
    return RGB(f(5.0), f(3.0), f(1.0))
  }

  fun toHS(c: RGB): Pair<Double, Double> {
    val r = c.r / 255.0; val g = c.g / 255.0; val b = c.b / 255.0
    val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
    var h = 0.0
    if (d > 0) h = if (mx == r) ((g - b) / d) % 6 else if (mx == g) (b - r) / d + 2 else (r - g) / d + 4
    return ((h * 60 + 360) % 360) to (if (mx > 0) d / mx else 0.0)
  }

  fun kelvin(k: Int): RGB {
    val t = k / 100.0
    val r: Double; val g: Double; val b: Double
    if (t <= 66) { r = 255.0; g = 99.47 * ln(t) - 161.12; b = if (t <= 19) 0.0 else 138.52 * ln(t - 10) - 305.04 }
    else { r = 329.7 * (t - 60).pow(-0.1332); g = 288.12 * (t - 60).pow(-0.0755); b = 255.0 }
    fun c(x: Double) = x.roundToInt().coerceIn(0, 255)
    return RGB(c(r), c(g), c(b))
  }

  /** The colour a light shows (glows, 3D, plan). Music cycles through the hues. */
  fun of(s: LightState): RGB {
    if (s.effect == "music") return hsv((System.currentTimeMillis() / 30.0) % 360, 0.8, 1.0)
    if (s.colorMode == "rgb" && s.color != null) return s.color
    return kelvin(s.colorTemp ?: 4000)
  }
}

/** The combined state of several bulbs: on if any is on; the first lit bulb leads. */
class Summary(bulbs: List<Bulb>) {
  private val lit = bulbs.filter { it.state.isOn }
  val on = lit.isNotEmpty()
  val onCount = lit.size
  val count = bulbs.size
  val lead: LightState = (lit.firstOrNull() ?: bulbs.firstOrNull())?.state ?: LightState("OFF", 255, "color_temp", "none", null, 4000)
  val percent get() = (lead.brightness / 2.55).roundToInt()
  val isScene get() = lead.effect != "none" && lead.effect != "music"
  val mode get() = if (lead.effect == "music") "music" else if (isScene) "scenes" else if (lead.colorMode == "rgb") "colour" else "white"
  val status: String get() = when {
    count == 0 -> "No lights"
    !on -> "Off"
    lead.effect == "music" -> "Music"
    isScene -> lead.effect
    else -> (if (onCount == count) "" else "$onCount on · ") + "$percent%"
  }
}
