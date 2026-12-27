package io.github.octy1003.timekeeper

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** The icons a timekeeper can have. The key is what gets saved, so keys must never change. */
internal val DriftIcons: List<Pair<String, ImageVector>> = listOf(
    "phone" to Icons.Filled.Smartphone,
    "watch" to Icons.Filled.Watch,
    "clock" to Icons.Filled.AccessTime,
    "schedule" to Icons.Filled.Schedule,
    "alarm" to Icons.Filled.Alarm,
    "timer" to Icons.Filled.Timer,
    "computer" to Icons.Filled.Computer,
    "tv" to Icons.Filled.Tv,
    "router" to Icons.Filled.Router,
    "car" to Icons.Filled.DirectionsCar,
    "home" to Icons.Filled.Home,
    "chip" to Icons.Filled.Memory,
)

private fun iconFor(key: String): ImageVector = DriftIcons.firstOrNull { it.first == key }?.second ?: Icons.Filled.Watch

// sizes step by the golden ratio, like the rest of the app
private val NameSize = 22.sp
private val SmallSize = (22f * 0.618f).sp

/** A plus in a circle, in the style of the button under the timezones. */
@Composable
private fun AddCircleButton(description: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.primary,
            ),
        ) { Icon(Icons.Filled.Add, contentDescription = description) }
    }
}

/** What the screens need to move timekeepers in and out of files. */
private class DriftFiles(
    val exportAll: () -> Unit,
    val exportOne: (DriftDevice) -> Unit,
    val importFile: () -> Unit,
)

private fun safeFileName(name: String): String {
    val clean = name.filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' }.trim().replace(' ', '-')
    return clean.ifEmpty { "timekeeper" }
}

/** The Drift tab: the list of timekeepers, and a page for each one. */
@Composable
fun DriftScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // the open page lives in the store, which remembers it across app starts
    val device = DriftStore.devices.firstOrNull { it.id == DriftStore.openId }
    BackHandler(enabled = device != null) { DriftStore.open(-1L) }

    // files: the system's own file picker, so the app needs no storage permission
    var pendingExport by remember { mutableStateOf("") }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = pendingExport
        pendingExport = ""
        val ok = try {
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(text) } != null
        } catch (e: Exception) {
            false
        }
        Toast.makeText(context, if (ok) "Saved." else "Could not save the file.", Toast.LENGTH_LONG).show()
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val message = try {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            if (text.length > 20_000_000) throw IllegalArgumentException("too big")
            val r = DriftStore.importText(text)
            "Added ${r.devices} timekeepers with ${r.readings} measurements."
        } catch (e: Exception) {
            "That is not a Timekeeper drift file."
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
    val files = remember {
        DriftFiles(
            exportAll = {
                pendingExport = DriftStore.exportText(null)
                saver.launch("timekeeper-drift-${LocalDate.now()}.json")
            },
            exportOne = { d ->
                pendingExport = DriftStore.exportText(setOf(d.id))
                saver.launch("${safeFileName(d.name)}-${LocalDate.now()}.json")
            },
            importFile = { opener.launch(arrayOf("*/*")) },
        )
    }
    if (device == null) {
        DriftList(modifier, files, onOpen = { DriftStore.open(it) })
    } else {
        DeviceScreen(modifier, device, files)
    }
}

private fun summaryText(sorted: List<DriftEntry>): String {
    if (sorted.isEmpty()) return "No measurements yet"
    return "${driftRateText(DriftMath.latestFit(sorted))} • ${driftAgoText(sorted[sorted.size - 1].atMs)}"
}

@Composable
private fun DriftList(modifier: Modifier, files: DriftFiles, onOpen: (Long) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp),
    ) {
        Text(
            "Drift",
            fontSize = 40.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(24.dp))
        for (d in DriftStore.devices) {
            val sorted = DriftStore.entriesOf(d.id)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onOpen(d.id) }
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(iconFor(d.icon), contentDescription = null, modifier = Modifier.size(36.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        d.name, fontSize = NameSize, fontFamily = CalMono, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(summaryText(sorted), fontSize = SmallSize, fontFamily = CalMono, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = mutedColor())
            }
        }
        Spacer(Modifier.height(16.dp))
        // new timekeepers are added here (the plus inside a page adds a measurement)
        AddCircleButton("Add a timekeeper") { adding = true }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton(onClick = files.importFile) { Text("Import") }
            TextButton(onClick = files.exportAll) { Text("Export all") }
        }
    }
    if (adding) {
        DeviceDialog(null, onDismiss = { adding = false }, onSaved = { id ->
            adding = false
            onOpen(id)
        })
    }
}

