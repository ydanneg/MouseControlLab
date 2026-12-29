package lab.mousecontrol

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.*
import java.nio.file.Path
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.roundToInt

fun main() = application {
    Window(
        title = "Mouse Control Lab",
        state = rememberWindowState(width = 1080.dp, height = 750.dp),
        onCloseRequest = ::exitApplication
    ) {
        MaterialTheme(
            colorScheme = lightColorScheme(
                primary = Color(0xFF246B60),
                secondary = Color(0xFF465F79),
                surface = Color(0xFFF9FAFB),
                background = Color(0xFFF3F5F7),
            )
        ) {
            LabScreen()
        }
    }
}

@Composable
private fun LabScreen() {
    val scope = rememberCoroutineScope()
    val store = remember {
        val root = System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")
        ProfileStore(Path.of(root, "MouseControlLab", "profiles.json"))
    }
    val simulator = remember { SimulatorTransport() }
    var profiles by remember { mutableStateOf(store.load()) }
    var selected by remember { mutableIntStateOf(0) }
    val profile = profiles[selected]
    var armed by remember { mutableStateOf(false) }
    var hardwareMode by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Simulator ready") }
    var hotkeyStatus by remember { mutableStateOf("Starting hotkeys…") }
    var serialTransport by remember { mutableStateOf<SerialMakcuTransport?>(null) }
    var port by remember { mutableStateOf("COM3") }
    var baud by remember { mutableStateOf("115200") }
    var serialBusy by remember { mutableStateOf(false) }
    var runJob by remember { mutableStateOf<Job?>(null) }
    val points = remember { mutableStateListOf(MotionPoint()) }
    var lastCommand by remember { mutableStateOf("—") }
    var connected by remember { mutableStateOf(false) }

    fun editProfile(new: MotionProfile) {
        profiles = profiles.toMutableList().also { it[selected] = new }
    }

    fun stop() {
        armed = false
        runJob?.cancel()
        runJob = null
        status = "Stopped"
    }

    val action: (HotkeyAction) -> Unit = { key ->
        when (key) {
            HotkeyAction.TOGGLE -> {
                if (hardwareMode) {
                    status = "Hardware mode: use the explicit test button."
                } else if (armed) stop()
                else { armed = true; status = "Simulator armed" }
            }
            HotkeyAction.DOWN -> editProfile(profiles[selected].adjustedY(-1))
            HotkeyAction.UP -> editProfile(profiles[selected].adjustedY(1))
            HotkeyAction.NEXT -> {
                runJob?.cancel()
                runJob = null
                selected = (selected + 1) % profiles.size
                status = "Profile: ${profiles[selected].name}"
            }
            HotkeyAction.STOP -> stop()
        }
    }
    val latestAction by rememberUpdatedState(action)

    DisposableEffect(Unit) {
        val hotkeys = GlobalHotkeys(
            onAction = { key -> SwingUtilities.invokeLater { latestAction(key) } },
            onStatus = { text -> SwingUtilities.invokeLater { hotkeyStatus = text } }
        )
        hotkeys.start()
        onDispose { hotkeys.close() }
    }

    LaunchedEffect(Unit) {
        simulator.connect()
    }

    // Only the in-app simulator is used for automatic finite test runs.
    fun runPreview() {
        if (!armed || hardwareMode || runJob?.isActive == true) return
        val frozenProfile = profiles[selected]
        runJob = scope.launch {
            simulator.disconnect()
            simulator.connect()
            points.clear()
            points.add(MotionPoint())
            status = "Test running"
            try {
                repeat(TestRun.stepCount(frozenProfile.intervalMs)) {
                    delay(frozenProfile.intervalMs.toLong())
                    simulator.move(frozenProfile.step())
                    points.add(simulator.position)
                    lastCommand = MakcuProtocol.moveRequest(frozenProfile.step()).trim()
                }
                status = "Test finished"
            } finally {
                runJob = null
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Mouse Control Lab", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    Text("SIMULATOR-FIRST · v0.1.0", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { stop() }) { Text("Emergency stop") }
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.width(310.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Device", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = !hardwareMode, enabled = !serialBusy && !connected,
                                    onClick = { hardwareMode = false; stop(); status = "Simulator ready" }
                                )
                                Text("Simulator")
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = hardwareMode, enabled = !serialBusy && !connected,
                                    onClick = { stop(); hardwareMode = true; status = "Hardware requires explicit connection" }
                                )
                                Text("MAKCU USB · experimental")
                            }
                            if (hardwareMode) {
                                OutlinedTextField(port, { port = it }, label = { Text("COM port") }, singleLine = true, enabled = !connected && !serialBusy)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(baud == "115200", { baud = "115200" }, label = { Text("115200") }, enabled = !connected && !serialBusy)
                                    FilterChip(baud == "4000000", { baud = "4000000" }, label = { Text("4 Mbaud") }, enabled = !connected && !serialBusy)
                                }
                                OutlinedButton(
                                    enabled = !serialBusy && !connected,
                                    onClick = {
                                        scope.launch {
                                            serialBusy = true
                                            try {
                                                val ports = withContext(Dispatchers.IO) { SerialMakcuTransport.availablePorts() }
                                                status = if (ports.isEmpty()) "No serial ports detected" else "Ports: ${ports.joinToString()}"
                                            } catch (e: Exception) { status = e.message ?: "Port enumeration failed" }
                                            finally { serialBusy = false }
                                        }
                                    }
                                ) { Text("List ports") }
                                Button(
                                    enabled = !serialBusy,
                                    onClick = {
                                        scope.launch {
                                            serialBusy = true
                                            try {
                                                if (connected) {
                                                    serialTransport?.disconnect()
                                                    serialTransport = null
                                                    connected = false
                                                    status = "Disconnected"
                                                } else {
                                                    val transport = SerialMakcuTransport(port.trim(), baud.toInt())
                                                    status = transport.connect()
                                                    serialTransport = transport
                                                    connected = true
                                                }
                                            } catch (e: Exception) { status = e.message ?: "Connection failed" }
                                            finally { serialBusy = false }
                                        }
                                    }
                                ) { Text(if (connected) "Disconnect" else "Connect & probe") }
                            }
                        }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Motion profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            profiles.forEachIndexed { index, p ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(index == selected, onClick = {
                                        runJob?.cancel()
                                        selected = index
                                    })
                                    Text(p.name)
                                }
                            }
                            SettingSlider("Horizontal X", profile.x, -50..50) { editProfile(profile.copy(x = it)) }
                            SettingSlider("Vertical Y", profile.y, -50..50) { editProfile(profile.copy(y = it)) }
                            SettingSlider("Interval (ms)", profile.intervalMs, 10..500) { editProfile(profile.copy(intervalMs = it)) }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    try {
                                        val snapshot = profiles.toList()
                                        withContext(Dispatchers.IO) { store.save(snapshot) }
                                        status = "Profiles saved"
                                    } catch (e: Exception) { status = e.message ?: "Save failed" }
                                }
                            }) { Text("Save profiles") }
                        }
                    }
                }
                Card(Modifier.weight(1f).fillMaxHeight(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text(if (hardwareMode) "Hardware bench" else "Motion preview", style = MaterialTheme.typography.titleLarge)
                                Text(if (hardwareMode) "One explicit movement per click." else "Virtual cursor moves; the system cursor stays unchanged.", style = MaterialTheme.typography.bodySmall)
                            }
                            if (!hardwareMode) Switch(checked = armed, onCheckedChange = {
                                if (it) { armed = true; status = "Simulator armed" } else stop()
                            })
                        }
                        Trajectory(points.toList(), Modifier.weight(1f).fillMaxWidth())
                        val last = points.lastOrNull() ?: MotionPoint()
                        Text("X: ${last.x}     Y: ${last.y}     Steps: ${(points.size - 1).coerceAtLeast(0)}", style = MaterialTheme.typography.titleMedium)
                        Text("Last command: $lastCommand", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!hardwareMode) {
                                Button(enabled = armed && runJob?.isActive != true, onClick = { runPreview() }) { Text("Run 1-second test") }
                                OutlinedButton(onClick = {
                                    stop()
                                    scope.launch {
                                        simulator.disconnect()
                                        simulator.connect()
                                        points.clear(); points.add(MotionPoint())
                                        lastCommand = "—"
                                    }
                                }) { Text("Reset") }
                            } else {
                                Button(enabled = connected && !serialBusy, onClick = {
                                    scope.launch {
                                        serialBusy = true
                                        try {
                                            // Explicit hardware bench action: no repeat or mouse trigger.
                                            val delta = MotionDelta(profile.x.coerceIn(-10,10), profile.y.coerceIn(-10,10))
                                            checkNotNull(serialTransport).move(delta)
                                            lastCommand = MakcuProtocol.moveRequest(delta).trim()
                                            status = "Single movement acknowledged"
                                        } catch (e: Exception) { status = e.message ?: "Movement failed" }
                                        finally { serialBusy = false }
                                    }
                                }) { Text("Send one test movement") }
                            }
                        }
                        HorizontalDivider()
                        Text("Ctrl+Alt+F8 toggle · F9/F10 adjust Y · F11 next · F12 stop", style = MaterialTheme.typography.bodySmall)
                        Text(hotkeyStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}


