package io.github.octy1003.timekeeper

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The panel behind a timekeeper's title: editing, and for this phone the things that matter to its clock. */
@Composable
fun TimekeeperDialog(device: DriftDevice, onEdit: () -> Unit, onDismiss: () -> Unit) {
    var showBoots by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Timekeeper") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(iconFor(device.icon), contentDescription = null, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(device.name, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("Edit this timekeeper", fontSize = 12.sp, color = mutedColor())
                    }
                }
                if (device.builtIn) ThisPhone(onBoots = { showBoots = true })
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
    if (showBoots) BootsDialog(onDismiss = { showBoots = false })
}

@Composable
private fun ThisPhone(onBoots: () -> Unit) {
    val context = LocalContext.current
    fun autoTime() = Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME, 0) == 1
    var auto by remember { mutableStateOf(autoTime()) }
    var up by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            auto = autoTime()
            up = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    Text(if (auto) "Automatic date and time is on" else "Automatic date and time is off ✓")
    val s = up / 1000
    Column(Modifier.fillMaxWidth().clickable(onClick = onBoots).padding(vertical = 8.dp)) {
        Text("Up for ${s / 86_400} d ${s / 3600 % 24} h ${s / 60 % 60} min")
        Text("Last restart ${driftDateFullText(RebootLog.bootTimeMs())} · show all", fontSize = 12.sp, color = mutedColor())
    }
}

@Composable
private fun BootsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restarts") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                val boots = RebootLog.boots
                boots.forEachIndexed { i, boot ->
                    Text(driftDateFullText(boot.atMs), modifier = Modifier.padding(vertical = 4.dp))
                    val older = boots.getOrNull(i + 1)
                    val missed = if (older == null || boot.count < 0) 0 else boot.count - older.count - 1
                    if (missed > 0) Text("+ $missed more, date unknown", fontSize = 12.sp, color = mutedColor())
                }
                Text(
                    "Only restarts after which Timekeeper was opened have a date.",
                    fontSize = 12.sp, color = mutedColor(), modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