@Composable
private fun DeviceScreen(modifier: Modifier, device: DriftDevice, files: DriftFiles) {
    val sorted = DriftStore.entriesOf(device.id)
    var editingDevice by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<DriftEntry?>(null) }
    var creating by remember { mutableStateOf(false) }
    val fits = DriftMath.segments(sorted).mapNotNull { DriftMath.fit(it) }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        // tap the header to change the name, the icon and the notes
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClickLabel = "Edit this timekeeper") { editingDevice = true }
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(iconFor(device.icon), contentDescription = null, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(16.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    device.name, fontSize = NameSize, fontFamily = CalMono, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    summaryText(sorted), fontSize = SmallSize, fontFamily = CalMono,
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                )
            }
        }
        if (device.notes.isNotBlank()) {
            Text(
                device.notes, fontSize = 13.sp, color = mutedColor(), textAlign = TextAlign.Center,
                maxLines = 4, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        DriftChart(sorted, fits, Modifier.fillMaxWidth().height(280.dp))
        val latest = fits.lastOrNull()
        if (latest != null) {
            Text(
                "${driftRateDetailText(latest)} · ${latest.count} points since ${driftDateText(latest.fromMs)}",
                fontSize = 12.sp, fontFamily = CalMono, color = mutedColor(),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = TextAlign.End,
            )
        }
        Spacer(Modifier.height(12.dp))
        // the plus sits above the first entry
        AddCircleButton("Add a measurement") { creating = true }
        Spacer(Modifier.height(8.dp))
        for (e in sorted.asReversed()) {
            EntryRow(e, onClick = { editing = e })
        }
    }
    if (editingDevice) DeviceDialog(device, onDismiss = { editingDevice = false }, onExport = { files.exportOne(device) })
    if (creating) EntryDialog(device, null, onDismiss = { creating = false })
    editing?.let { EntryDialog(device, it, onDismiss = { editing = null }) }
}