@Composable
private fun SettingSlider(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Text(value.toString(), fontWeight = FontWeight.SemiBold)
    }
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.roundToInt().coerceIn(range)) },
        valueRange = range.first.toFloat()..range.last.toFloat()
    )
}

@Composable
private fun Trajectory(points: List<MotionPoint>, modifier: Modifier) {
    Canvas(modifier.background(Color(0xFFF4F7F9), RoundedCornerShape(8.dp)).border(1.dp, Color(0xFFDCE4E9), RoundedCornerShape(8.dp))) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxX = points.maxOfOrNull { abs(it.x) }?.coerceAtLeast(10) ?: 10
        val maxY = points.maxOfOrNull { abs(it.y) }?.coerceAtLeast(10) ?: 10
        val scale = minOf(size.width * 0.43f / maxX.toFloat(), size.height * 0.43f / maxY.toFloat())
        for (i in 1..9) {
            val x = size.width * i / 10f
            val y = size.height * i / 10f
            drawLine(Color(0xFFE2E9ED), Offset(x,0f), Offset(x,size.height))
            drawLine(Color(0xFFE2E9ED), Offset(0f,y), Offset(size.width,y))
        }
        drawLine(Color(0xFFA8B5C0), Offset(center.x,0f), Offset(center.x,size.height))
        drawLine(Color(0xFFA8B5C0), Offset(0f,center.y), Offset(size.width,center.y))
        fun project(p: MotionPoint) = Offset(center.x + p.x.toFloat() * scale, center.y + p.y.toFloat() * scale)
        points.zipWithNext().forEach { (a,b) -> drawLine(Color(0xFF246B60), project(a), project(b), strokeWidth = 2.dp.toPx()) }
        drawCircle(Color(0xFF93A8BA), radius = 4.dp.toPx(), center = center)
        points.lastOrNull()?.let { drawCircle(Color(0xFF246B60), radius = 6.dp.toPx(), center = project(it)) }
    }
}
