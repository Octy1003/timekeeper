package io.github.octy1003.timekeeper

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.compose.material3.TextButton
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun NotificationsPage(modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    // bumped after every change, so the page reads the saved settings again
    var changed by remember { mutableIntStateOf(0) }
    remember { Timemaster.init(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { changed++ }
    fun askPermission() {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader("Notifications", onBack)
        val zonesOn = remember(changed) { Notify.timezonesOn(context) }
        val hidden = remember(changed) { Notify.hiddenZones(context) }

        Title("Timezones")
        Line("Show timezones", zonesOn) {
            if (it) askPermission()
            Notify.setTimezonesOn(context, it)
            changed++
        }
        if (zonesOn) {
            ZoneStore.zones.forEach { def ->
                Line(def.stdAbbr + " · " + def.cities.take(2).joinToString(), def.zoneId.id !in hidden) {
                    Notify.setZoneShown(context, def.zoneId.id, it)
                    changed++
                }
            }
        }

        MeasureKind.entries.forEach { kind ->
            Title(if (kind == MeasureKind.Drift) "Drift (this device)" else kind.title)
            Text("Measure every", color = mutedColor())
            val every = remember(changed) { Measure.every(context, kind) }
            val choices = listOf(0 to "Off", 10 to "10 min", 15 to "15 min", 30 to "30 min", 60 to "1 h", 180 to "3 h") +
                // a saved log doesn't need a reading every few minutes
                if (kind == MeasureKind.Drift) listOf(360 to "6 h", 720 to "12 h", 1440 to "24 h") else emptyList()
            Pills(choices, every) {
                if (it > 0) askPermission()
                Measure.setEvery(context, kind, it)
                changed++
            }
            if (every > 0) {
                if (kind == MeasureKind.Drift) {
                    Text("Measure with (each reading is saved in the drift log)", color = mutedColor())
                    val source = remember(changed) { Measure.driftSource(context) }
                    Pills(listOf(0 to "Calibrate", 1 to "Timemaster"), if (source == DriftSource.Timemaster) 1 else 0) {
                        Measure.setDriftSource(context, if (it == 1) DriftSource.Timemaster else DriftSource.Calibrate)
                        changed++
                    }
                }
                if (kind == MeasureKind.Timemaster) {
                    Text("Server list", color = mutedColor())
                    val list = remember(changed) { Measure.listId(context) }
                    Pills(listOf(-1 to "As the tab") + ServerLists.lists.map { it.id.toInt() to it.name }, list.toInt()) {
                        Measure.setListId(context, it.toLong())
                        changed++
                    }
                    Text("A run ends after", color = mutedColor())
                    val stop = remember(changed) { Measure.stopAfter(context) }
                    Pills(listOf(5 to "5 answers", 10 to "10 answers", 20 to "20 answers", -30 to "30 s", -60 to "1 min", -180 to "3 min"), stop) {
                        Measure.setStopAfter(context, it)
                        changed++
                    }
                }
                Text("Dismiss the result after", color = mutedColor())
                val dismiss = remember(changed) { Measure.dismiss(context, kind) }
                Pills(listOf(0 to "Never", 1 to "1 min", 5 to "5 min", 15 to "15 min"), dismiss) {
                    Measure.setDismiss(context, kind, it)
                    changed++
                }
            }
        }
        Text("Android delays timers to save battery. Letting Timekeeper skip battery optimisation keeps them closer to time.", color = mutedColor())
        TextButton(onClick = {
            try {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e: Exception) {
                // a phone without that screen: nothing to open
            }
        }) { Text("Open battery settings") }

        Title("Drift reminders")
        val others = DriftStore.devices.filter { !it.builtIn }
        if (others.isEmpty()) Text("Add a timekeeper in Drift to be reminded about it.", color = mutedColor())
        others.forEach { device ->
            val hours = remember(changed) { Notify.reminderHours(context, device.id) }
            Text(device.name)
            Pills(listOf(0 to "Off", 6 to "6 h", 12 to "12 h", 24 to "1 day", 72 to "3 days", 168 to "7 days"), hours) {
                if (it > 0) askPermission()
                Notify.setReminderHours(context, device.id, it)
                changed++
            }
        }
        if (others.isNotEmpty()) {
            Text("“Remind me later” waits")
            val minutes = remember(changed) { Notify.snoozeMinutes(context) }
            Pills(listOf(10 to "10 min", 60 to "1 h", 180 to "3 h", 1440 to "1 day"), minutes) {
                Notify.setSnoozeMinutes(context, it)
                changed++
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, fontSize = 18.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun Line(title: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = onChange)
    }
}

@Composable
private fun Pills(options: List<Pair<Int, String>>, value: Int, onPick: (Int) -> Unit) {
    options.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (v, label) -> ModePill(label, v == value, true, { onPick(v) }, Modifier.weight(1f)) }
        }
    }
}