@Composable
private fun EntryRow(e: DriftEntry, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClickLabel = "Edit this measurement", onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(40.dp).height(28.dp), contentAlignment = Alignment.Center) {
            EntryMarker(e.calibrated)
        }
        Column(Modifier.weight(1f)) {
            val error = e.errorMs?.let { " ±" + driftErrorText(it) } ?: ""
            Text(driftDeltaText(e.deltaMs) + error, fontSize = 20.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold)
            Text("${e.source.label} • ${driftDateText(e.atMs)}", fontSize = SmallSize, fontFamily = CalMono, color = mutedColor())
            if (e.notes.isNotBlank()) {
                Text(e.notes, fontSize = 13.sp, color = mutedColor(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A dot; a dot inside a ring when the clock was set right before this reading. */
@Composable
private fun EntryMarker(calibrated: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(28.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        if (calibrated) {
            drawCircle(ink, radius = 10.dp.toPx(), center = c, style = Stroke(2.5.dp.toPx()))
            drawCircle(ink, radius = 5.dp.toPx(), center = c)
        } else {
            drawCircle(ink, radius = 5.dp.toPx(), center = c)
        }
    }
}

// ---- dialogs ------------------------------------------------------------------------------------------

@Composable
private fun EditDialog(
    title: String,
    saveEnabled: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text(title) },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) { content() }
        },
        confirmButton = { TextButton(onClick = onSave, enabled = saveEnabled) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Name, icon and notes of a timekeeper. [device] null makes a new one ([onSaved] gets its id). */
@Composable
private fun DeviceDialog(device: DriftDevice?, onDismiss: () -> Unit, onSaved: (Long) -> Unit = {}, onExport: (() -> Unit)? = null) {
    var name by remember { mutableStateOf(device?.name ?: "") }
    var icon by remember { mutableStateOf(device?.icon ?: "watch") }
    var notes by remember { mutableStateOf(device?.notes ?: "") }
    var sure by remember { mutableStateOf(false) }
    EditDialog(
        title = if (device == null) "New timekeeper" else "Timekeeper",
        saveEnabled = name.isNotBlank(),
        onDismiss = onDismiss,
        onSave = {
            val clean = name.trim().replace('\t', ' ').replace('\n', ' ')
            if (device == null) {
                onSaved(DriftStore.addDevice(clean, icon, notes.trim()))
            } else {
                DriftStore.updateDevice(device.copy(name = clean, icon = icon, notes = notes.trim()))
                onDismiss()
            }
        },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Icon", fontSize = 13.sp, color = mutedColor())
        IconPicker(icon) { icon = it }
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text("Notes") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        if (device != null && onExport != null) {
            TextButton(onClick = onExport) { Text("Export this timekeeper") }
        }
        if (device != null && !device.builtIn) {
            val count = DriftStore.entries.count { it.deviceId == device.id }
            TextButton(onClick = {
                if (sure) {
                    DriftStore.removeDevice(device.id)
                    onDismiss()
                } else {
                    sure = true
                }
            }) {
                Text(
                    if (sure) "Tap again to delete it and its $count measurements" else "Delete this timekeeper",
                    color = if (sure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun IconPicker(selected: String, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in DriftIcons.chunked(5)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((key, vector) in row) {
                    val on = key == selected
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .selectable(selected = on, role = Role.RadioButton) { onPick(key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            vector, contentDescription = key,
                            tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            label, fontSize = 13.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun plainMs(v: Double): String = String.format(Locale.ROOT, "%.3f", v)

/** Adds or edits one reading ([entry] null = a new one). For the phone, Calibrate and Timemaster fill in the current numbers. */
@Composable
private fun EntryDialog(device: DriftDevice, entry: DriftEntry?, onDismiss: () -> Unit) {
    val isNew = entry == null
    var source by remember { mutableStateOf(entry?.source ?: if (device.builtIn) DriftSource.Calibrate else DriftSource.Manual) }
    var deltaText by remember { mutableStateOf(entry?.let { plainMs(it.deltaMs) } ?: "") }
    var errorText by remember { mutableStateOf(entry?.errorMs?.let { plainMs(it) } ?: "") }
    var dateText by remember { mutableStateOf(driftDateFullText(entry?.atMs ?: System.currentTimeMillis())) }
    var calibrated by remember { mutableStateOf(entry?.calibrated ?: false) }
    var notes by remember { mutableStateOf(entry?.notes ?: "") }
    var hint by remember { mutableStateOf<String?>(null) }
    var sure by remember { mutableStateOf(false) }

    // takes the numbers of the tab, as they are now; returns what to tell the user if there are none
    fun prefill(src: DriftSource): String? {
        when (src) {
            DriftSource.Calibrate -> {
                val s = Calibrator.sample ?: return "The Calibrate tab has no measurement yet."
                val offset = liveOffsetNs(s) ?: s.offsetNs
                deltaText = plainMs(-offset / 1e6)
                errorText = plainMs(s.errorNs / 1e6)
            }
            DriftSource.Timemaster -> {
                val c = Timemaster.shown ?: return "Timemaster has no number yet."
                deltaText = plainMs(-c.offsetNs / 1e6)
                errorText = plainMs(c.errorNs / 1e6)
            }
            DriftSource.Manual -> return null
        }
        dateText = driftDateFullText(TimeSource.nowMillis())
        return null
    }
    LaunchedEffect(Unit) {
        if (isNew && device.builtIn) hint = prefill(source)
    }

    val delta = parseDriftMs(deltaText)
    val error = if (errorText.isBlank()) null else parseDriftMs(errorText)?.takeIf { it >= 0.0 }
    val errorOk = errorText.isBlank() || error != null
    // a reading that is opened and not touched keeps its exact time, even though the text only shows seconds
    val at = if (entry != null && dateText == driftDateFullText(entry.atMs)) entry.atMs else parseDriftDate(dateText)

    EditDialog(
        title = if (isNew) "New measurement" else "Measurement",
        saveEnabled = delta != null && errorOk && at != null,
        onDismiss = onDismiss,
        onSave = {
            if (delta != null && at != null) {
                DriftStore.saveEntry(
                    DriftEntry(entry?.id ?: 0L, device.id, at, delta, error, source, calibrated, notes.trim()),
                )
                onDismiss()
            }
        },
    ) {
        Text("Source", fontSize = 13.sp, color = mutedColor())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (s in DriftSource.values()) {
                SourceChip(s.label, source == s) {
                    source = s
                    hint = if (isNew && device.builtIn) prefill(s) else null
                }
            }
        }
        Text(
            if (device.builtIn) "Calibrate and Timemaster fill in their numbers as they are now." else "Where the reference time came from.",
            fontSize = 12.sp, color = mutedColor(),
        )
        if (hint != null) Text(hint ?: "", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        OutlinedTextField(
            value = deltaText,
            onValueChange = { deltaText = it },
            label = { Text("Δt (ms, or add s for seconds)") },
            supportingText = { Text("Positive: ${device.name} is ahead.") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = errorText,
            onValueChange = { errorText = it },
            label = { Text("± error (ms, optional)") },
            isError = !errorOk,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = dateText,
                onValueChange = { dateText = it },
                label = { Text("Date and time") },
                isError = at == null,
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { dateText = driftDateFullText(System.currentTimeMillis()) }) { Text("Now") }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .toggleable(value = calibrated, role = Role.Switch) { calibrated = it }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Time was set before this", fontSize = 14.sp, fontFamily = CalMono)
                Text("The clock was set right before this reading. It starts a new line in the graph.", fontSize = 12.sp, color = mutedColor())
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = calibrated, onCheckedChange = null)
        }
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text("Notes") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        if (entry != null) {
            TextButton(onClick = {
                if (sure) {
                    DriftStore.removeEntry(entry.id)
                    onDismiss()
                } else {
                    sure = true
                }
            }) {
                Text(
                    if (sure) "Tap again to delete this measurement" else "Delete this measurement",
                    color = if (sure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

// ---- the graph ----------------------------------------------------------------------------------------

/** 1, 2 or 5 times a power of ten, about [range] / [target] */
private fun niceStep(range: Double, target: Int): Double {
    val raw = range / target
    val pow = 10.0.pow(floor(log10(raw)))
    val f = raw / pow
    val m = when {
        f < 1.5 -> 1.0
        f < 3.5 -> 2.0
        f < 7.5 -> 5.0
        else -> 10.0
    }
    return m * pow
}

private fun tickText(v: Double, step: Double, signed: Boolean): String {
    if (abs(v) < step * 1e-6) return "0"
    val decimals = max(0, ceil(-log10(step) - 1e-9).toInt())
    return String.format(Locale.ROOT, if (signed) "%+.${decimals}f" else "%.${decimals}f", v)
}

/**
 * Δt of a clock over time: a dot for every reading with its error as a bar, and a line for each stretch between
 * two settings of the clock. A reading taken right after setting the clock is a dot in a ring.
 */
@Composable
private fun DriftChart(entries: List<DriftEntry>, fits: List<DriftFit>, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val axis = mutedColor()
    val ink = MaterialTheme.colorScheme.primary
    val tickStyle = TextStyle(fontSize = 11.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = axis)
    val titleStyle = TextStyle(fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold, color = axis)

    Canvas(modifier) {
        val left = 64.dp.toPx()
        val right = size.width - 28.dp.toPx()
        val top = 34.dp.toPx()
        val bottom = size.height - 52.dp.toPx()
        val stroke = 2.dp.toPx()
        val arrow = 8.dp.toPx()

        // what the axes show: time since the first reading, and Δt in ms (in s when it is large)
        val t0 = if (entries.isEmpty()) 0L else entries[0].atMs
        val spanMs = if (entries.isEmpty()) 1L else max(entries[entries.size - 1].atMs - t0, 1L)
        val unitMs: Double
        val unitName: String
        when {
            spanMs < 2 * 3_600_000L -> { unitMs = 60_000.0; unitName = "minutes" }
            spanMs < 2 * 86_400_000L -> { unitMs = 3_600_000.0; unitName = "hours" }
            else -> { unitMs = 86_400_000.0; unitName = "days" }
        }
        val biggest = entries.maxOfOrNull { abs(it.deltaMs) + (it.errorMs ?: 0.0) } ?: 1.0
        val yScale = if (biggest >= 10_000.0) 1000.0 else 1.0
        val yName = if (yScale == 1000.0) "s" else "ms"
        var lo = entries.minOfOrNull { (it.deltaMs - (it.errorMs ?: 0.0)) / yScale } ?: -1.0
        var hi = entries.maxOfOrNull { (it.deltaMs + (it.errorMs ?: 0.0)) / yScale } ?: 1.0
        for (f in fits) {
            for (ms in longArrayOf(f.fromMs, f.toMs)) {
                val v = f.deltaAt(ms) / yScale
                lo = min(lo, v)
                hi = max(hi, v)
            }
        }
        if (hi - lo < 1e-9) {
            lo = lo - 1.0
            hi = hi + 1.0
        }
        val padY = (hi - lo) * 0.12
        lo = lo - padY
        hi = hi + padY
        val xSpan = if (entries.size < 2) 1.0 else spanMs / unitMs
        val xLo = -xSpan * 0.06
        val xHi = xSpan * 1.06
        fun xOf(ms: Long) = left + ((((ms - t0) / unitMs) - xLo) / (xHi - xLo)).toFloat() * (right - left)
        fun yOf(v: Double) = bottom - ((v - lo) / (hi - lo)).toFloat() * (bottom - top)

        // the two axes, with arrow heads
        val xEnd = right + 14.dp.toPx()
        val yEnd = top - 16.dp.toPx()
        drawLine(axis, Offset(left, bottom), Offset(xEnd, bottom), stroke, StrokeCap.Round)
        drawLine(axis, Offset(xEnd, bottom), Offset(xEnd - arrow, bottom - arrow * 0.7f), stroke, StrokeCap.Round)
        drawLine(axis, Offset(xEnd, bottom), Offset(xEnd - arrow, bottom + arrow * 0.7f), stroke, StrokeCap.Round)
        drawLine(axis, Offset(left, bottom), Offset(left, yEnd), stroke, StrokeCap.Round)
        drawLine(axis, Offset(left, yEnd), Offset(left - arrow * 0.7f, yEnd + arrow), stroke, StrokeCap.Round)
        drawLine(axis, Offset(left, yEnd), Offset(left + arrow * 0.7f, yEnd + arrow), stroke, StrokeCap.Round)

        // ticks on y
        val yStep = niceStep(hi - lo, 4)
        var v = ceil(lo / yStep) * yStep
        while (v <= hi) {
            val y = yOf(v)
            drawLine(axis, Offset(left - 6.dp.toPx(), y), Offset(left, y), stroke)
            val label = measurer.measure(tickText(v, yStep, true), tickStyle)
            drawText(label, topLeft = Offset(left - 10.dp.toPx() - label.size.width, y - label.size.height / 2f))
            v = v + yStep
        }
        // ticks on x
        val xStep = niceStep(xHi - xLo, 5)
        var xv = ceil(xLo / xStep) * xStep
        var labelBottom = bottom
        while (xv <= xHi) {
            val x = left + ((xv - xLo) / (xHi - xLo)).toFloat() * (right - left)
            drawLine(axis, Offset(x, bottom), Offset(x, bottom + 6.dp.toPx()), stroke)
            val label = measurer.measure(tickText(xv, xStep, false), tickStyle)
            drawText(label, topLeft = Offset(x - label.size.width / 2f, bottom + 10.dp.toPx()))
            labelBottom = max(labelBottom, bottom + 10.dp.toPx() + label.size.height)
            xv = xv + xStep
        }
        // axis titles
        val xTitle = measurer.measure("t [$unitName]", titleStyle)
        drawText(xTitle, topLeft = Offset(xEnd - xTitle.size.width, labelBottom + 4.dp.toPx()))
        val yTitle = measurer.measure("Δt [$yName]", titleStyle)
        val cx = 12.dp.toPx()
        val cy = top + yTitle.size.width / 2f
        rotate(-90f, pivot = Offset(cx, cy)) {
            drawText(yTitle, topLeft = Offset(cx - yTitle.size.width / 2f, cy - yTitle.size.height / 2f))
        }

        if (entries.isEmpty()) {
            val note = measurer.measure("no measurements yet", tickStyle)
            drawText(note, topLeft = Offset(left + (right - left - note.size.width) / 2f, top + (bottom - top - note.size.height) / 2f))
            return@Canvas
        }

        // a line for each stretch, from the reading after setting the clock to the last one before the next setting
        for (f in fits) {
            drawLine(
                ink.copy(alpha = 0.6f),
                Offset(xOf(f.fromMs), yOf(f.deltaAt(f.fromMs) / yScale)),
                Offset(xOf(f.toMs), yOf(f.deltaAt(f.toMs) / yScale)),
                strokeWidth = stroke, cap = StrokeCap.Round,
            )
        }
        // the readings: vertical error bars with caps, then the dots
        val thin = 1.5.dp.toPx()
        val cap = 4.dp.toPx()
        for (e in entries) {
            val err = e.errorMs ?: continue
            val x = xOf(e.atMs)
            val y1 = yOf((e.deltaMs - err) / yScale)
            val y2 = yOf((e.deltaMs + err) / yScale)
            drawLine(ink, Offset(x, y1), Offset(x, y2), thin)
            drawLine(ink, Offset(x - cap, y1), Offset(x + cap, y1), thin)
            drawLine(ink, Offset(x - cap, y2), Offset(x + cap, y2), thin)
        }
        for (e in entries) {
            val c = Offset(xOf(e.atMs), yOf(e.deltaMs / yScale))
            if (e.calibrated) {
                drawCircle(ink, radius = 7.dp.toPx(), center = c, style = Stroke(2.dp.toPx()))
                drawCircle(ink, radius = 3.5.dp.toPx(), center = c)
            } else {
                drawCircle(ink, radius = 4.5.dp.toPx(), center = c)
            }
        }
    }
}
