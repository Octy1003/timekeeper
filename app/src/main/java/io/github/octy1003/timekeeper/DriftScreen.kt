package io.github.octy1003.timekeeper

import android.provider.Settings
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import kotlin.math.sqrt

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

internal fun iconFor(key: String): ImageVector = DriftIcons.firstOrNull { it.first == key }?.second ?: Icons.Filled.Watch

// sizes step by the golden ratio, like the rest of the app
private val NameSize = 22.sp
private val SmallSize = (22f * 0.618f).sp

/** A plus in a circle, in the style of the button under the timezones. */
@Composable
private fun AddCircleButton(description: String, icon: ImageVector = Icons.Filled.Add, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.primary,
            ),
        ) { Icon(icon, contentDescription = description) }
    }
}

/** What the screens need to move timekeepers in and out of files. */
private class DriftFiles(
    val exportAll: () -> Unit,
    val exportOne: (DriftDevice) -> Unit,
    val importFile: () -> Unit,
    val exportDamaged: (java.io.File) -> Unit,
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
    LaunchedEffect(DriftStore.justSetAside) {
        if (DriftStore.justSetAside) {
            Toast.makeText(context, "The Drift data couldn't be read. It is kept: see “Export damaged file” in the Drift menu.", Toast.LENGTH_LONG).show()
            DriftStore.justSetAside = false
        }
    }
    LaunchedEffect(DriftStore.saveFailed) {
        if (DriftStore.saveFailed) {
            Toast.makeText(context, "Could not save! The last change will be lost when the app closes.", Toast.LENGTH_LONG).show()
            DriftStore.saveFailed = false
        }
    }

    // files: the system's own file picker, so the app needs no storage permission
    var pendingExport by remember { mutableStateOf("") }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = pendingExport
        pendingExport = ""
        if (text.isEmpty()) {
            // the app was closed behind the file picker: say so instead of reporting an empty file as saved
            Toast.makeText(context, "Nothing was saved. Please export again.", Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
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
                pendingExport = stampJson(context, DriftStore.exportText(null))
                saver.launch("timekeeper-drift-${LocalDate.now()}.json")
            },
            exportOne = { d ->
                pendingExport = stampJson(context, DriftStore.exportText(setOf(d.id)))
                saver.launch("${safeFileName(d.name)}-${LocalDate.now()}.json")
            },
            importFile = { opener.launch(arrayOf("*/*")) },
            exportDamaged = { f ->
                pendingExport = try { f.readText() } catch (e: Exception) { "" }
                saver.launch("drift-damaged-${LocalDate.now()}.json")
            },
        )
    }
    if (device == null) {
        DriftList(modifier, files, onOpen = { DriftStore.open(it) })
    } else {
        DeviceScreen(modifier, device, files)
    }
}

private fun summaryText(deviceId: Long, sorted: List<DriftEntry>): String {
    if (sorted.isEmpty()) return "No measurements yet"
    val picked = DriftStore.include(deviceId).picked(sorted)
    return "${driftRateText(DriftMath.latestFit(sorted, picked))} • ${driftAgoText(sorted[sorted.size - 1].atMs)}"
}

