package io.github.octy1003.timekeeper

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PerformancePage(modifier: Modifier, onBack: () -> Unit) {
    val s = Performance.chosen
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<PerfPreset?>(null) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader("Performance", onBack)
        if (Performance.saverOn && Performance.activeName != Performance.selected) {
            Text("Battery saver is on: using “${Performance.activeName}” for now.", color = MaterialTheme.colorScheme.error)
        }
        Heading("Preset")
        val names = (Performance.builtIn + Performance.saved).map { it.name }
        val shown = if (Performance.selected == Performance.CUSTOM) names + Performance.CUSTOM else names
        shown.forEach { name ->
            Choice(name, name == Performance.selected) { Performance.select(name) }
        }
        Row {
            if (Performance.selected == Performance.CUSTOM) TextButton(onClick = { naming = true }) { Text("Save as preset") }
            Performance.saved.firstOrNull { it.name == Performance.selected }?.let { preset ->
                TextButton(onClick = { deleting = preset }) { Text("Delete this preset") }
            }
        }

        Heading("Settings")
        Toggle("Force maximum refresh rate", "", s.maxRefresh) { Performance.change(s.copy(maxRefresh = it)) }
        Chips("Fastest request rate (one per…)", listOf(1000 to "1 s", 500 to "0.5 s", 250 to "0.25 s", 100 to "0.1 s", 0 to "Unlimited"), s.capMs) {
            Performance.change(s.copy(capMs = it))
        }
        Chips("Stopwatch redraw", listOf(0 to "Frame", 100 to "0.1 s", 500 to "0.5 s", 1000 to "1 s", 5000 to "5 s"), s.dialMs) {
            Performance.change(s.copy(dialMs = it))
        }
        Toggle(
            "Scrolling text",
            if (ViewSettings.staticText) "Off in Appearance" else "",
            s.scrolling && !ViewSettings.staticText,
            enabled = !ViewSettings.staticText,
        ) { Performance.change(s.copy(scrolling = it)) }
        Toggle("Show milliseconds", "Turning this off also turns off film mode", s.millis) { Performance.change(s.copy(millis = it)) }
        Toggle("Show seconds in Timezones", "", s.seconds) { Performance.change(s.copy(seconds = it)) }

        Heading("Background")
        KeepRunningSwitch()

        Heading("When battery saver is on")
        Choice("Don’t switch", Performance.saverPreset.isEmpty()) { Performance.selectSaverPreset("") }
        names.forEach { name -> Choice("Use “$name”", name == Performance.saverPreset) { Performance.selectSaverPreset(name) } }
    }

    if (naming) {
        var name by remember { mutableStateOf("") }
        val clean = name.trim().take(24)
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save as preset") },
            text = {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Name") }, singleLine = true,
                    isError = clean.isNotEmpty() && Performance.nameTaken(clean),
                )
            },
            confirmButton = {
                TextButton(enabled = clean.isNotEmpty() && !Performance.nameTaken(clean), onClick = {
                    Performance.savePreset(clean)
                    naming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
    deleting?.let { preset ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete “${preset.name}”?") },
            confirmButton = {
                TextButton(onClick = {
                    Performance.delete(preset)
                    deleting = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun KeepRunningSwitch() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(KeepRunning.isOn(context)) }
    fun set(value: Boolean) {
        on = value
        KeepRunning.set(context, value)
    }
    // Android 13+ asks before it shows notifications; without it the service runs but stays out of sight
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { set(true) }
    Toggle("Keep running", "Shows a notification. Nothing is measured in the background yet.", on) { value ->
        if (value && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else set(value)
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, fontSize = 18.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Toggle(title: String, note: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (note.isNotEmpty()) Text(note, fontSize = 12.sp, color = mutedColor())
        }
        Switch(checked = on, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun Chips(title: String, options: List<Pair<Int, String>>, value: Int, onPick: (Int) -> Unit) {
    Column {
        Text(title)
        options.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (v, label) -> ModePill(label, v == value, true, { onPick(v) }, Modifier.weight(1f)) }
            }
        }
    }
}
