package io.github.octy1003.timekeeper

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.util.Locale

internal fun codeLabel(def: ZoneDef) = if (def.dstAbbr != null) "${def.stdAbbr}/${def.dstAbbr}" else def.stdAbbr

internal fun offsetLabel(def: ZoneDef, now: Instant): String {
    val info = zoneInfo(def, now)
    return if (info.dst != null) {
        formatOffset(info.std) + "/" + formatOffset(info.dst).removePrefix("UTC")
    } else {
        formatOffset(info.std)
    }
}

/** Everything the search box looks at, lowercased. */
private fun searchText(def: ZoneDef, now: Instant): String {
    val info = zoneInfo(def, now)
    return buildList {
        add(def.stdAbbr)
        def.dstAbbr?.let { add(it) }
        add(def.stdName)
        def.dstName?.let { add(it) }
        addAll(def.cities)
        addAll(def.aliases)
        add(formatOffset(info.std))
        info.dst?.let { add(formatOffset(it)) }
    }.joinToString(" ").lowercase(Locale.ROOT)
}

/** Pick a timezone code to add. Zones already on the screen are not listed. */
@Composable
fun ZonePicker(
    onPick: (ZoneDef) -> Unit,
    onDismiss: () -> Unit,
    /** Zones that are already in the list and shouldn't be offered. */
    exclude: Set<java.time.ZoneId> = ZoneStore.zones.map { it.zoneId }.toSet(),
) {
    var query by remember { mutableStateOf("") }
    val now = remember { TimeSource.now() }
    val available = remember(exclude) {
        ZoneCatalog.filter { it.zoneId !in exclude }.sortedBy { zoneInfo(it, now).std.totalSeconds }
    }
    val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
    val shown = available.filter { def ->
        val text = searchText(def, now)
        words.all { word ->
            // an offset has to match as a whole, so UTC+1 doesn't bring up UTC+10
            if (word.startsWith("utc+") || word.startsWith("utc-")) text.split(' ').any { it == word || it.startsWith("$word:") }
            else word in text
        }
    }
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("Add a timezone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search code, city or UTC offset") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (shown.isEmpty()) {
                    Text(
                        if (available.isEmpty()) "Every zone is already on your screen." else "Nothing matches that.",
                        color = dim,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        items(shown, key = { it.zoneId.id }) { def ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onPick(def)
                                        onDismiss()
                                    }
                                    .padding(vertical = 8.dp),
                            ) {
                                Row {
                                    Text(
                                        codeLabel(def),
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(offsetLabel(def, now), fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = dim)
                                }
                                Text(def.stdName, fontSize = 13.sp)
                                Text(
                                    def.cities.take(4).joinToString(", "),
                                    fontSize = 11.sp,
                                    color = dim,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text("Close") }
        },
    )
}
