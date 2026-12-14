package tech.nishitrk.lights.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bathtub
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.DoorFront
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Stairs
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Weekend
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.nishitrk.lights.logic.Bulb
import tech.nishitrk.lights.logic.LightColor
import tech.nishitrk.lights.logic.RGB
import tech.nishitrk.lights.logic.Summary

/**
 * The same tokens as web/css/app.css and apple/App/Theme.swift, after Paisa Pulse's rules: light and dark follow the
 * system (Settings can force one), content sits on solid surfaces, glass only on floating controls, one accent colour.
 * `dark` and `accentHex` are Compose state, so every screen reading T redraws when they change.
 */
object T {
  var dark by mutableStateOf(true)
  var accentHex by mutableStateOf("#FFD60A")
  private fun d(dk: Long, lt: Long) = Color(if (dark) dk else lt)
  val bg get() = d(0xFF000000, 0xFFF2F2F7)
  val surface get() = d(0xFF1C1C1E, 0xFFFFFFFF)
  val on get() = hex(accentHex)
  /** Text on the accent: dark on bright accents (yellow), white on deep ones. */
  val onAccent get() = if (luminance(accentHex) > 0.4) Color(0xFF111111) else Color.White
  val text get() = d(0xFFF5F5F7, 0xFF000000)
  val text2 get() = d(0x99EBEBF5, 0x993C3C43)
  val text3 get() = d(0x4DEBEBF5, 0x4D3C3C43)
  val sep get() = d(0x24FFFFFF, 0x1F3C3C43)
  /** iOS system fills: chips, steppers, sliders, the selected segment. */
  val fill get() = d(0x3D767680, 0x1F767680)
  val fillSel get() = d(0x2EFFFFFF, 0xFFFFFFFF)
  val green get() = d(0xFF30D158, 0xFF34C759)
  val red get() = d(0xFFFF453A, 0xFFFF3B30)
  val orange get() = d(0xFFFF9F0A, 0xFFFF9500)
  val tint get() = d(0xFF0A84FF, 0xFF007AFF)
  val sheet get() = d(0xFF1C1C1E, 0xFFF2F2F7)
  val tileOff get() = d(0xFF1C1C1E, 0x1F787880)
  val tileOn get() = d(0xFFF5F5F7, 0xFFFFFFFF)
  val glassFill get() = d(0x8C1C1C1E, 0xB8F9F9FB)
  val glassEdge get() = d(0x26FFFFFF, 0x14000000)
}

/** Appearance settings (Settings › Appearance), kept in the app's SharedPreferences like the rest. */
object Look {
  private var prefs: android.content.SharedPreferences? = null
  /** "system", "light" or "dark" */
  var theme by mutableStateOf("system")
    private set
  var accent by mutableStateOf("yellow")
    private set
  var custom by mutableStateOf("#FF9F0A")
    private set
  val hex: String get() = if (accent == "custom") custom else ACCENTS.firstOrNull { it.first == accent }?.second ?: ACCENTS[0].second
  fun init(ctx: android.content.Context) {
    val p = ctx.getSharedPreferences("lights", android.content.Context.MODE_PRIVATE); prefs = p
    theme = p.getString("theme", "system") ?: "system"; accent = p.getString("accent", "yellow") ?: "yellow"; custom = p.getString("accentCustom", "#FF9F0A") ?: "#FF9F0A"
  }
  fun chooseTheme(v: String) { theme = v; prefs?.edit()?.putString("theme", v)?.apply() }
  fun chooseAccent(key: String, customHex: String? = null) {
    accent = key; if (customHex != null) custom = customHex
    prefs?.edit()?.putString("accent", key)?.putString("accentCustom", custom)?.apply()
  }
}

/** Accent presets, the same as web/js/theme.js and Theme.swift, plus "custom". */
val ACCENTS = listOf("yellow" to "#FFD60A", "orange" to "#FF9F0A", "pink" to "#FF375F", "purple" to "#BF5AF2",
  "indigo" to "#7D7AFF", "blue" to "#0A84FF", "teal" to "#40C8E0", "green" to "#30D158")
/** Swatches for the custom accent (Android has no system colour picker). */
val CUSTOM_SWATCHES = listOf("#FF3B30", "#FF6B35", "#FFB800", "#A2D729", "#00C7BE", "#32ADE6", "#5856D6", "#AF52DE", "#FF2D92", "#A2845E")

