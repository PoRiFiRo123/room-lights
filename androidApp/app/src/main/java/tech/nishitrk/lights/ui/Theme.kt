package tech.nishitrk.lights.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.remember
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

/** The same tokens as web/css/app.css and apple/App/Theme.swift: dark, glass, Apple Home yellow. */
object T {
  val bg = Color(0xFF050608)
  val on = Color(0xFFFFD60A)
  val text = Color(0xFFF5F5F7)
  val text2 = Color(0x9EEBEBF5)
  val text3 = Color(0x52EBEBF5)
  val sep = Color(0x17FFFFFF)
  val green = Color(0xFF30D158)
  val red = Color(0xFFFF453A)
  val tint = Color(0xFF0A84FF)
  val sheet = Color(0xF21C1C20)
}

fun RGB.color() = Color(r, g, b)

/** Liquid Glass, Android edition: a translucent fill, a light top edge and a soft shadow. */
fun Modifier.glass(radius: Dp = 26.dp, fill: Color? = null): Modifier {
  val shape = RoundedCornerShape(radius)
  return this
    .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.5f), spotColor = Color.Black.copy(alpha = 0.5f))
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.06f))))
    .then(if (fill != null) Modifier.background(fill) else Modifier)
    .background(Color(0x66141418))
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.3f), Color.White.copy(alpha = 0.05f))), shape)
}

fun groupIcon(name: String?): ImageVector = when (name) {
  "sofa" -> Icons.Rounded.Weekend; "bed" -> Icons.Rounded.Bed; "tv" -> Icons.Rounded.Tv; "moon" -> Icons.Rounded.Bedtime
  "sun" -> Icons.Rounded.WbSunny; "book" -> Icons.Rounded.Book; "sparkle" -> Icons.Rounded.AutoAwesome; "music" -> Icons.Rounded.MusicNote
  "power" -> Icons.Rounded.PowerSettingsNew; "door" -> Icons.Rounded.DoorFront; "kitchen" -> Icons.Rounded.Kitchen
  "bath" -> Icons.Rounded.Bathtub; "stairs" -> Icons.Rounded.Stairs
  else -> Icons.Rounded.Lightbulb
}

fun Modifier.tap(onClick: () -> Unit): Modifier = this.clickable(interactionSource = null, indication = null, onClick = onClick)

/** A round icon that glows in the light's colour when it's on. */
@Composable
fun GlowIcon(icon: ImageVector, on: Boolean, color: Color, size: Dp = 38.dp, modifier: Modifier = Modifier) {
  val bg by animateColorAsState(if (on) color else Color.White.copy(alpha = 0.12f), label = "glow")
  Box(
    modifier
      .size(size)
      .drawBehind { if (on) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.7f), Color.Transparent), radius = this.size.minDimension), radius = this.size.minDimension) }
      .clip(CircleShape).background(bg),
    contentAlignment = Alignment.Center,
  ) { Icon(icon, null, tint = if (on) Color.Black.copy(alpha = 0.8f) else T.text2, modifier = Modifier.size(size * 0.5f)) }
}

/** Apple Home style tile: tap the icon to switch, the rest to open the controls. */
@Composable
fun LightTile(title: String, icon: ImageVector, bulbs: List<Bulb>, onToggle: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier, status: String? = null) {
  val s = Summary(bulbs)
  val c = LightColor.of(s.lead).color()
  val bg by animateColorAsState(if (s.on) Color.White.copy(alpha = 0.9f) else Color.Transparent, label = "tile")
  Row(
    modifier.defaultMinSize(minHeight = 70.dp).glass(20.dp).background(bg).tap(onOpen).padding(14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    GlowIcon(icon, s.on, c, modifier = Modifier.tap(onToggle))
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
  val bg by animateColorAsState(if (on) T.green else Color(0x5C787880), label = "sw")
  val x by animateDpAsState(if (on) 20.dp else 0.dp, spring(dampingRatio = 0.62f, stiffness = 500f), label = "knob")
  Box(modifier.size(52.dp, 32.dp).clip(RoundedCornerShape(50)).background(bg).tap { onChange(!on) }.padding(2.dp)) {
    Box(Modifier.offset(x = x).size(28.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Color.White))
  }
}

/** iOS segmented control. */
@Composable
fun Segmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
  Row(modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color(0x3D767680)).padding(3.dp)) {
    options.forEach { (id, label) ->
      val on = id == selected
      Box(
        Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(50))
          .background(if (on) Color.White.copy(alpha = 0.18f) else Color.Transparent).tap { onSelect(id) },
        contentAlignment = Alignment.Center,
      ) { Text(label, color = if (on) T.text else T.text2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    }
  }
}

/** A capsule button: glass, or the prominent yellow one. */
@Composable
fun GlassButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, prominent: Boolean = false, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
  val fg = when { prominent -> Color(0xFF111111); danger -> T.red; else -> T.text }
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
    modifier.height(34.dp).clip(RoundedCornerShape(50)).background(if (on) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.08f))
      .tap(onClick).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (dot != null) { Box(Modifier.size(9.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(6.dp)) }
    Text(text, color = if (on) Color(0xFF111111) else T.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
  }
}

/** iOS inset grouped list. */
@Composable
fun ListGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.07f))) { content() }
}

@Composable
fun ListRow(modifier: Modifier = Modifier, divider: Boolean = true, onClick: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
  Column {
    if (divider) Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(T.sep))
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
    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)).padding(14.dp))
}

/** Number with − and +, in metres (Build). */
@Composable
fun Stepper(value: Double, onChange: (Double) -> Unit, step: Double = 0.1, min: Double = 0.6, max: Double = 40.0, unit: String = "m") {
  Row(Modifier.height(34.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x3D767680)), verticalAlignment = Alignment.CenterVertically) {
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
    if (colors.isEmpty()) drawCircle(Brush.radialGradient(listOf(Color(0x403C5078), Color.Transparent), center = Offset(size.width / 2, 0f), radius = size.width), radius = size.width, center = Offset(size.width / 2, 0f))
    colors.take(4).forEachIndexed { i, c ->
      val ctr = Offset(spots[i].x * size.width, spots[i].y * size.height)
      drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.33f), Color.Transparent), center = ctr, radius = size.width * 0.8f), radius = size.width * 0.8f, center = ctr)
    }
  })
}
