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
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.time.TimeSource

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

private enum class MotionMode(val label: String, val description: String) {
    Simulator("Simulator", "Move the virtual cursor inside the app."),
    Software("Software", "Move the Windows cursor with SendInput. Timeline shows measured cursor motion."),
    Hardware("Hardware (MAKCU)", "Send one movement to the connected MAKCU after the test interval."),
}

private data class TimedMotionStep(val delta: MotionDelta, val delayMs: Int)

private fun planMotionSteps(
    mode: MotionMode,
    profile: MotionProfile,
    xVariation: Int,
    yVariation: Int,
    intervalVariationMs: Int,
): List<TimedMotionStep> {
    fun vary(base: Int, variation: Int, limits: IntRange): Int {
        val boundedBase = base.coerceIn(limits)
        return Random.nextInt(
            maxOf(limits.first, boundedBase - variation),
            minOf(limits.last, boundedBase + variation) + 1,
        )
    }

    val axisLimits = if (mode == MotionMode.Hardware) -10..10 else -50..50
    return buildList {
        var remainingMs = 1000
        while (remainingMs >= 10) {
            val intervalMs = vary(profile.intervalMs, intervalVariationMs, 10..500)
            if (intervalMs > remainingMs) break
            val delta = MotionDelta(
                vary(profile.x, xVariation, axisLimits),
                vary(profile.y, yVariation, axisLimits),
            )
            add(TimedMotionStep(delta, intervalMs))
            if (mode == MotionMode.Hardware) break
            remainingMs -= intervalMs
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
    var profiles by remember { mutableStateOf(store.load()) }
    var selected by remember { mutableIntStateOf(0) }
    val profile = profiles[selected]
    var armed by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(MotionMode.Simulator) }
    var status by remember { mutableStateOf("Simulator ready") }
    var hotkeyStatus by remember { mutableStateOf("Starting hotkeys…") }
    var serialTransport by remember { mutableStateOf<SerialMakcuTransport?>(null) }
    var port by remember { mutableStateOf("COM3") }
    var baud by remember { mutableStateOf("115200") }
    var serialBusy by remember { mutableStateOf(false) }
    var runJob by remember { mutableStateOf<Job?>(null) }
    val points = remember { mutableStateListOf(MotionPoint()) }
    val timelineSamples = remember { mutableStateListOf<TimelineSample>() }
    var showTimeline by remember { mutableStateOf(false) }
    var plannedPoints by remember { mutableStateOf(emptyList<MotionPoint>()) }
    var xVariation by remember { mutableIntStateOf(2) }
    var yVariation by remember { mutableIntStateOf(2) }
    var intervalVariationMs by remember { mutableIntStateOf(0) }
    var lastCommand by remember { mutableStateOf("—") }
    var connected by remember { mutableStateOf(false) }
    val hardwareMode = mode == MotionMode.Hardware
    val canArm = !serialBusy && (connected || !hardwareMode)

    fun resetTrajectory() {
        points.clear()
        points.add(MotionPoint())
        timelineSamples.clear()
        plannedPoints = emptyList()
        lastCommand = "—"
    }

    fun editProfile(new: MotionProfile) {
        profiles = profiles.toMutableList().also { it[selected] = new }
    }

    fun stop() {
        armed = false
        runJob?.cancel()
        status = "Stopped"
    }

    fun arm() {
        if (mode == MotionMode.Hardware && (serialBusy || serialTransport == null)) return
        if (runJob != null) return
        armed = true
        status = "${mode.label} armed"
    }

    val action: (HotkeyAction) -> Unit = { key ->
        when (key) {
            HotkeyAction.TOGGLE -> {
                if (armed) stop() else arm()
            }
            HotkeyAction.DOWN -> editProfile(profiles[selected].adjustedY(-1))
            HotkeyAction.UP -> editProfile(profiles[selected].adjustedY(1))
            HotkeyAction.NEXT -> {
                runJob?.cancel()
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

    fun runMotionTest() {
        if (!armed || !canArm || runJob != null) return
        val runMode = mode
        val frozenProfile = profiles[selected]
        val transport: MotionTransport = when (runMode) {
            MotionMode.Simulator -> SimulatorTransport()
            MotionMode.Software -> WindowsMotionTransport()
            MotionMode.Hardware -> serialTransport ?: return
        }
        val singleStep = runMode == MotionMode.Hardware
        val steps = planMotionSteps(runMode, frozenProfile, xVariation, yVariation, intervalVariationMs)
        runJob = scope.launch(start = CoroutineStart.LAZY) {
            resetTrajectory()
            plannedPoints = steps.runningFold(MotionPoint()) { position, step -> position.movedBy(step.delta) }
            status = "Test running"
            try {
                if (!singleStep) transport.connect()
                suspend fun executeSteps() {
                    if (runMode == MotionMode.Simulator) timelineSamples.add(TimelineSample(0, MotionPoint()))
                    val started = TimeSource.Monotonic.markNow()
                    for ((step, delayMs) in steps) {
                        delay(delayMs.toLong())
                        ensureActive()
                        transport.move(step)
                        val position = points.last().movedBy(step)
                        points.add(position)
                        if (runMode == MotionMode.Simulator) {
                            timelineSamples.add(TimelineSample(started.elapsedNow().inWholeMilliseconds, position))
                        }
                        lastCommand = when (runMode) {
                            MotionMode.Simulator -> "Virtual move (${step.x}, ${step.y}) after $delayMs ms"
                            MotionMode.Software -> "SendInput (${step.x}, ${step.y})"
                            MotionMode.Hardware -> MakcuProtocol.moveRequest(step).trim()
                        }
                    }
                }
                if (transport is WindowsMotionTransport) {
                    coroutineScope {
                        val origin = transport.cursorPosition()
                        timelineSamples.add(TimelineSample(0, MotionPoint()))
                        val started = TimeSource.Monotonic.markNow()
                        val sampler = launch {
                            while (isActive) {
                                delay(10)
                                val cursor = transport.cursorPosition()
                                val relative = MotionPoint(cursor.x - origin.x, cursor.y - origin.y)
                                timelineSamples.add(TimelineSample(started.elapsedNow().inWholeMilliseconds, relative))
                            }
                        }
                        try {
                            executeSteps()
                            // Keep sampling briefly after the final input event enters the Windows queue.
                            delay(50)
                        } finally {
                            sampler.cancel()
                        }
                    }
                } else {
                    executeSteps()
                }
                status = if (singleStep) "Single movement acknowledged" else "Test finished"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                armed = false
                status = e.message ?: "Movement failed"
            } finally {
                if (runMode != MotionMode.Hardware) transport.disconnect()
                runJob = null
            }
        }
        runJob?.start()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Mouse Control Lab", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    Text("v0.1.0", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { stop() }) { Text("Emergency stop") }
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.width(310.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Device", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            for (option in MotionMode.entries) {
                                val supported = option != MotionMode.Software || WindowsMotionTransport.isSupported
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(
                                        selected = mode == option,
                                        enabled = supported && !serialBusy && !connected,
                                        onClick = {
                                            if (mode != option) {
                                                stop()
                                                mode = option
                                                resetTrajectory()
                                                status = if (option == MotionMode.Hardware) "Connect to MAKCU to arm" else "${option.label} ready"
                                            }
                                        },
                                    )
                                    Text(if (supported) option.label else "Software (Windows only)")
                                }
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
                                    enabled = !serialBusy && runJob == null,
                                    onClick = {
                                        scope.launch {
                                            serialBusy = true
                                            try {
                                                if (connected) {
                                                    stop()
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
                            SettingSlider("X variation (±)", xVariation, 0..10) { xVariation = it }
                            SettingSlider("Y variation (±)", yVariation, 0..10) { yVariation = it }
                            SettingSlider("Interval variation (± ms)", intervalVariationMs, 0..100) {
                                intervalVariationMs = it
                            }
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
                                Text(mode.label, style = MaterialTheme.typography.titleLarge)
                                Text(mode.description, style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = armed, enabled = armed || canArm && runJob == null, onCheckedChange = {
                                if (it) arm() else stop()
                            })
                        }
                        if (!hardwareMode) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!showTimeline, { showTimeline = false }, label = { Text("Path") })
                                FilterChip(showTimeline, { showTimeline = true }, label = { Text("Timeline") })
                            }
                        }
                        val chartModifier = Modifier.weight(1f).fillMaxWidth()
                        if (!hardwareMode && showTimeline) {
                            MotionTimeline(timelineSamples.toList(), sampledCursor = mode == MotionMode.Software, chartModifier)
                        } else {
                            Trajectory(points.toList(), plannedPoints, chartModifier)
                            if (plannedPoints.isNotEmpty()) {
                                Text("Light line: planned path · Dark line: completed steps", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        val last = points.lastOrNull() ?: MotionPoint()
                        val positionLabel = if (mode == MotionMode.Software) "Commanded" else "Position"
                        Text("$positionLabel X: ${last.x}     Y: ${last.y}     Steps: ${(points.size - 1).coerceAtLeast(0)}", style = MaterialTheme.typography.titleMedium)
                        Text("Last command: $lastCommand", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = armed && canArm && runJob == null, onClick = { runMotionTest() }) {
                                Text(if (hardwareMode) "Send one test movement" else "Run 1-second test")
                            }
                            OutlinedButton(onClick = {
                                stop()
                                resetTrajectory()
                            }) { Text("Reset") }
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
private fun Trajectory(points: List<MotionPoint>, plannedPoints: List<MotionPoint>, modifier: Modifier) {
    Canvas(modifier.background(Color(0xFFF4F7F9), RoundedCornerShape(8.dp)).border(1.dp, Color(0xFFDCE4E9), RoundedCornerShape(8.dp))) {
        val origin = MotionPoint()
        val minX = plannedPoints.minOfOrNull { it.x } ?: 0L
        val maxX = plannedPoints.maxOfOrNull { it.x } ?: 0L
        val minY = plannedPoints.minOfOrNull { it.y } ?: 0L
        val maxY = plannedPoints.maxOfOrNull { it.y } ?: 0L
        val padding = 16.dp.toPx()
        val scale = minOf(
            (size.width - 2 * padding).coerceAtLeast(0f) / (maxX - minX).coerceAtLeast(1L).toFloat(),
            (size.height - 2 * padding).coerceAtLeast(0f) / (maxY - minY).coerceAtLeast(1L).toFloat(),
        )
        val centerX = (minX + maxX) / 2f
        val centerY = (minY + maxY) / 2f
        fun project(point: MotionPoint) = Offset(
            center.x + (point.x - centerX) * scale,
            center.y + (point.y - centerY) * scale,
        )
        val start = project(origin)
        for (i in 1..9) {
            val x = size.width * i / 10f
            val y = size.height * i / 10f
            drawLine(Color(0xFFE2E9ED), Offset(x,0f), Offset(x,size.height))
            drawLine(Color(0xFFE2E9ED), Offset(0f,y), Offset(size.width,y))
        }
        drawLine(Color(0xFFA8B5C0), Offset(start.x, 0f), Offset(start.x, size.height))
        drawLine(Color(0xFFA8B5C0), Offset(0f, start.y), Offset(size.width, start.y))
        plannedPoints.zipWithNext().forEach { (a, b) ->
            drawLine(Color(0xFF93A8BA), project(a), project(b), strokeWidth = 2.dp.toPx())
        }
        plannedPoints.lastOrNull()?.let { drawCircle(Color(0xFF93A8BA), radius = 4.dp.toPx(), center = project(it)) }
        points.zipWithNext().forEach { (a,b) -> drawLine(Color(0xFF246B60), project(a), project(b), strokeWidth = 2.dp.toPx()) }
        drawCircle(Color(0xFF93A8BA), radius = 4.dp.toPx(), center = start)
        points.lastOrNull()?.let { drawCircle(Color(0xFF246B60), radius = 6.dp.toPx(), center = project(it)) }
    }
}
