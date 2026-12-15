package tech.nishitrk.lights

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apartment
import tech.nishitrk.lights.ui.ScenesScreen
import tech.nishitrk.lights.ui.AddGoogleBulb
import tech.nishitrk.lights.ui.GoogleLinkScreen
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.lightColorScheme
import tech.nishitrk.lights.ui.Look
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import tech.nishitrk.lights.logic.Bulb
import tech.nishitrk.lights.logic.LightColor
import tech.nishitrk.lights.logic.LightGroup
import tech.nishitrk.lights.logic.Schedule
import tech.nishitrk.lights.logic.Target
import tech.nishitrk.lights.ui.Ambient
import tech.nishitrk.lights.ui.AddBulbFlow
import tech.nishitrk.lights.ui.BuildScreen
import tech.nishitrk.lights.ui.BulbEditor
import tech.nishitrk.lights.ui.ConnectScreen
import tech.nishitrk.lights.ui.ControlPanel
import tech.nishitrk.lights.ui.GroupEditor
import tech.nishitrk.lights.ui.GroupsScreen
import tech.nishitrk.lights.ui.HomeScreen
import tech.nishitrk.lights.ui.LightsScreen
import tech.nishitrk.lights.ui.ScheduleEditor
import tech.nishitrk.lights.ui.SchedulesScreen
import tech.nishitrk.lights.ui.SettingsScreen
import tech.nishitrk.lights.ui.T
import tech.nishitrk.lights.ui.color
import tech.nishitrk.lights.ui.glass
import tech.nishitrk.lights.ui.tap

/** Sheets that can open over any tab. */
sealed class Sheet {
  data class Control(val target: Target) : Sheet()
  data class EditBulb(val bulb: Bulb) : Sheet()
  data class EditGroup(val group: LightGroup?) : Sheet()
  data class AddBulb(val space: String? = null) : Sheet()
  data object Schedules : Sheet()
  data class EditSchedule(val schedule: Schedule?) : Sheet()
  data object Connect : Sheet()
  data object Google : Sheet()
  data class AddGoogle(val space: String? = null) : Sheet()
}

class MainActivity : ComponentActivity() {
  private val store: Store by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    Api.init(this)
    Look.init(this)
    val sysDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    T.dark = when (Look.theme) { "light" -> false; "dark" -> true; else -> sysDark }
    T.accentHex = Look.hex
    bars(T.dark)
    // CI screenshots: --es demoHost http://10.0.2.2:8090 --es tab build
    intent.getStringExtra("demoHost")?.let { Api.demoHost = it }
    val prefs = getSharedPreferences("lights", MODE_PRIVATE)
    val shortcutScene = intent.getStringExtra("scene")
    val startTab = intent.getStringExtra("tab") ?: (if (shortcutScene != null) "scenes" else null) ?: prefs.getString("tab", "home") ?: "home"
    store.start()
    shortcutScene?.let { runScene(it) }
    setContent {
      val dark = when (Look.theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
      val accent = Look.hex
      SideEffect { if (T.dark != dark) { T.dark = dark; bars(dark) }; T.accentHex = accent }
      val scheme = if (dark) darkColorScheme(primary = T.on, onPrimary = T.onAccent, background = T.bg, surface = T.bg)
        else lightColorScheme(primary = T.on, onPrimary = T.onAccent, background = T.bg, surface = T.bg)
      MaterialTheme(colorScheme = scheme) {
        App(store, startTab) { prefs.edit { putString("tab", it) } }
      }
    }
  }

  /** A launcher shortcut (long-press the icon) or a recent scene: run it on all lights. */
  override fun onNewIntent(intent: android.content.Intent) {
    super.onNewIntent(intent)
    intent.getStringExtra("scene")?.let { runScene(it) }
  }

  private fun runScene(name: String) {
    store.send(Target("all", null, "All lights"), mapOf("state" to "ON", "effect" to name))
    android.widget.Toast.makeText(this, "$name is on", android.widget.Toast.LENGTH_SHORT).show()
  }

  /** Status and navigation bar icons: light on dark, dark on light. */
  private fun bars(dark: Boolean) {
    val t = android.graphics.Color.TRANSPARENT
    if (dark) enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(t), navigationBarStyle = SystemBarStyle.dark(t))
    else enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(t, t), navigationBarStyle = SystemBarStyle.light(t, t))
  }
}