fun hex(s: String): Color = Color(0xFF000000 or (s.removePrefix("#").toLongOrNull(16) ?: 0xFFD60A))
fun luminance(s: String): Double {
  val v = s.removePrefix("#").toLongOrNull(16) ?: 0xFFD60A
  fun f(c: Long): Double { val x = c / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
  return 0.2126 * f((v shr 16) and 0xFF) + 0.7152 * f((v shr 8) and 0xFF) + 0.0722 * f(v and 0xFF)
}

fun RGB.color() = Color(r, g, b)

/** Liquid Glass, Android edition, for floating controls only (tab bar, toolbars, HUD): a translucent fill, a light top edge, a soft shadow. */
fun Modifier.glass(radius: Dp = 26.dp, fill: Color? = null): Modifier {
  val shape = RoundedCornerShape(radius)
  val sh = Color.Black.copy(alpha = if (T.dark) 0.5f else 0.16f)
  return this
    .shadow(if (T.dark) 18.dp else 14.dp, shape, ambientColor = sh, spotColor = sh)
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (T.dark) 0.1f else 0.5f), Color.White.copy(alpha = if (T.dark) 0.04f else 0.2f))))
    .then(if (fill != null) Modifier.background(fill) else Modifier)
    .background(T.glassFill)
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (T.dark) 0.26f else 0.9f), T.glassEdge)), shape)
}

/** Solid content surface (cards, list groups): what everything that isn't floating sits on. */
fun Modifier.card(radius: Dp = 22.dp, color: Color? = null): Modifier =
  this.clip(RoundedCornerShape(radius)).background(color ?: T.surface)

fun groupIcon(name: String?): ImageVector = when (name) {
  "sofa" -> Icons.Rounded.Weekend; "bed" -> Icons.Rounded.Bed; "tv" -> Icons.Rounded.Tv; "moon" -> Icons.Rounded.Bedtime
  "sun" -> Icons.Rounded.WbSunny; "book" -> Icons.Rounded.Book; "sparkle" -> Icons.Rounded.AutoAwesome; "music" -> Icons.Rounded.MusicNote
  "power" -> Icons.Rounded.PowerSettingsNew; "door" -> Icons.Rounded.DoorFront; "kitchen" -> Icons.Rounded.Kitchen
  "bath" -> Icons.Rounded.Bathtub; "stairs" -> Icons.Rounded.Stairs
  else -> Icons.Rounded.Lightbulb
}

fun Modifier.tap(onClick: () -> Unit): Modifier = this.clickable(interactionSource = null, indication = null, onClick = onClick)

/** Tap runs [onTap]; press and hold runs [onLongPress]. No ripple, to match [tap]. */
fun Modifier.tapHold(onTap: () -> Unit, onLongPress: () -> Unit): Modifier =
  this.pointerInput(onTap, onLongPress) { detectTapGestures(onLongPress = { onLongPress() }, onTap = { onTap() }) }

/** A round icon that glows in the light's colour when it's on. */
@Composable
fun GlowIcon(icon: ImageVector, on: Boolean, color: Color, size: Dp = 38.dp, modifier: Modifier = Modifier) {
  val bg by animateColorAsState(if (on) color else T.fill, label = "glow")
  Box(
    modifier
      .size(size)
      .drawBehind { if (on) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.7f), Color.Transparent), radius = this.size.minDimension), radius = this.size.minDimension) }
      .clip(CircleShape).background(bg),
    contentAlignment = Alignment.Center,
  ) { Icon(icon, null, tint = if (on) Color.Black.copy(alpha = 0.8f) else T.text2, modifier = Modifier.size(size * 0.5f)) }
}

/** Apple Home style tile: tap to switch on/off, press and hold to open the colour/brightness/scenes controls. */
@Composable
fun LightTile(title: String, icon: ImageVector, bulbs: List<Bulb>, onToggle: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier, status: String? = null, floating: Boolean = false) {
  val s = Summary(bulbs)
  val c = LightColor.of(s.lead).color()
  val bg by animateColorAsState(if (s.on) T.tileOn else if (floating) Color.Transparent else T.tileOff, label = "tile")
  val shape = RoundedCornerShape(22.dp)
  // over the 3D house the tiles float, so they get glass; everywhere else they're solid
  val surface = when {
    s.on -> Modifier.shadow(10.dp, shape, ambientColor = Color.Black.copy(alpha = 0.15f), spotColor = Color.Black.copy(alpha = 0.15f)).clip(shape)
    floating -> Modifier.glass(22.dp)
    else -> Modifier.clip(shape)
  }
  Row(
    modifier.defaultMinSize(minHeight = 74.dp).then(surface).background(bg).tapHold(onTap = onToggle, onLongPress = onOpen).padding(14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    GlowIcon(icon, s.on, c)
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
      Text(title, color = if (s.on) Color.Black else T.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(status ?: s.status, color = if (s.on) Color.Black.copy(alpha = 0.55f) else T.text2, fontSize = 13.sp, maxLines = 1)
    }
    if (bulbs.any { !it.connected }) Box(Modifier.size(7.dp).clip(CircleShape).background(T.red))
  }
}

/** iOS style switch. */
@Composable
fun IosSwitch(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
  val bg by animateColorAsState(if (on) T.green else T.fill, label = "sw")
  val x by animateDpAsState(if (on) 20.dp else 0.dp, spring(dampingRatio = 0.62f, stiffness = 500f), label = "knob")
  Box(modifier.size(52.dp, 32.dp).clip(RoundedCornerShape(50)).background(bg).tap { onChange(!on) }.padding(2.dp)) {
    Box(Modifier.offset(x = x).size(28.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Color.White))
  }
}

/** iOS segmented control. */
@Composable
fun Segmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
  Row(modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(T.fill).padding(3.dp)) {
    options.forEach { (id, label) ->
      val on = id == selected
      Box(
        Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(50))
          .then(if (on) Modifier.shadow(if (T.dark) 0.dp else 3.dp, RoundedCornerShape(50)) else Modifier)
          .clip(RoundedCornerShape(50)).background(if (on) T.fillSel else Color.Transparent).tap { onSelect(id) },
        contentAlignment = Alignment.Center,
      ) { Text(label, color = if (on) T.text else T.text2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    }
  }
}

/** A capsule button: glass, or the prominent one in the accent colour. */
@Composable
fun GlassButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, prominent: Boolean = false, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
  val fg = when { prominent -> T.onAccent; danger -> T.red; else -> T.text }
  Row(
    modifier
      .height(48.dp)
      .then(if (prominent) Modifier.shadow(12.dp, RoundedCornerShape(50), spotColor = T.on).clip(RoundedCornerShape(50)).background(T.on) else Modifier.glass(50.dp))
      .then(if (enabled) Modifier.tap(onClick) else Modifier)
      .padding(horizontal = 18.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
  ) {
    if (icon != null) { Icon(icon, null, tint = fg.copy(alpha = if (enabled) 1f else 0.35f), modifier = Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)) }
    Text(text, color = fg.copy(alpha = if (enabled) 1f else 0.35f), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1)
  }
}

