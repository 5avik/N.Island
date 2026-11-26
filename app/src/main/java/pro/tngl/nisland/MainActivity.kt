package pro.tngl.nisland

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import pro.tngl.nisland.domain.*
import pro.tngl.nisland.events.*
import pro.tngl.nisland.overlay.IslandOverlayService
import pro.tngl.nisland.settings.*
import pro.tngl.nisland.ui.*

class MainActivity : ComponentActivity() {
    private val model: GlyphViewModel by viewModels()
    private var overlayAllowed by mutableStateOf(false)
    private var listenerAllowed by mutableStateOf(false)
    private var bluetoothAllowed by mutableStateOf(false)
    private var noticeAllowed by mutableStateOf(false)
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    private fun refresh() {
        overlayAllowed = PermissionManager.overlay(this)
        listenerAllowed = PermissionManager.listener(this)
        bluetoothAllowed = granted(Manifest.permission.BLUETOOTH_CONNECT)
        noticeAllowed = Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (IslandOverlayStatus.running.value) startService(Intent(this, IslandOverlayService::class.java))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by model.settings.collectAsState()
            val running by IslandOverlayStatus.running.collectAsState()
            var failure by remember { mutableStateOf<String?>(null) }
            val permissions = listOf(
                PermissionRow("Display over apps", "Draws the island above other apps.", overlayAllowed) { PermissionManager.openOverlay(this) },
                PermissionRow("Notification access", "Reads local notification events and active media sessions.", listenerAllowed) { PermissionManager.openListener(this) },
                PermissionRow("Nearby devices", "Reports Bluetooth audio profile connections.", bluetoothAllowed) { ask.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                PermissionRow("Service notification", "Shows the service status and a Turn off action.", noticeAllowed) {
                    if (Build.VERSION.SDK_INT >= 33 && !noticeAllowed) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            )
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = settings.light
                    isAppearanceLightNavigationBars = settings.light
                }
            }
            val accent = IslandThemeEngine.accent(settings)
            val background = if (settings.light) Color(0xFFF5F5F5) else Color.Black
            val text = if (settings.light) Color.Black else IslandThemeEngine.ink
            val surface = if (settings.light) Color(0xFFE6E6E6) else Color(0xFF141414)
            val primary = if (settings.light && settings.accent != 0 && settings.theme != 3) Color.Black else accent
            val scheme = if (settings.light) lightColorScheme(primary = primary, background = background, surface = surface,
                onBackground = text, onSurface = text, onPrimary = if (primary == Color.Black) Color.White else Color.Black)
            else darkColorScheme(primary = primary, background = background, surface = surface,
                onBackground = text, onSurface = text, onPrimary = Color.Black)
            MaterialTheme(colorScheme = scheme, shapes = Shapes(
                small = RoundedCornerShape(4.dp), medium = RoundedCornerShape(8.dp), large = RoundedCornerShape(12.dp)
            )) {
                val updateEnabled: (Boolean) -> Unit = { enabled ->
                    if (enabled && !overlayAllowed) PermissionManager.openOverlay(this)
                    else {
                        failure = null
                        model.enabled(enabled) {
                            if (enabled) runCatching {
                                ContextCompat.startForegroundService(this, Intent(this, IslandOverlayService::class.java))
                            }.onFailure {
                                model.flag("enabled", false)
                                failure = "Android could not start the island. Check overlay access and try again."
                            }
                            else stopService(Intent(this, IslandOverlayService::class.java))
                        }
                    }
                }
                Box(Modifier.fillMaxSize().background(background).safeDrawingPadding().imePadding()) {
                    if (settings.onboarded) Dashboard(settings, model, running, permissions, failure, updateEnabled) {
                        PermissionManager.openBattery(this@MainActivity)
                    } else Setup(settings, model, permissions) { PermissionManager.openBattery(this@MainActivity) }
                }
            }
        }
    }
}

class GlyphViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = SettingsRepository(application)
    val settings = repository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, IslandSettings())
    fun flag(key: String, value: Boolean) { viewModelScope.launch { repository.flag(key, value) } }
    fun number(key: String, value: Int) { viewModelScope.launch { repository.number(key, value) } }
    fun filter(key: String, value: String) { viewModelScope.launch { repository.text(key, value) } }
    fun enabled(value: Boolean, execute: () -> Unit) {
        viewModelScope.launch { repository.flag("enabled", value); execute() }
    }
}