private val TABS: List<Triple<String, String, ImageVector>> = listOf(
  Triple("home", "Home", Icons.Rounded.Home), Triple("lights", "Lights", Icons.Rounded.Lightbulb),
  Triple("scenes", "Scenes", Icons.Rounded.AutoAwesome), Triple("groups", "Groups", Icons.Rounded.Hub),
  Triple("settings", "Settings", Icons.Rounded.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(store: Store, startTab: String, onTab: (String) -> Unit) {
  var tab by remember { mutableStateOf(startTab) }
  var sheet by remember { mutableStateOf<Sheet?>(null) }
  val open: (Sheet) -> Unit = { sheet = it }
  LaunchedEffect(store.needsSetup) { if (store.needsSetup) sheet = Sheet.Connect }

  Box(Modifier.fillMaxSize()) {
    Ambient(store.bulbs.filter { it.state.isOn }.take(4).map { LightColor.of(it.state).color() }, Modifier.fillMaxSize())
    when (tab) {
      "home" -> HomeScreen(store, open)
      "lights" -> LightsScreen(store, open)
      "scenes" -> ScenesScreen(store, open)
      "groups" -> GroupsScreen(store, open)
      // the house plan opens from Settings (no tab of its own); back returns to Settings
      "build" -> {
        BuildScreen(store, open) { tab = "settings" }
        BackHandler { tab = "settings" }
      }
      else -> SettingsScreen(store, open) { tab = "build" }
    }
    TabBar(if (tab == "build") "settings" else tab, Modifier.align(Alignment.BottomCenter)) { tab = it; onTab(it) }
    AnimatedVisibility(store.error != null, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 4.dp),
      enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
      Text(store.error ?: "", color = T.red, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.glass(50.dp).tap { store.error = null }.padding(horizontal = 14.dp, vertical = 7.dp))
    }
  }

  sheet?.let { s ->
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = s !is Sheet.Control)
    ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = state, containerColor = T.sheet,
      shape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp), scrimColor = Color.Black.copy(alpha = if (T.dark) 0.38f else 0.22f)) {
      when (s) {
        is Sheet.Control -> ControlPanel(store, s.target, onEditBulb = { sheet = Sheet.EditBulb(it) },
          onEditGroup = { id -> sheet = Sheet.EditGroup(store.groups.firstOrNull { it.id == id }) })
        is Sheet.EditBulb -> BulbEditor(store, s.bulb) { sheet = null }
        is Sheet.EditGroup -> GroupEditor(store, s.group) { sheet = null }
        is Sheet.AddBulb -> AddBulbFlow(store, s.space, onGoogle = { sheet = Sheet.AddGoogle(s.space) }) { sheet = null }
        Sheet.Google -> GoogleLinkScreen(store)
        is Sheet.AddGoogle -> AddGoogleBulb(store, s.space, onLink = { sheet = Sheet.Google }) { sheet = null }
        Sheet.Schedules -> SchedulesScreen(store, onEdit = { sheet = Sheet.EditSchedule(it) })
        is Sheet.EditSchedule -> ScheduleEditor(store, s.schedule) { sheet = Sheet.Schedules }
        Sheet.Connect -> ConnectScreen(store) { sheet = null }
      }
    }
  }
}

/** The iOS 26 floating glass tab bar, with a bubble that springs to the selected tab. */
@Composable
fun TabBar(tab: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
  BoxWithConstraints(modifier.navigationBarsPadding().padding(bottom = 10.dp).widthIn(max = 470.dp).fillMaxWidth().padding(horizontal = 12.dp)
    .height(64.dp).glass(50.dp).padding(5.dp)) {
    val w = maxWidth / TABS.size
    val i = TABS.indexOfFirst { it.first == tab }.coerceAtLeast(0)
    val x by animateDpAsState(w * i, spring(dampingRatio = 0.7f, stiffness = 420f), label = "bubble")
    Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(RoundedCornerShape(50)).background(T.fill))
    Row(Modifier.fillMaxSize()) {
      TABS.forEach { (id, label, icon) ->
        val on = id == tab
        Column(Modifier.weight(1f).fillMaxHeight().tap { onSelect(id) }, horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
          Icon(icon, label, tint = if (on) T.on else T.text2, modifier = Modifier.size(25.dp))
          Text(label, color = if (on) T.on else T.text2, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
        }
      }
    }
  }
}
