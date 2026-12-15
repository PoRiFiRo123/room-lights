package tech.nishitrk.lights.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LightbulbCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import tech.nishitrk.lights.Api
import tech.nishitrk.lights.BuildConfig
import tech.nishitrk.lights.Sheet
import tech.nishitrk.lights.SignedOut
import tech.nishitrk.lights.Store
import tech.nishitrk.lights.logic.Status
import java.net.URI

@Composable
fun SettingsScreen(store: Store, open: (Sheet) -> Unit, openBuild: () -> Unit = {}) {
  val st = store.status
  LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 120.dp)) {
    item { LargeTitle("Settings") }
    if (st?.demo == true) item { Note("Demo mode: pretend bulbs and an example house. Nothing here touches real lights.") }
    item {
      Caps("Appearance")
      ListGroup {
        ListRow(divider = false) {
          SettingsIcon(Icons.Rounded.Contrast, Color(0xFF5856D6)); Spacer(Modifier.width(12.dp))
          Text("Theme", color = T.text, modifier = Modifier.weight(1f))
        }
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
          Segmented(listOf("system" to "System", "light" to "Light", "dark" to "Dark"), Look.theme, onSelect = { Look.chooseTheme(it) })
        }
        ListRow {
          SettingsIcon(Icons.Rounded.Palette, Color(0xFFFF2D55)); Spacer(Modifier.width(12.dp))
          Text("Accent", color = T.text, modifier = Modifier.weight(1f))
          Text(if (Look.accent == "custom") "Custom" else Look.accent.replaceFirstChar { it.uppercase() }, color = T.text2)
        }
        Swatches(ACCENTS.map { it.first to it.second }, Look.accent) { k, _ -> Look.chooseAccent(k) }
        Text("CUSTOM", color = T.text3, fontSize = 12.sp, letterSpacing = 0.5.sp, modifier = Modifier.padding(start = 16.dp, top = 2.dp))
        Swatches(CUSTOM_SWATCHES.map { it to it }, if (Look.accent == "custom") Look.custom else "") { _, h -> Look.chooseAccent("custom", h) }
      }
    }
    item {
      Caps("Bulbs")
      ListGroup {
        store.bulbs.forEachIndexed { i, b ->
          ListRow(divider = i > 0, onClick = { open(Sheet.EditBulb(b)) }) {
            Icon(Icons.Rounded.Lightbulb, null, tint = T.text2); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
              Text(b.name, color = T.text)
              Text("${b.room} · ${if (b.connected) "connected" else "not reachable"}${if (b.driver == "mock") " · pretend" else if (b.driver == "google") " · via Google" else ""}", color = T.text2, fontSize = 13.sp)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = T.text3)
          }
        }
        ListRow(divider = store.bulbs.isNotEmpty(), onClick = { open(Sheet.AddBulb()) }) {
          SettingsIcon(Icons.Rounded.Add, Color(0xFF34C759)); Spacer(Modifier.width(12.dp)); Text("Add bulb", color = T.text)
        }
      }
    }
    item {
      Caps("Home")
      ListGroup {
        ListRow(divider = false, onClick = openBuild) {
          SettingsIcon(Icons.Rounded.Apartment, Color(0xFF007AFF)); Spacer(Modifier.width(12.dp))
          Text("House plan", color = T.text, modifier = Modifier.weight(1f))
          Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = T.text3)
        }
        ListRow(onClick = { open(Sheet.Schedules) }) {
          SettingsIcon(Icons.Rounded.Schedule, Color(0xFFFF9500)); Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f)) {
            Text("Schedules & Away", color = T.text)
            Text(schedulesSummary(store), color = T.text2, fontSize = 13.sp)
          }
          Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = T.text3)
        }
        ListRow(onClick = { open(Sheet.Google) }) {
          SettingsIcon(Icons.Rounded.Link, Color(0xFF4285F4)); Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f)) {
            Text("Google Home", color = T.text)
            Text(store.status?.google?.let { if (!it.linked) "For lights only Google can reach" else if (it.ok == false) "Linked, not working" else "Linked" }
              ?: "For lights only Google can reach", color = T.text2, fontSize = 13.sp)
          }
          Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = T.text3)
        }
      }
    }
    item {
      Caps("Frame")
      ListGroup {
        Kv("Server", Api.host.removePrefix("https://").removePrefix("http://"), divider = false) { open(Sheet.Connect) }
        Kv("Version", "${st?.server ?: "?"}")
        st?.who?.let { Kv("Signed in", it) }
        Kv("New bulbs use", if (st?.defaultDriver == "template") "Real Bluetooth" else "Pretend bulbs")
        Kv("Bulb protocol", if (st?.profileReady == true) "Ready" else "Not mapped yet", color = if (st?.profileReady == true) T.green else T.orange)
      }
    }
    item {
      Caps("App")
      ListGroup { Kv("Build", "${BuildConfig.BUILD_NUMBER}", divider = false) }
      Text("Room Lights · the same app on the web, Android and iPhone", color = T.text3, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
  }
}