private data class PermissionRow(val title: String, val detail: String, val granted: Boolean, val open: () -> Unit)

@Composable
private fun Dashboard(settings: IslandSettings, model: GlyphViewModel, running: Boolean,
    permissions: List<PermissionRow>, failure: String?, enabled: (Boolean) -> Unit, battery: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("HOME", "EVENTS", "APPEARANCE", "SETTINGS")
    val scrolls = List(4) { rememberScrollState() }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scrolls[tab]).padding(horizontal = 22.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            DotText(if (tab == 0) "N.Island" else tabs[tab], MaterialTheme.colorScheme.onBackground, 30.dp)
            HorizontalDivider(color = MaterialTheme.colorScheme.onBackground.copy(alpha = .18f))
            when (tab) {
                0 -> {
                    Toggle("Island service", if (running) "●  ACTIVE" else "○  STANDBY", running, enabled)
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    PhonePreview(settings)
                    OutlinedButton(onClick = { tab = 2 }, modifier = Modifier.fillMaxWidth()) { Label("CALIBRATE ISLAND") }
                    OutlinedButton(onClick = { tab = 1 }, modifier = Modifier.fillMaxWidth()) { Label("EVENTS & TIMER") }
                }
                1 -> {
                    TimerControls()
                    Heading("EVENT SOURCES")
                    EventKind.entries.forEach { kind ->
                        if (kind == EventKind.VOLUME) {
                            Text("Volume · Android provides no public global volume change callback to regular apps.", style = MaterialTheme.typography.bodySmall)
                        } else Toggle(IslandEventManager.eventLabel(kind), when (kind) {
                            EventKind.MEDIA -> "Active media sessions"
                            EventKind.CALL, EventKind.NAVIGATION, EventKind.DOWNLOAD, EventKind.SYSTEM -> "Compatible notifications"
                            else -> null
                        }, kind !in settings.disabled) { model.flag("disabled_" + kind.name, !it) }
                    }
                    Heading("NOTIFICATION FILTERS")
                    Filter("Allowlist", "Empty allows all apps", settings.allow) { model.filter("allow", it) }
                    Filter("Blocklist", "Overrides the allowlist", settings.block) { model.filter("block", it) }
                    SliderSetting("Display time (seconds)", settings.duration, 2..20) { model.number("duration", it) }
                    Toggle("Hide notification text", "Keeps message content off the island", settings.privateText) { model.flag("privacy", it) }
                }
                2 -> {
                    PhonePreview(settings)
                    Heading("THEME")
                    Choices(glyphThemes, settings.theme) { model.number("theme", it) }
                    Choices(listOf("Red", "White", "Gray"), settings.accent) { model.number("accent", it) }
                    Heading("CALIBRATION")
                    Calibration(settings, model)
                    Heading("MOTION & FEEDBACK")
                    SliderSetting("Animation speed (%)", settings.speed, 50..160) { model.number("speed", it) }
                    SliderSetting("Haptic intensity (%)", settings.haptics, 0..100) { model.number("haptics", it) }
                    Choices(listOf("Wave", "Dense", "Pulse"), settings.equalizer) { model.number("equalizer", it) }
                    Choices(listOf("Segments", "Wide", "Dots"), settings.indicator) { model.number("indicator", it) }
                }
                3 -> {
                    Toggle("Light settings", null, settings.light) { model.flag("light", it) }
                    permissions.forEach { Access(it) }
                    OutlinedButton(battery) { Label("BACKGROUND SETTINGS") }
                    Text("Start N.Island from HOME after a reboot or if Android stops the service.")
                    Text("Some secure screens hide overlays. Call, progress and navigation details depend on the original notification. Third-party timers are shown as ordinary notifications when available.")
                    Text("N.Island runs locally and is independently developed.")
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.onBackground.copy(alpha = .18f))
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            val icons = listOf("▪", "⁙", "▦", "⊞")
            tabs.forEachIndexed { index, name ->
                Column(Modifier.weight(1f).clickable { tab = index }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    val tint = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                    Text(icons[index], color = tint, fontSize = 20.sp, fontFamily = FontFamily.Monospace)
                    Label(name, tint, 9)
                }
            }
        }
    }
}