@Composable
fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, dot: Color? = null, onClick: () -> Unit) {
  Row(
    modifier.height(34.dp).clip(RoundedCornerShape(50)).background(if (on) T.text else T.fill)
      .tap(onClick).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (dot != null) { Box(Modifier.size(9.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(6.dp)) }
    Text(text, color = if (on) T.bg else T.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
  }
}

/** iOS inset grouped list. */
@Composable
fun ListGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  Column(modifier.fillMaxWidth().card(20.dp)) { content() }
}

@Composable
fun ListRow(modifier: Modifier = Modifier, divider: Boolean = true, onClick: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
  Column {
    if (divider) Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(T.sep))
    Row(
      modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 16.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically, content = content,
    )
  }
}

@Composable
fun Caps(text: String, modifier: Modifier = Modifier) {
  Text(text.uppercase(), color = T.text2, fontSize = 13.sp, letterSpacing = 0.5.sp, modifier = modifier.padding(start = 16.dp, top = 22.dp, bottom = 8.dp))
}

@Composable
fun Note(text: String) {
  Text(text, color = T.text2, fontSize = 14.sp, lineHeight = 19.sp,
    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).card(16.dp).padding(14.dp))
}

/** Number with − and +, in metres (Build). */
@Composable
fun Stepper(value: Double, onChange: (Double) -> Unit, step: Double = 0.1, min: Double = 0.6, max: Double = 40.0, unit: String = "m") {
  Row(Modifier.height(34.dp).clip(RoundedCornerShape(12.dp)).background(T.fill), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(40.dp, 34.dp).tap { onChange(((value - step).coerceIn(min, max) * 100).let { Math.round(it) / 100.0 }) }, contentAlignment = Alignment.Center) { Text("−", color = T.text, fontSize = 20.sp) }
    Text(String.format("%.2f %s", value, unit), color = T.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(72.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Box(Modifier.size(40.dp, 34.dp).tap { onChange(((value + step).coerceIn(min, max) * 100).let { Math.round(it) / 100.0 }) }, contentAlignment = Alignment.Center) { Text("+", color = T.text, fontSize = 20.sp) }
  }
}

/** Lights that are on tint the background, softly (the web app's .ambient). */
@Composable
fun Ambient(colors: List<Color>, modifier: Modifier = Modifier) {
  val spots = remember { listOf(Offset(0.2f, 0.1f), Offset(0.85f, 0.25f), Offset(0.3f, 0.85f), Offset(0.8f, 0.8f)) }
  Box(modifier.background(T.bg).drawBehind {
    if (colors.isEmpty()) drawCircle(Brush.radialGradient(listOf(T.on.copy(alpha = 0.1f), Color.Transparent), center = Offset(size.width / 2, 0f), radius = size.width), radius = size.width, center = Offset(size.width / 2, 0f))
    colors.take(4).forEachIndexed { i, c ->
      val ctr = Offset(spots[i].x * size.width, spots[i].y * size.height)
      drawCircle(Brush.radialGradient(listOf(c.copy(alpha = if (T.dark) 0.33f else 0.15f), Color.Transparent), center = ctr, radius = size.width * 0.8f), radius = size.width * 0.8f, center = ctr)
    }
  })
}