@Composable
private fun Kv(k: String, v: String, divider: Boolean = true, color: Color = T.text2, onClick: (() -> Unit)? = null) {
  ListRow(divider = divider, onClick = onClick) { Text(k, color = T.text, modifier = Modifier.weight(1f)); Text(v, color = color, maxLines = 1) }
}

private fun schedulesSummary(store: Store): String {
  val n = store.schedules.count { it.enabled }
  val away = store.away.enabled
  return when {
    away && n > 0 -> "Away on · $n schedule${if (n > 1) "s" else ""}"
    away -> "Away mode on"
    n > 0 -> "$n schedule${if (n > 1) "s" else ""}"
    else -> "Off"
  }
}

/** First run (and Settings › Server): where Frame is, and how to sign in. */
@Composable
fun ConnectScreen(store: Store, onDone: () -> Unit) {
  var host by remember { mutableStateOf(Api.host) }
  var token by remember { mutableStateOf(Api.token ?: "") }
  var result by remember { mutableStateOf<String?>(null) }
  var signIn by remember { mutableStateOf(false) }
  var busy by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()

  fun save() {
    var h = host.trim()
    if (h.isNotEmpty() && !h.startsWith("http")) h = "http://$h"
    if (h.startsWith("http://") && runCatching { URI(h).port }.getOrDefault(-1) == -1) h += ":8090"
    host = h; Api.host = h; Api.token = token.ifBlank { null }
  }
  fun check() {
    save()
    scope.launch {
      busy = true
      try { Api.get<Status>("/api/status"); result = "Connected"; store.houseLoaded = false; store.needsSetup = false; store.refresh(); onDone() }
      catch (e: SignedOut) { result = if (host.startsWith("https://")) "Sign in with Cloudflare Access first." else "Frame wants a token." }
      catch (e: Exception) { result = e.message }
      busy = false
    }
  }

  if (signIn) {
    Box(Modifier.fillMaxWidth().height(620.dp)) { AccessWebView(host) { cookie -> Api.cookie = cookie; signIn = false; check() } }
    return
  }
  Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
    Icon(Icons.Rounded.LightbulbCircle, null, tint = T.on, modifier = Modifier.size(48.dp))
    Text("Connect to Frame", color = T.text, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
    Text("Frame is the Raspberry Pi that talks to your bulbs. At home use its address and port 8090. Away from home use its Cloudflare address.",
      color = T.text2, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
    Field("Address", host, { host = it }, "http://192.168.1.20:8090")
    Field("Token (only if you set one)", token, { token = it }, "web.token in config.yaml")
    GlassButton(if (busy) "Connecting…" else "Connect", Modifier.fillMaxWidth(), prominent = true, enabled = !busy) { check() }
    if (host.startsWith("https://")) GlassButton("Sign in with Cloudflare Access", Modifier.fillMaxWidth().padding(top = 10.dp)) { save(); signIn = true }
    result?.let { Text(it, color = if (it == "Connected") T.green else T.red, modifier = Modifier.padding(top = 12.dp)) }
  }
}

/** Cloudflare Access email-code sign-in, then keeps the CF_Authorization cookie (like the Frame app). */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AccessWebView(host: String, onCookie: (String) -> Unit) {
  var done by remember { mutableStateOf(false) }
  AndroidView(factory = { ctx ->
    WebView(ctx).apply {
      settings.javaScriptEnabled = true
      settings.domStorageEnabled = true
      setBackgroundColor(android.graphics.Color.BLACK)
      webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String) {
          if (done || URI(url).host != URI(host).host) return
          val c = CookieManager.getInstance().getCookie(url) ?: return
          val v = c.split(";").map { it.trim() }.firstOrNull { it.startsWith("CF_Authorization=") }?.removePrefix("CF_Authorization=") ?: return
          done = true; onCookie(v)
        }
      }
      loadUrl("$host/")
    }
  }, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(Color.Black))
}

/** A small coloured squircle with a white icon, like iOS Settings (and Paisa Pulse). */
@Composable
fun SettingsIcon(icon: ImageVector, color: Color) {
  Box(Modifier.size(29.dp).clip(RoundedCornerShape(7.dp)).background(color), contentAlignment = Alignment.Center) {
    Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
  }
}

/** A row of colour dots; the chosen one gets a ring. */
@Composable
private fun Swatches(items: List<Pair<String, String>>, selected: String, onPick: (String, String) -> Unit) {
  Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    items.forEach { (key, h) ->
      val on = key == selected
      Box(Modifier.size(38.dp).then(if (on) Modifier.border(2.dp, T.text, CircleShape) else Modifier).padding(4.dp).clip(CircleShape).background(hex(h)).tap { onPick(key, h) },
        contentAlignment = Alignment.Center) {
        if (on) Icon(Icons.Rounded.Check, null, tint = if (luminance(h) > 0.4) Color(0xFF111111) else Color.White, modifier = Modifier.size(16.dp))
      }
    }
  }
}