@Composable
private fun Setup(settings: IslandSettings, model: GlyphViewModel, permissions: List<PermissionRow>, battery: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val titles = listOf("WELCOME", "OVERLAY", "NOTIFICATIONS", "BACKGROUND", "CAMERA", "EVENTS", "READY")
    Column(Modifier.fillMaxSize().padding(22.dp)) {
        Label("SETUP   ${step + 1} / 7")
        Spacer(Modifier.height(14.dp))
        DotText(titles[step], MaterialTheme.colorScheme.onBackground, 32.dp)
        Spacer(Modifier.height(18.dp))
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                0 -> { Text("N.Island brings music, timers and device events to the area around your front camera."); PhonePreview(settings) }
                1 -> Access(permissions[0])
                2 -> Access(permissions[1])
                3 -> {
                    Text("Android can stop background services. You can review battery settings if the island disappears.")
                    Access(permissions[3])
                    OutlinedButton(battery) { Label("BACKGROUND SETTINGS") }
                }
                4 -> { PhonePreview(settings); Calibration(settings, model) }
                5 -> {
                    Access(permissions[2])
                    EventKind.entries.filter { it != EventKind.VOLUME }.forEach { kind ->
                        Toggle(IslandEventManager.eventLabel(kind), null, kind !in settings.disabled) {
                            model.flag("disabled_" + kind.name, !it)
                        }
                    }
                }
                6 -> {
                    Segments(1f, MaterialTheme.colorScheme.primary, 2,
                        if (android.animation.ValueAnimator.areAnimatorsEnabled()) "setup" else null)
                    Text("Open HOME to enable the island.")
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { step-- }, enabled = step > 0) { Label("BACK") }
            Button(onClick = { if (step == 6) model.flag("onboarded", true) else step++ }) {
                Text(if (step == 6) "DONE" else "CONTINUE", fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun PhonePreview(settings: IslandSettings) {
    var mode by rememberSaveable { mutableStateOf(IslandMode.Compact) }
    val demo = remember(mode) {
        if (mode == IslandMode.Alert) IslandEvent("preview-alert", EventKind.BATTERY, "12%", "Low battery",
            alert = true, position = 12, duration = 100)
        else IslandEvent("preview-media", EventKind.MEDIA, "Night Signals", "Glyph FM", playing = true,
            position = 72000, duration = 192000, actions = listOf(IslandAction("Prev") {}, IslandAction("Pause") {}, IslandAction("Next") {}))
    }
    val other = remember { IslandEvent("preview-timer", EventKind.TIMER, "Countdown", position = 84000, duration = 90000) }
    val hasEvent = mode != IslandMode.Hidden && mode != IslandMode.Idle
    val shape = RoundedCornerShape(24.dp)
    Label("PREVIEW")
    Box(Modifier.fillMaxWidth().height(220.dp).border(1.dp, Color(0xFF575757), shape)
        .background(Color(0xFF141414), shape).padding(12.dp), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.offset(x = (settings.x / 3).dp, y = (settings.y / 2).dp)
            .width(when (mode) {
                IslandMode.Idle -> settings.width.dp
                IslandMode.Expanded -> 320.dp
                IslandMode.Split -> 270.dp
                else -> maxOf(settings.width, 202).dp
            })) {
            IslandSurface(IslandFrame(IslandState(mode, demo.id), demo.takeIf { hasEvent },
                other.takeIf { mode == IslandMode.Split }), settings,
                onExpand = { mode = if (mode == IslandMode.Expanded) IslandMode.Compact else IslandMode.Expanded },
                onCollapse = { mode = IslandMode.Compact },
                onCycle = { mode = IslandMode.entries[Math.floorMod(mode.ordinal + it, IslandMode.entries.size)] })
        }
        Box(Modifier.align(Alignment.BottomCenter).width(60.dp).height(2.dp).background(Color(0xFF6B6B6B)))
    }
    Choices(IslandMode.entries.map { it.name }, mode.ordinal) { mode = IslandMode.entries[it] }
}

@Composable
private fun Calibration(s: IslandSettings, model: GlyphViewModel) {
    Toggle("Automatic camera position", "Uses the display cutout when Android reports one", s.automatic) {
        model.flag("automatic", it)
    }
    listOf(
        Triple("x", "Horizontal offset", s.x to -100..100), Triple("y", "Vertical offset", s.y to 0..100),
        Triple("width", "Width (dp)", s.width to 56..320), Triple("height", "Height (dp)", s.height to 28..74),
        Triple("radius", "Corner radius (dp)", s.radius to 0..38), Triple("padding", "Padding (dp)", s.padding to 4..24),
        Triple("scale", "Content scale (%)", s.scale to 75..150)
    ).forEach { (key, label, value) -> SliderSetting(label, value.first, value.second) { model.number(key, it) } }
}

@Composable
private fun TimerControls() {
    var seconds by rememberSaveable { mutableStateOf("300") }
    val timer by TimerEventProvider.timer.collectAsState()
    val watch by TimerEventProvider.watch.collectAsState()
    val running = timer?.deadline != null || watch.startedAt != null
    val now by produceState(SystemClock.elapsedRealtime(), running) {
        value = SystemClock.elapsedRealtime()
        while (running) { delay(250); value = SystemClock.elapsedRealtime() }
    }
    Heading("TIMER")
    val countdown = timer
    if (countdown == null) {
        OutlinedTextField(seconds, { seconds = it.filter(Char::isDigit).take(5) }, label = { Text("Seconds") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
        Button(onClick = { seconds.toIntOrNull()?.let(TimerEventProvider::start) },
            enabled = (seconds.toIntOrNull() ?: 0) in 1..86400) { Text("Start timer") }
    } else {
        val remaining = countdown.deadline?.let { (it - now).coerceIn(0L, countdown.total) } ?: countdown.remaining
        DotText(clockText(remaining, true), MaterialTheme.colorScheme.onBackground, 34.dp)
        Segments(remaining.toFloat() / countdown.total, MaterialTheme.colorScheme.primary, 0)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(TimerEventProvider::toggle) { Text(if (countdown.deadline == null) "Resume" else "Pause") }
            OutlinedButton(TimerEventProvider::stop) { Text("Stop") }
        }
    }
    Heading("STOPWATCH")
    DotText(clockText(watch.elapsed + (watch.startedAt?.let { (now - it).coerceAtLeast(0) } ?: 0)),
        MaterialTheme.colorScheme.onBackground, 30.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(TimerEventProvider::toggleWatch) { Text(if (watch.startedAt != null) "Pause" else "Start") }
        OutlinedButton(TimerEventProvider::resetWatch) { Text("Reset") }
    }
}

@Composable
private fun Filter(title: String, hint: String, value: String, save: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf(value) }
    OutlinedTextField(input, { input = it }, modifier = Modifier.fillMaxWidth(), label = { Text(title) },
        supportingText = { Text("$hint. Enter package names separated by commas.") })
    OutlinedButton(onClick = { save(input) }, enabled = input != value) { Text("Save $title") }
}

@Composable
private fun Heading(value: String) {
    Spacer(Modifier.height(4.dp))
    Label(value, MaterialTheme.colorScheme.primary)
    HorizontalDivider()
}

@Composable
private fun Label(value: String, color: Color = LocalContentColor.current, size: Int = 12) =
    Text(value, color = color, fontFamily = FontFamily.Monospace, fontSize = size.sp, letterSpacing = .65.sp)

@Composable
private fun Toggle(title: String, detail: String?, checked: Boolean, update: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(6.dp))
        .padding(horizontal = 12.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(title, MaterialTheme.colorScheme.onSurface, 14)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface) }
        }
        Switch(checked, update)
    }
}

@Composable
private fun Access(permission: PermissionRow) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label(permission.title, MaterialTheme.colorScheme.onBackground, 15)
        Text(permission.detail)
        OutlinedButton(onClick = permission.open, enabled = !permission.granted) {
            Label(if (permission.granted) "GRANTED" else "OPEN SETTINGS")
        }
    }
}

@Composable
private fun Choices(options: List<String>, selected: Int, update: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { index, value ->
            FilterChip(selected == index, { update(index) }, { Label(value, size = 11) })
        }
    }
}

@Composable
private fun SliderSetting(label: String, position: Int, range: IntRange, update: (Int) -> Unit) {
    var pending by remember(position) { mutableFloatStateOf(position.toFloat()) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Label(label)
            Label(pending.toInt().toString(), MaterialTheme.colorScheme.primary)
        }
        Slider(pending, { pending = it }, valueRange = range.first.toFloat()..range.last.toFloat(),
            onValueChangeFinished = { update(pending.toInt()) })
    }
}