@Composable
private fun DriftList(modifier: Modifier, files: DriftFiles, onOpen: (Long) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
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
                    Text(summaryText(d.id, sorted), fontSize = SmallSize, fontFamily = CalMono, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = mutedColor())
            }
        }
        Spacer(Modifier.height(16.dp))
        // adding timekeepers and moving them in and out of files (the plus inside a page adds a measurement)
        AddCircleButton("Edit the timekeepers", Icons.Filled.Edit) { menu = true }
    }
    if (menu) {
        AlertDialog(
            onDismissRequest = { menu = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = { Text("Timekeepers") },
            text = {
                Column {
                    MenuRow("Add a timekeeper", "A wristwatch, a wall clock, anything with a clock.") { menu = false; adding = true }
                    MenuRow("Import", "Add the timekeepers of a file you exported before.") { menu = false; files.importFile() }
                    MenuRow("Export all", "Save every timekeeper and its measurements to a file.") { menu = false; files.exportAll() }
                    DriftStore.damagedFiles().forEach { f ->
                        MenuRow("Export damaged file", "Data the app couldn't read, set aside on ${driftDateFullText(f.lastModified())}.") { menu = false; files.exportDamaged(f) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { menu = false }) { Text("Close") } },
        )
    }
    if (adding) {
        DeviceDialog(null, onDismiss = { adding = false }, onSaved = { id ->
            adding = false
            onOpen(id)
        })
    }
}

@Composable
private fun MenuRow(title: String, note: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
    ) {
        Text(title, fontFamily = CalMono, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.primary)
        Text(note, fontSize = 12.sp, color = mutedColor())
    }
}

@Composable
private fun DeviceScreen(modifier: Modifier, device: DriftDevice, files: DriftFiles) {
    val sorted = DriftStore.entriesOf(device.id)
    var editingDevice by remember { mutableStateOf(false) }
    var showingPanel by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<DriftEntry?>(null) }
    var creating by remember { mutableStateOf(false) }
    var editingGraph by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var editingY by remember { mutableStateOf(false) }
    // which readings count for the rate and the fitted lines (all, by default)
    val include = DriftStore.include(device.id)
    val picked = include.picked(sorted)
    val latest = DriftMath.latestFit(sorted, picked)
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
                .clickable(onClickLabel = "About this timekeeper") { showingPanel = true }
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
                    summaryText(device.id, sorted), fontSize = SmallSize, fontFamily = CalMono,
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
        DriftChart(
            sorted, DriftStore.graphView(device.id), picked,
            onXAxis = { editingGraph = true }, onYAxis = { editingY = true },
            modifier = Modifier.fillMaxWidth().height(280.dp),
        )
        if (sorted.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            // tap the results to choose which readings count
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = "Choose the measurements to use") { choosing = true }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (latest != null) {
                    Text(driftRateMsText(latest), fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text("${latest.count} points since ${driftDateText(latest.fromMs)}", fontSize = 12.sp, fontFamily = CalMono, color = mutedColor(), textAlign = TextAlign.Center)
                } else {
                    Text("No rate yet", fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold, color = mutedColor(), textAlign = TextAlign.Center)
                    Text("it needs two points after the clock was set", fontSize = 12.sp, fontFamily = CalMono, color = mutedColor(), textAlign = TextAlign.Center)
                }
                val counted = sorted.count { !it.ignored }
                if (picked.size < counted) {
                    Text("using ${picked.size} of $counted measurements", fontSize = 12.sp, fontFamily = CalMono, color = mutedColor(), textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        // the plus sits above the first entry
        AddCircleButton("Add a measurement") { creating = true }
        Spacer(Modifier.height(8.dp))
        for (e in sorted.asReversed()) {
            EntryRow(e, onClick = { editing = e })
        }
    }
    if (showingPanel) {
        TimekeeperDialog(
            device,
            onEdit = {
                showingPanel = false
                editingDevice = true
            },
            onDismiss = { showingPanel = false },
        )
    }
    if (editingDevice) DeviceDialog(device, onDismiss = { editingDevice = false }, onExport = { files.exportOne(device) })
    if (creating) EntryDialog(device, null, onDismiss = { creating = false })
    editing?.let { EntryDialog(device, it, onDismiss = { editing = null }) }
    if (editingGraph) GraphViewDialog(device, sorted, onDismiss = { editingGraph = false })
    if (editingY) ValueAxisDialog(device, onDismiss = { editingY = false })
    if (choosing) IncludeDialog(device, sorted, onDismiss = { choosing = false })
}

@Composable
private fun EntryRow(e: DriftEntry, onClick: () -> Unit) {
    Row(
        Modifier
            .alpha(if (e.ignored) 0.4f else 1f)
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
            Text(resultMsText(e.deltaMs, e.errorMs), fontSize = 18.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold)
            Text("${e.sourceText()} • ${driftDateText(e.atMs)}" + if (e.ignored) " • ignored" else "", fontSize = SmallSize, fontFamily = CalMono, color = mutedColor())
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
    var sureAll by remember { mutableStateOf(false) }
    EditDialog(
        title = if (device == null) "New timekeeper" else "Edit timekeeper",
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
        if (device != null) {
            val n = DriftStore.entries.count { it.deviceId == device.id }
            if (n > 0) {
                TextButton(onClick = {
                    if (sureAll) {
                        DriftStore.removeEntriesOf(device.id)
                        sureAll = false
                    } else {
                        sureAll = true
                    }
                }) {
                    Text(
                        if (sureAll) "Tap again to delete all $n measurements" else "Delete all measurements",
                        color = if (sureAll) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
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

/** Puts its children in a row and moves one to the next line when it would not fit. */
@Composable
private fun WrapRow(spacing: Dp, content: @Composable () -> Unit) {
    Layout(content = content) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        val xs = IntArray(placeables.size)
        val ys = IntArray(placeables.size)
        var x = 0
        var y = 0
        var rowHeight = 0
        for ((i, p) in placeables.withIndex()) {
            if (x > 0 && x + p.width > constraints.maxWidth) {
                x = 0
                y += rowHeight + gap
                rowHeight = 0
            }
            xs[i] = x
            ys[i] = y
            x += p.width + gap
            rowHeight = max(rowHeight, p.height)
        }
        layout(constraints.maxWidth, y + rowHeight) {
            for ((i, p) in placeables.withIndex()) p.placeRelative(xs[i], ys[i])
        }
    }
}

private fun plainMs(v: Double): String = String.format(Locale.ROOT, "%.3f", v)

/**
 * Adds or edits one reading ([entry] null = a new one). Only the device itself has Calibrate and Timemaster, which
 * fill in the current numbers; everything else is typed in by hand, with the way it was read as a method.
 * A new reading starts with the source and method of the previous one.
 */
@Composable
private fun EntryDialog(device: DriftDevice, entry: DriftEntry?, onDismiss: () -> Unit) {
    val isNew = entry == null
    val earlier = remember { DriftStore.entriesOf(device.id) }
    val lastManual = earlier.lastOrNull { it.source == DriftSource.Manual && it.method != null }
    var source by remember {
        mutableStateOf(
            when {
                entry != null -> entry.source
                !device.builtIn -> DriftSource.Manual
                else -> earlier.lastOrNull()?.source ?: DriftSource.Calibrate
            },
        )
    }
    var method by remember { mutableStateOf(entry?.method ?: lastManual?.method) }
    var methodText by remember { mutableStateOf(entry?.methodText ?: lastManual?.methodText ?: "") }
    var deltaText by remember { mutableStateOf(entry?.let { plainMs(it.deltaMs) } ?: "") }
    var errorText by remember { mutableStateOf(entry?.errorMs?.let { plainMs(it) } ?: "") }
    var dateText by remember { mutableStateOf(driftDateFullText(entry?.atMs ?: System.currentTimeMillis())) }
    var calibrated by remember { mutableStateOf(entry?.calibrated ?: false) }
    var ignored by remember { mutableStateOf(entry?.ignored ?: false) }
    var notes by remember { mutableStateOf(entry?.notes ?: "") }
    var hint by remember { mutableStateOf<String?>(null) }
    var sure by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val autoTime = remember { Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME, 0) == 1 }

    // takes the numbers of the tab, as they are now; returns what to tell the user if there are none
    fun prefill(src: DriftSource): String? {
        var answeredAt = 0L
        when (src) {
            DriftSource.Calibrate -> {
                val s = Calibrator.sample
                if (s == null) {
                    deltaText = ""
                    errorText = ""
                    return "The Calibrate tab has no measurement yet."
                }
                deltaText = plainMs(-s.offsetNs / 1e6)
                errorText = plainMs(s.errorNs / 1e6)
                answeredAt = s.measuredAtElapsedMs
            }
            DriftSource.Timemaster -> {
                val c = Timemaster.shown
                if (c == null) {
                    deltaText = ""
                    errorText = ""
                    return "Timemaster has no number yet."
                }
                deltaText = plainMs(-c.offsetNs / 1e6)
                errorText = plainMs(c.errorNs / 1e6)
                answeredAt = Timemaster.shownAnswerAt
            }
            DriftSource.Manual -> return null
        }
        // the reading gets the time the number was measured, which may be a while ago
        val age = (SystemClock.elapsedRealtime() - answeredAt).coerceAtLeast(0L)
        dateText = driftDateFullText(TimeSource.nowMillis() - age)
        return if (age < 60_000L) null else "This number is from ${ageText(age)} ago. Date and time are set to match it."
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
                val byHand = source == DriftSource.Manual
                DriftStore.saveEntry(
                    DriftEntry(
                        entry?.id ?: 0L, device.id, at, delta, error, source, calibrated, notes.trim(),
                        if (byHand) method else null,
                        if (byHand && method == DriftMethod.Custom) methodText.trim() else "",
                        ignored,
                    ),
                )
                onDismiss()
            }
        },
    ) {
        if (device.builtIn) {
            Text("Source", fontSize = 13.sp, color = mutedColor())
            WrapRow(8.dp) {
                for (s in DriftSource.values()) {
                    SourceChip(s.label, source == s) {
                        source = s
                        hint = if (isNew) prefill(s) else null
                    }
                }
            }
            Text("Calibrate and Timemaster fill in their newest numbers.", fontSize = 12.sp, color = mutedColor())
            if (hint != null) Text(hint ?: "", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            if (device.builtIn && isNew) {
                val last = DriftStore.entries.filter { it.deviceId == device.id }.maxOfOrNull { it.atMs }
                if (last != null && RebootLog.bootTimeMs() > last) {
                    Text("The phone has restarted since your last measurement.", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
            if (device.builtIn && autoTime) {
                Text(
                    "“Automatic date and time” is on: the phone corrects its clock by itself, so this may not show its real drift.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (source == DriftSource.Manual) {
            Text("How you read it", fontSize = 13.sp, color = mutedColor())
            WrapRow(8.dp) {
                for (m in DriftMethod.values()) SourceChip(m.label, method == m) { method = if (method == m) null else m }
            }
            if (method == DriftMethod.Custom) {
                OutlinedTextField(
                    value = methodText,
                    onValueChange = { methodText = it },
                    label = { Text("Method") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    "By eye, by a recording of both clocks, or from the value another app shows. Tap the chosen one again to clear it.",
                    fontSize = 12.sp, color = mutedColor(),
                )
            }
        }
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
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .toggleable(value = ignored, role = Role.Switch) { ignored = it }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Ignore this measurement", fontSize = 14.sp, fontFamily = CalMono)
                    Text("It stays in the list, dimmed, but is left out of the graph and of every calculation.", fontSize = 12.sp, color = mutedColor())
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = ignored, onCheckedChange = null)
            }
        }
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

@Composable
private fun ChoiceRow(title: String, note: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontFamily = CalMono, fontSize = 14.sp)
            Text(note, fontSize = 12.sp, color = mutedColor())
        }
    }
}

/** What the graph shows: the whole timeline, a chosen stretch of time, or all the stretches on top of each other. */
@Composable
private fun GraphViewDialog(device: DriftDevice, entries: List<DriftEntry>, onDismiss: () -> Unit) {
    val current = DriftStore.graphView(device.id)
    var mode by remember { mutableStateOf(current.mode) }
    var fromText by remember { mutableStateOf(driftDateFullText(current.fromMs ?: entries.firstOrNull()?.atMs ?: System.currentTimeMillis())) }
    var toText by remember { mutableStateOf(driftDateFullText(current.toMs ?: entries.lastOrNull()?.atMs?.plus(999L) ?: System.currentTimeMillis())) }
    val from = parseDriftDate(fromText)
    val to = parseDriftDate(toText)
    val rangeOk = from != null && to != null && from < to
    EditDialog(
        title = "Graph",
        saveEnabled = mode != 1 || rangeOk,
        onDismiss = onDismiss,
        onSave = {
            DriftStore.setGraphView(device.id, if (mode == 1) current.copy(mode = 1, fromMs = from, toMs = to) else current.copy(mode = mode))
            onDismiss()
        },
    ) {
        ChoiceRow("Timeline", "All the measurements, from the first to the last.", mode == 0) { mode = 0 }
        ChoiceRow("Custom scope", "Only the time between two moments you choose.", mode == 1) { mode = 1 }
        if (mode == 1) {
            OutlinedTextField(
                value = fromText,
                onValueChange = { fromText = it },
                label = { Text("From") },
                isError = from == null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = toText,
                onValueChange = { toText = it },
                label = { Text("To") },
                isError = to == null || (from != null && to <= from),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ChoiceRow(
            "Compare",
            "Every time the clock was set starts at 0, so all the stretches sit on top of each other. The newest one is bright.",
            mode == 2,
        ) { mode = 2 }
    }
}

/** What the value axis shows: Δt, Δt in a range of your own, or the drift Δt − Δt₀ of every stretch. */
@Composable
private fun ValueAxisDialog(device: DriftDevice, onDismiss: () -> Unit) {
    val current = DriftStore.graphView(device.id)
    var mode by remember { mutableStateOf(current.yMode) }
    var loText by remember { mutableStateOf(current.yLo?.let { plainMs(it) } ?: "") }
    var hiText by remember { mutableStateOf(current.yHi?.let { plainMs(it) } ?: "") }
    val lo = parseDriftMs(loText)
    val hi = parseDriftMs(hiText)
    val rangeOk = lo != null && hi != null && lo < hi
    EditDialog(
        title = "Value axis",
        saveEnabled = mode != 1 || rangeOk,
        onDismiss = onDismiss,
        onSave = {
            DriftStore.setGraphView(device.id, if (mode == 1) current.copy(yMode = 1, yLo = lo, yHi = hi) else current.copy(yMode = mode))
            onDismiss()
        },
    ) {
        ChoiceRow("Δt", "The clock's offset itself. The range fits the readings.", mode == 0) { mode = 0 }
        ChoiceRow("Δt in a range", "You choose the lowest and the highest value, in ms.", mode == 1) { mode = 1 }
        if (mode == 1) {
            OutlinedTextField(
                value = loText,
                onValueChange = { loText = it },
                label = { Text("Lowest (ms)") },
                isError = lo == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = hiText,
                onValueChange = { hiText = it },
                label = { Text("Highest (ms)") },
                isError = hi == null || (lo != null && hi <= lo),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ChoiceRow(
            "Drift: Δt − Δt₀",
            "How far each reading has moved from the first reading of its stretch (the one right after the clock was set). Every stretch starts at 0. The bars show the error of the difference.",
            mode == 2,
        ) { mode = 2 }
    }
}

/**
 * Which readings count: all of them, the last few, the last runs, or a list to tick. The ones that don't count are
 * not drawn in the graph. A run is everything since the clock was last set.
 */
@Composable
private fun IncludeDialog(device: DriftDevice, sorted: List<DriftEntry>, onDismiss: () -> Unit) {
    val current = DriftStore.include(device.id)
    var mode by remember { mutableStateOf(current.mode) }
    var lastText by remember { mutableStateOf(current.last.toString()) }
    var runsText by remember { mutableStateOf(current.runs.toString()) }
    val off = remember { mutableStateListOf<Long>().apply { addAll(current.off) } }
    val last = lastText.trim().toIntOrNull()
    val lastOk = last != null && last >= 2
    val runCount = remember(sorted) { liveRuns(sorted) }
    val runs = runsText.trim().toIntOrNull()
    val runsOk = runs != null && runs >= 1
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("Measurements to use") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChoiceRow("All", "Every measurement counts.", mode == 0) { mode = 0 }
                ChoiceRow("Only the last runs", "A run is everything since the clock was set. One run is the latest one.", mode == 3) { mode = 3 }
                if (mode == 3) {
                    OutlinedTextField(
                        value = runsText,
                        onValueChange = { runsText = it },
                        label = { Text("How many runs (at least 1)") },
                        isError = !runsOk,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                ChoiceRow("Only the last ones", "The newest measurements.", mode == 1) { mode = 1 }
                if (mode == 1) {
                    OutlinedTextField(
                        value = lastText,
                        onValueChange = { lastText = it },
                        label = { Text("How many (at least 2)") },
                        isError = !lastOk,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                ChoiceRow("Choose them", "Untick runs or single measurements. New measurements count by themselves.", mode == 2) { mode = 2 }
                if (mode == 2) {
                    LazyColumn(Modifier.fillMaxWidth().height(240.dp)) {
                        // newest run on top; each run has a box that switches all of its measurements
                        for ((index, run) in runCount.withIndex().reversed()) {
                            item(key = "run$index") {
                                val onCount = run.count { it.id !in off }
                                val state = when (onCount) {
                                    0 -> ToggleableState.Off
                                    run.size -> ToggleableState.On
                                    else -> ToggleableState.Indeterminate
                                }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            if (state == ToggleableState.On) {
                                                run.forEach { if (it.id !in off) off.add(it.id) }
                                            } else {
                                                off.removeAll(run.map { it.id }.toSet())
                                            }
                                        }
                                        .padding(top = 8.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TriStateCheckbox(state = state, onClick = null, colors = CheckboxDefaults.colors(uncheckedColor = mutedColor()))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text("Run ${index + 1}", fontFamily = CalMono, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Text("since ${driftDateText(run[0].atMs)} · ${run.size} measurements", fontSize = 12.sp, color = mutedColor())
                                    }
                                }
                            }
                            items(run.asReversed(), key = { it.id }) { e ->
                                val on = e.id !in off
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .toggleable(value = on, role = Role.Checkbox) { checked ->
                                            if (checked) off.remove(e.id) else if (e.id !in off) off.add(e.id)
                                        }
                                        .padding(start = 24.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked = on, onCheckedChange = null, colors = CheckboxDefaults.colors(uncheckedColor = mutedColor()))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(resultMsText(e.deltaMs, e.errorMs), fontFamily = CalMono, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        Text(driftDateText(e.atMs), fontSize = 12.sp, color = mutedColor())
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    "The measurements that don't count are left out of the graph, the rate and the lines. " +
                        "Ignored measurements (set in a measurement's own dialog) never count and are not listed here.",
                    fontSize = 12.sp, color = mutedColor(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = (mode != 1 || lastOk) && (mode != 3 || runsOk),
                onClick = {
                    DriftStore.setInclude(
                        device.id,
                        DriftInclude(mode, if (lastOk) last!! else current.last, off.toSet(), if (runsOk) runs!! else current.runs),
                    )
                    onDismiss()
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
 * Δt of a clock over time: a dot for every reading with its error as a faint pill, and a line for each stretch
 * between two settings of the clock. A reading taken right after setting the clock is a dot in a ring.
 * [view] picks what the axes show (see [DriftGraphView]); tapping the x axis or the y axis asks for another one.
 * Only the readings in [picked] are drawn; the others (not chosen, or ignored) are left out altogether.
 */
@Composable
private fun DriftChart(
    entries: List<DriftEntry>,
    view: DriftGraphView,
    picked: Set<Long>,
    onXAxis: () -> Unit,
    onYAxis: () -> Unit,
    modifier: Modifier,
) {
    val measurer = rememberTextMeasurer()
    val axis = mutedColor()
    val ink = MaterialTheme.colorScheme.primary
    val tickStyle = TextStyle(fontSize = 11.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = axis)
    val titleStyle = TextStyle(fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold, color = axis)
    val noRipple = remember { MutableInteractionSource() }
    val noRippleY = remember { MutableInteractionSource() }
    val stripHeight = 52.dp
    val yStripWidth = 64.dp

    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val left = yStripWidth.toPx()
            val right = size.width - 28.dp.toPx()
            val top = 34.dp.toPx()
            val bottom = size.height - stripHeight.toPx()
            val stroke = 2.dp.toPx()
            val arrow = 8.dp.toPx()

            val rangeFrom = view.fromMs
            val rangeTo = view.toMs
            val custom = view.mode == 1 && rangeFrom != null && rangeTo != null && rangeFrom < rangeTo
            val compare = view.mode == 2
            val relative = view.yMode == 2
            val yLoFixed = view.yLo
            val yHiFixed = view.yHi
            val yFixed = view.yMode == 1 && yLoFixed != null && yHiFixed != null && yLoFixed < yHiFixed

            // one series for every stretch between two settings of the clock
            val series = ArrayList<DriftSeries>()
            // the stretches are found among all the readings, so an ignored "time was set" still ends the one before it
            val stretches = DriftMath.segments(entries).map { run -> run.filter { it.id in picked } }.filter { it.isNotEmpty() }
            val counted = stretches.flatten()
            for ((k, seg) in stretches.withIndex()) {
                val shown = if (custom) seg.filter { it.atMs >= rangeFrom!! && it.atMs <= rangeTo!! } else seg
                series.add(
                    DriftSeries(
                        shown,
                        DriftMath.fit(seg),
                        origin = if (compare) seg[0].atMs else if (custom) rangeFrom!! else (counted.firstOrNull()?.atMs ?: 0L),
                        bright = !compare || k == stretches.size - 1,
                        base = if (relative) seg[0].deltaMs else 0.0,
                        baseId = seg[0].id,
                        baseSigma = seg[0].errorMs,
                    ),
                )
            }
            val visible = series.flatMap { s -> s.entries.map { e -> s to e } }

            // how far the x axis reaches, in ms from each series' origin
            val spanMs: Long = when {
                custom -> rangeTo!! - rangeFrom!!
                compare -> series.maxOfOrNull { s -> (s.entries.lastOrNull()?.atMs ?: s.origin) - s.origin } ?: 1L
                else -> if (counted.isEmpty()) 1L else counted[counted.size - 1].atMs - counted[0].atMs
            }.coerceAtLeast(1L)
            val unitMs: Double
            val unitName: String
            when {
                spanMs < 2 * 3_600_000L -> { unitMs = 60_000.0; unitName = "minutes" }
                spanMs < 2 * 86_400_000L -> { unitMs = 3_600_000.0; unitName = "hours" }
                else -> { unitMs = 86_400_000.0; unitName = "days" }
            }

            // the value of a reading on the y axis (ms), and its error: for the drift, the error of a difference
            fun yValue(s: DriftSeries, e: DriftEntry) = e.deltaMs - s.base
            fun errorOf(s: DriftSeries, e: DriftEntry): Double? {
                val own = e.errorMs
                if (!relative) return own
                if (e.id == s.baseId) return 0.0
                val b = s.baseSigma
                return if (own != null && b != null) sqrt(own * own + b * b) else own
            }

            // Δt in ms, or in s when it is large
            val biggest = if (yFixed) max(abs(yLoFixed!!), abs(yHiFixed!!))
            else visible.maxOfOrNull { (s, e) -> abs(yValue(s, e)) + (errorOf(s, e) ?: 0.0) } ?: 1.0
            val yScale = if (biggest >= 10_000.0) 1000.0 else 1.0
            val yName = if (yScale == 1000.0) "s" else "ms"
            var lo: Double
            var hi: Double
            if (yFixed) {
                lo = yLoFixed!! / yScale
                hi = yHiFixed!! / yScale
            } else {
                lo = visible.minOfOrNull { (s, e) -> (yValue(s, e) - (errorOf(s, e) ?: 0.0)) / yScale } ?: -1.0
                hi = visible.maxOfOrNull { (s, e) -> (yValue(s, e) + (errorOf(s, e) ?: 0.0)) / yScale } ?: 1.0
                for (s in series) {
                    val f = s.fit ?: continue
                    if (s.entries.isEmpty()) continue
                    for (ms in longArrayOf(max(f.fromMs, if (custom) rangeFrom!! else f.fromMs), min(f.toMs, if (custom) rangeTo!! else f.toMs))) {
                        val v = (f.deltaAt(ms) - s.base) / yScale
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
            }
            val xSpan = spanMs / unitMs
            val xLo = -xSpan * 0.06
            val xHi = xSpan * 1.06
            fun xOf(relMs: Long) = left + (((relMs / unitMs) - xLo) / (xHi - xLo)).toFloat() * (right - left)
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
            val xTitle = measurer.measure(if (compare) "t since set [$unitName]" else "t [$unitName]", titleStyle)
            drawText(xTitle, topLeft = Offset(xEnd - xTitle.size.width, labelBottom + 4.dp.toPx()))
            val yTitle = measurer.measure(if (relative) "Δt−Δt₀ [$yName]" else "Δt [$yName]", titleStyle)
            val cx = 12.dp.toPx()
            val cy = top + yTitle.size.width / 2f
            rotate(-90f, pivot = Offset(cx, cy)) {
                drawText(yTitle, topLeft = Offset(cx - yTitle.size.width / 2f, cy - yTitle.size.height / 2f))
            }

            if (visible.isEmpty()) {
                val text = if (entries.isEmpty()) "no measurements yet" else if (counted.isEmpty()) "no measurements selected" else "nothing in this time range"
                val note = measurer.measure(text, tickStyle)
                drawText(note, topLeft = Offset(left + (right - left - note.size.width) / 2f, top + (bottom - top - note.size.height) / 2f))
                return@Canvas
            }

            // Everything below stays inside the plot. In compare mode the old stretches are dimmed, the newest is bright;
            // readings that don't count for the lines are dimmed too.
            clipRect(left = left - 8.dp.toPx(), top = top - 12.dp.toPx(), right = right + 12.dp.toPx(), bottom = bottom + 8.dp.toPx()) {
                val dotRadius = 4.5.dp.toPx()
                // dimmed stretches first, so the bright one is on top
                for (s in series.sortedBy { it.bright }) {
                    if (s.entries.isEmpty()) continue
                    val stretch = if (s.bright) 1f else 0.3f
                    val f = s.fit
                    if (f != null) {
                        drawLine(
                            ink.copy(alpha = 0.6f * stretch),
                            Offset(xOf(f.fromMs - s.origin), yOf((f.deltaAt(f.fromMs) - s.base) / yScale)),
                            Offset(xOf(f.toMs - s.origin), yOf((f.deltaAt(f.toMs) - s.base) / yScale)),
                            strokeWidth = stroke, cap = StrokeCap.Round,
                        )
                    }
                    // the error as a long, faint pill behind the dot (like the histogram of Timemaster)
                    for (e in s.entries) {
                        val err = errorOf(s, e) ?: continue
                        val x = xOf(e.atMs - s.origin)
                        val yMid = yOf(yValue(s, e) / yScale)
                        val half = max(abs(yOf((yValue(s, e) + err) / yScale) - yMid), dotRadius)
                        if (err <= 0.0 && e.id == s.baseId && relative) continue
                        drawRoundRect(
                            ink.copy(alpha = (if (e.id in picked) 0.1f else 0.05f) * stretch),
                            topLeft = Offset(x - dotRadius, yMid - half),
                            size = Size(dotRadius * 2, half * 2),
                            cornerRadius = CornerRadius(dotRadius, dotRadius),
                        )
                    }
                    for (e in s.entries) {
                        val color = ink.copy(alpha = (if (e.id in picked) 1f else 0.3f) * stretch)
                        val c = Offset(xOf(e.atMs - s.origin), yOf(yValue(s, e) / yScale))
                        if (e.calibrated) {
                            drawCircle(color, radius = 7.dp.toPx(), center = c, style = Stroke(2.dp.toPx()))
                            drawCircle(color, radius = 3.5.dp.toPx(), center = c)
                        } else {
                            drawCircle(color, radius = dotRadius, center = c)
                        }
                    }
                }
            }
        }
        // the strip under the plot with the x axis: tap it to choose what the time axis shows
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(stripHeight)
                .semantics { contentDescription = "Time axis" }
                .clickable(
                    interactionSource = noRipple,
                    indication = null,
                    onClickLabel = "Choose what the time axis shows",
                    role = Role.Button,
                    onClick = onXAxis,
                ),
        )
        // the strip left of the plot with the y axis: tap it to choose what the value axis shows
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(yStripWidth)
                .padding(bottom = stripHeight)
                .semantics { contentDescription = "Value axis" }
                .clickable(
                    interactionSource = noRippleY,
                    indication = null,
                    onClickLabel = "Choose what the value axis shows",
                    role = Role.Button,
                    onClick = onYAxis,
                ),
        )
    }
}

/** The readings of one stretch of time between two settings of the clock, and where its x axis starts. */
private class DriftSeries(
    val entries: List<DriftEntry>,
    val fit: DriftFit?,
    val origin: Long,
    val bright: Boolean,
    /** what is subtracted from every Δt of this stretch (the first reading's Δt in drift mode, else 0) */
    val base: Double,
    val baseId: Long,
    val baseSigma: Double?,
)
